package name.abuchen.portfolio.model;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Predicate;

import name.abuchen.portfolio.model.OpenFileMarker.Acquisition;
import name.abuchen.portfolio.model.OpenFileMarker.Holder;

/**
 * The claim of this application to have a client file open.
 * <ul>
 * <li>The <em>holder</em> is whoever has the claim to a file.</li>
 * <li>The {@link OpenFileMarker open-file marker} makes the claim visible to
 * other programs.</li>
 * <li>A file can be open without a claim: if the user opens it although someone
 * else holds it, or if its marker can't be written.</li>
 * </ul>
 */
public final class ClientFileClaim
{
    public interface Write
    {
        void run() throws IOException;
    }

    private Path file;
    private OpenFileMarker marker;
    private boolean heldElsewhere;

    private ClientFileClaim(Path file)
    {
        this.file = file;
    }

    /** For a client that has not been saved to a file yet. */
    public static ClientFileClaim unsaved()
    {
        return new ClientFileClaim(null);
    }

    /**
     * Asks only if someone else holds the file. Returns empty if the answer is
     * no.
     */
    public static Optional<ClientFileClaim> open(Path file, Predicate<Holder> openAnyway)
    {
        var claim = new ClientFileClaim(file);
        var holder = claim.acquire();
        return holder.isEmpty() || openAnyway.test(holder.get()) ? Optional.of(claim) : Optional.empty();
    }

    private Optional<Holder> acquire()
    {
        var acquisition = OpenFileMarker.acquire(file);
        heldElsewhere = acquisition instanceof Acquisition.Held;

        if (acquisition instanceof Acquisition.Acquired acquired)
            marker = acquired.marker();

        return acquisition instanceof Acquisition.Held held ? Optional.of(held.holder()) : Optional.empty();
    }

    /** Claims the file first if whoever held it has closed it by now. */
    public void save(Write write) throws IOException
    {
        retry();
        write.run();
    }

    /**
     * Writes a copy, and claims the target only for as long as that takes. Asks
     * only if someone else holds the target. Returns false, with nothing
     * written, if the answer is no.
     */
    public boolean copyTo(Path target, Predicate<Holder> overwriteAnyway, Write write) throws IOException
    {
        if (isFor(target))
        {
            save(write);
            return true;
        }

        var copy = open(target, overwriteAnyway);
        if (copy.isEmpty())
            return false;

        try
        {
            write.run();
        }
        finally
        {
            copy.get().release();
        }
        return true;
    }

    private boolean isFor(Path target)
    {
        return file != null && ClientFiles.isSameFile(file.toFile(), target.toFile());
    }

    /**
     * Writes the target only once it is claimed, and gives up the old file only
     * once the target is written. Asks only if someone else holds the target.
     * Returns false, with nothing written, if the answer is no.
     */
    public boolean moveTo(Path target, Predicate<Holder> overwriteAnyway, Write write) throws IOException
    {
        if (isFor(target))
        {
            save(write);
            file = target;
            return true;
        }

        var next = open(target, overwriteAnyway);
        if (next.isEmpty())
            return false;

        var claimed = next.get();
        var written = false;
        try
        {
            write.run();
            written = true;
        }
        finally
        {
            if (!written)
                claimed.release();
        }

        release();
        file = claimed.file;
        marker = claimed.marker;
        heldElsewhere = claimed.heldElsewhere;
        return true;
    }

    /**
     * Claims a file that was opened although someone else held it, once that
     * holder has closed it. Does nothing in any other case.
     */
    public void retry()
    {
        // a marker that can't be written is not retried: every attempt would log a warning
        if (heldElsewhere)
            acquire();
    }

    public void release()
    {
        heldElsewhere = false;
        if (marker != null)
        {
            marker.release();
            marker = null;
        }
    }
}
