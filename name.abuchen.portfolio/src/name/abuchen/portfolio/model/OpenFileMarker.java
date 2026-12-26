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
import java.nio.file.attribute.BasicFileAttributes;
import java.text.MessageFormat;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongPredicate;

import name.abuchen.portfolio.PortfolioLog;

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

    public sealed interface Acquisition
    {
        record Acquired(OpenFileMarker marker) implements Acquisition
        {
        }

        record Held(Holder holder) implements Acquisition
        {
        }

        record NotWritable() implements Acquisition
        {
        }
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
                return "";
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

    // since is shown as a LocalDateTime, which ends a year short of Instant, in any zone
    private static final Instant SHOWABLE_FROM = LocalDateTime.MIN.toInstant(ZoneOffset.MIN);
    private static final Instant SHOWABLE_UNTIL = LocalDateTime.MAX.toInstant(ZoneOffset.MAX);

    /**
     * Markers this JVM holds. On Linux and macOS closing any channel on a file
     * frees every lock the process has on it, so these are never opened again.
     */
    private static final Map<Path, OpenFileMarker> HELD_HERE = new ConcurrentHashMap<>();

    private final FileChannel channel;
    private final FileLock lock;
    private final Path marker;
    private final String written;
    private final Object fileKey;
    private final Path heldKey;
    private final Holder heldBy;

    private OpenFileMarker(Path marker, FileChannel channel, FileLock lock, String written, Object fileKey,
                    Holder heldBy)
    {
        this.marker = marker;
        this.channel = channel;
        this.lock = lock;
        this.written = written;
        this.fileKey = fileKey;
        this.heldKey = identity(marker);
        this.heldBy = heldBy;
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

        var heldHere = HELD_HERE.get(identity(marker));
        if (heldHere != null)
            return Optional.of(heldHere.heldBy);

        Map<String, String> fields;
        try
        {
            fields = parse(Files.readString(marker, StandardCharsets.UTF_8));
        }
        catch (IOException e)
        {
            fields = Map.of();
        }

        var host = fields.get(HOST);
        var holder = new Holder(marker, host == null || host.isBlank() ? null : host, parseLong(fields.get(PID)), parseInstant(fields.get(SINCE)));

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
            if (value == null)
                return null;
            var instant = Instant.parse(value);
            return instant.isBefore(SHOWABLE_FROM) || instant.isAfter(SHOWABLE_UNTIL) ? null : instant;
        }
        catch (DateTimeParseException e)
        {
            return null;
        }
    }

    /** Never takes over a held marker. */
    public static Acquisition acquire(Path clientFile)
    {
        return acquire(clientFile, Context.SYSTEM);
    }

    static Acquisition acquire(Path clientFile, Context context)
    {
        var holder = holder(clientFile, context);
        if (holder.isPresent())
            return new Acquisition.Held(holder.get());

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
                    return heldSinceTheCheck(clientFile, marker, context);
                }
            }
            catch (OverlappingFileLockException e)
            {
                channel.close();
                return heldSinceTheCheck(clientFile, marker, context);
            }
            catch (IOException e)
            {
                // file systems without locks, such as SMB or AFP shares on macOS
                lock = null;
            }

            // written only once locked, so an unlocked marker never looks like ours while being written
            var written = content(context, lock != null);
            channel.truncate(0);
            var buffer = ByteBuffer.wrap(written.getBytes(StandardCharsets.UTF_8));
            while (buffer.hasRemaining())
                channel.write(buffer);
            channel.force(false);
            var fileKey = fileKey(marker);

            var heldBy = new Holder(marker, context.host().isBlank() ? null : context.host(), context.pid(),
                            context.clock().instant());
            var acquired = new OpenFileMarker(marker, channel, lock, written, fileKey, heldBy);
            HELD_HERE.put(acquired.heldKey, acquired);
            return new Acquisition.Acquired(acquired);
        }
        catch (IOException e)
        {
            PortfolioLog.warning(MessageFormat.format("Could not write open-file marker {0}: {1}", marker, //$NON-NLS-1$
                            e.getMessage()));
            closeQuietly(channel);
            return new Acquisition.NotWritable();
        }
    }

    private static Acquisition heldSinceTheCheck(Path clientFile, Path marker, Context context)
    {
        // whoever has the lock may not have written its details yet
        return new Acquisition.Held(holder(clientFile, context).orElse(new Holder(marker, null, null, null)));
    }

    private static void hideOnWindows(Path marker)
    {
        // elsewhere the leading dot hides the file, and Linux's dos view would open it again
        if (!System.getProperty("os.name", "").startsWith("Windows")) //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            return;

        try
        {
            Files.setAttribute(marker, "dos:hidden", Boolean.TRUE); //$NON-NLS-1$
        }
        catch (IOException e)
        {
            // a visible marker works just as well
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

    /** Deletes the marker only if it is still the one this instance wrote. */
    public void release()
    {
        try
        {
            // checked and deleted while still locked, so no one can take the marker in between
            if (pathIsOurs())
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
            // a newer marker at the same path may have replaced this one's entry
            HELD_HERE.remove(heldKey, this);
        }
    }

    private boolean pathIsOurs() throws IOException
    {
        if (!written.equals(readOwn()))
            return false;

        // a sync tool may replace the file at the path while the held channel still reads the original
        if (fileKey != null)
            return fileKey.equals(fileKey(marker));

        // Windows has no file keys, and its locks belong to one handle, so reading the path again keeps ours
        return written.equals(Files.readString(marker, StandardCharsets.UTF_8));
    }

    private static Object fileKey(Path marker) throws IOException
    {
        // attributes only: on Linux and macOS opening the marker again would free our lock
        return Files.readAttributes(marker, BasicFileAttributes.class).fileKey();
    }

    private String readOwn() throws IOException
    {
        var buffer = ByteBuffer.allocate((int) Math.min(channel.size(), 4096));
        channel.read(buffer, 0);
        return new String(buffer.array(), 0, buffer.position(), StandardCharsets.UTF_8);
    }

    /** The same file under any spelling of its path. */
    private static Path identity(Path file)
    {
        try
        {
            return file.toRealPath();
        }
        catch (IOException e)
        {
            return file.toAbsolutePath().normalize();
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
        catch (OverlappingFileLockException | IOException e)
        {
            return true;
        }
    }

    private static Path markerOf(Path clientFile)
    {
        // next to the link's target, so that every link to a client file shares one marker
        var target = identity(clientFile);
        return target.resolveSibling("." + target.getFileName() + ".pp-open"); //$NON-NLS-1$ //$NON-NLS-2$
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
