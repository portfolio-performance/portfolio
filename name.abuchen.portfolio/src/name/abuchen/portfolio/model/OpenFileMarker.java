package name.abuchen.portfolio.model;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongPredicate;

/**
 * A hidden <code>.&lt;file name&gt;.pp-open</code> next to a client file that
 * tells other programs, such as another instance or a command line tool, that
 * Portfolio Performance has the file open. The holder keeps an OS lock on the
 * marker, never on the client file, so a crash frees it.
 */
public final class OpenFileMarker
{
    /**
     * Who holds a client file. Host, pid and since are null when the marker is
     * empty or unreadable, which still counts as held.
     */
    public record Holder(Path marker, String host, Long pid, Instant since)
    {
    }

    interface Locker
    {
        FileLock tryLock(FileChannel channel, boolean shared) throws IOException;
    }

    record Context(String host, long pid, LongPredicate isAlive, Locker locker, Clock clock)
    {
        static final Context SYSTEM = new Context(localHostName(), ProcessHandle.current().pid(),
                        p -> ProcessHandle.of(p).map(ProcessHandle::isAlive).orElse(false),
                        (channel, shared) -> channel.tryLock(LOCK_POSITION, 1, shared), Clock.systemUTC());

        @SuppressWarnings("nls")
        private static String localHostName()
        {
            // environment first: InetAddress can stall for seconds on macOS when the name doesn't resolve
            for (var variable : new String[] { "COMPUTERNAME", "HOSTNAME" })
            {
                var value = System.getenv(variable);
                if (value != null && !value.isBlank())
                    return value.trim();
            }

            try
            {
                return InetAddress.getLocalHost().getHostName();
            }
            catch (UnknownHostException e)
            {
                return "unknown";
            }
        }
    }

    // locking a byte past the content keeps the content readable on Windows, where locks are mandatory
    private static final long LOCK_POSITION = Long.MAX_VALUE - 1;

    private static final String MODE = "mode"; //$NON-NLS-1$
    private static final String MODE_LOCKED = "locked"; //$NON-NLS-1$
    private static final String MODE_UNLOCKED = "unlocked"; //$NON-NLS-1$
    private static final String HOST = "host"; //$NON-NLS-1$
    private static final String PID = "pid"; //$NON-NLS-1$
    private static final String SINCE = "since"; //$NON-NLS-1$

    private final FileChannel channel;
    private final FileLock lock;
    private final Path marker;
    private final String written;

    private OpenFileMarker(Path marker, FileChannel channel, FileLock lock, String written)
    {
        this.marker = marker;
        this.channel = channel;
        this.lock = lock;
        this.written = written;
    }

    public static Optional<Holder> holder(Path clientFile)
    {
        return holder(clientFile, Context.SYSTEM);
    }

    static Optional<Holder> holder(Path clientFile, Context context)
    {
        var marker = markerOf(clientFile);
        if (!Files.exists(marker))
            return Optional.empty();

        Map<String, String> fields;
        try
        {
            fields = parse(Files.readString(marker, StandardCharsets.UTF_8));
        }
        catch (IOException e)
        {
            fields = Map.of();
        }

        var holder = new Holder(marker, fields.get(HOST), parseLong(fields.get(PID)), parseInstant(fields.get(SINCE)));

        if (holder.host() == null || holder.pid() == null || !context.host().equals(holder.host()))
            return Optional.of(holder);

        var isHeld = MODE_UNLOCKED.equals(fields.get(MODE)) ? context.isAlive().test(holder.pid())
                        : isLocked(marker, context);
        return isHeld ? Optional.of(holder) : Optional.empty();
    }

    private static Long parseLong(String value)
    {
        try
        {
            return value != null ? Long.valueOf(value) : null;
        }
        catch (NumberFormatException e)
        {
            return null;
        }
    }

    private static Instant parseInstant(String value)
    {
        try
        {
            return value != null ? Instant.parse(value) : null;
        }
        catch (DateTimeParseException e)
        {
            return null;
        }
    }

    /**
     * Empty if someone else holds the file, or if the marker can't be written;
     * never takes over a held marker.
     */
    public static Optional<OpenFileMarker> acquire(Path clientFile)
    {
        return acquire(clientFile, Context.SYSTEM);
    }

    static Optional<OpenFileMarker> acquire(Path clientFile, Context context)
    {
        if (holder(clientFile, context).isPresent())
            return Optional.empty();

        var marker = markerOf(clientFile);
        FileChannel channel = null;
        try
        {
            channel = FileChannel.open(marker, StandardOpenOption.CREATE, StandardOpenOption.READ,
                            StandardOpenOption.WRITE);
            hideOnWindows(marker);

            FileLock lock;
            try
            {
                lock = context.locker().tryLock(channel, false);
                if (lock == null)
                {
                    channel.close();
                    return Optional.empty();
                }
            }
            catch (OverlappingFileLockException e)
            {
                channel.close();
                return Optional.empty();
            }
            catch (IOException e)
            {
                // file systems without locks, such as SMB or AFP shares on macOS
                lock = null;
            }

            // written only once locked, so an unlocked marker never looks like ours while being written
            var written = content(context, lock != null);
            channel.truncate(0);
            channel.write(ByteBuffer.wrap(written.getBytes(StandardCharsets.UTF_8)));
            channel.force(false);
            return Optional.of(new OpenFileMarker(marker, channel, lock, written));
        }
        catch (IOException e)
        {
            closeQuietly(channel);
            return Optional.empty();
        }
    }

    private static void hideOnWindows(Path marker)
    {
        try
        {
            Files.setAttribute(marker, "dos:hidden", Boolean.TRUE); //$NON-NLS-1$
        }
        catch (UnsupportedOperationException | IOException e)
        {
            // no DOS attributes outside Windows, where the leading dot hides the file
        }
    }

    private static void closeQuietly(FileChannel channel)
    {
        if (channel == null)
            return;
        try
        {
            channel.close();
        }
        catch (IOException ignore)
        {
            // nothing left to clean up
        }
    }

    public void release()
    {
        try
        {
            // deleted while still locked, so no one can take the marker in between
            if (written.equals(Files.readString(marker, StandardCharsets.UTF_8)))
                Files.delete(marker);
        }
        catch (IOException ignore)
        {
            // a marker left behind is judged stale by its lock or process
        }
        finally
        {
            try
            {
                if (lock != null && lock.isValid())
                    lock.release();
            }
            catch (IOException ignore)
            {
                // closing the channel releases the lock as well
            }
            closeQuietly(channel);
        }
    }

    /** True also when the lock can't be tested, so that doubt counts as open. */
    private static boolean isLocked(Path marker, Context context)
    {
        try (var channel = FileChannel.open(marker, StandardOpenOption.READ))
        {
            var lock = context.locker().tryLock(channel, true);
            if (lock == null)
                return true;
            lock.release();
            return false;
        }
        catch (OverlappingFileLockException e)
        {
            // this JVM holds the lock
            return true;
        }
        catch (IOException e)
        {
            return true;
        }
    }

    private static Path markerOf(Path clientFile)
    {
        return clientFile.resolveSibling("." + clientFile.getFileName() + ".pp-open"); //$NON-NLS-1$ //$NON-NLS-2$
    }

    @SuppressWarnings("nls")
    private static String content(Context context, boolean locked)
    {
        return MODE + "=" + (locked ? MODE_LOCKED : MODE_UNLOCKED) + "\n" //
                        + HOST + "=" + context.host() + "\n" //
                        + PID + "=" + context.pid() + "\n" //
                        + SINCE + "=" + context.clock().instant() + "\n";
    }

    private static Map<String, String> parse(String content)
    {
        var fields = new HashMap<String, String>();
        content.lines().forEach(line -> {
            int eq = line.indexOf('=');
            if (eq > 0)
                fields.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
        });
        return fields;
    }
}
