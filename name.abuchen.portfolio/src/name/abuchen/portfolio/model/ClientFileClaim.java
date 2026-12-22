package name.abuchen.portfolio.model;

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
    private OpenFileMarker marker;

    private ClientFileClaim()
    {
    }

    /** For a client that has not been saved to a file yet. */
    public static ClientFileClaim unsaved()
    {
        return new ClientFileClaim();
    }

    /**
     * Asks only if someone else holds the file. Returns empty if the answer is
     * no.
     */
    public static Optional<ClientFileClaim> open(Path file, Predicate<Holder> openAnyway)
    {
        var claim = new ClientFileClaim();
        var acquisition = OpenFileMarker.acquire(file);

        if (acquisition instanceof Acquisition.Held held && !openAnyway.test(held.holder()))
            return Optional.empty();

        if (acquisition instanceof Acquisition.Acquired acquired)
            claim.marker = acquired.marker();

        return Optional.of(claim);
    }

    public void release()
    {
        if (marker != null)
        {
            marker.release();
            marker = null;
        }
    }
}
