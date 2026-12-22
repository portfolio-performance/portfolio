package name.abuchen.portfolio.model;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import name.abuchen.portfolio.model.OpenFileMarker.Holder;

@SuppressWarnings("nls")
public class ClientFileClaimTest
{
    private static final Predicate<Holder> MUST_NOT_ASK = holder -> {
        throw new AssertionError("asked about " + holder);
    };

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Path file;

    @Before
    public void setUp() throws IOException
    {
        file = newFile("portfolio.xml");
    }

    private Path newFile(String name) throws IOException
    {
        // real, as markers are: on macOS the temporary folder lies behind a link
        return folder.newFile(name).toPath().toRealPath();
    }

    private static Path markerOf(Path file)
    {
        return file.resolveSibling("." + file.getFileName() + ".pp-open");
    }

    private static void holdElsewhere(Path file) throws IOException
    {
        Files.writeString(markerOf(file), "mode=locked\nhost=elsewhere\npid=42\nsince=2026-12-01T08:00:00Z\n");
    }

    private static void closeElsewhere(Path file) throws IOException
    {
        Files.delete(markerOf(file));
    }

    private static boolean isClaimedHere(Path file)
    {
        return OpenFileMarker.holder(file).filter(h -> h.pid() == ProcessHandle.current().pid()).isPresent();
    }

    @Test
    public void freeFileIsClaimedWithoutAsking()
    {
        var claim = ClientFileClaim.open(file, MUST_NOT_ASK).orElseThrow();
        try
        {
            assertThat(isClaimedHere(file), is(true));
        }
        finally
        {
            claim.release();
        }
    }

    @Test
    public void decliningToOpenAHeldFileLeavesItToItsHolder() throws IOException
    {
        holdElsewhere(file);
        var asked = new AtomicReference<Holder>();

        var claim = ClientFileClaim.open(file, holder -> {
            asked.set(holder);
            return false;
        });

        assertThat(claim, is(Optional.empty()));
        assertThat(asked.get().host(), is("elsewhere"));
        assertThat(OpenFileMarker.holder(file).orElseThrow().host(), is("elsewhere"));
    }

    @Test
    public void openingAHeldFileAnywayLeavesTheMarkerToItsHolder() throws IOException
    {
        holdElsewhere(file);

        ClientFileClaim.open(file, holder -> true).orElseThrow().release();

        assertThat(OpenFileMarker.holder(file).orElseThrow().host(), is("elsewhere"));
    }

    @Test
    public void fileWhoseMarkerCannotBeWrittenOpensWithoutAsking()
    {
        var unreachable = file.resolveSibling("missing").resolve("portfolio.xml");

        assertThat(ClientFileClaim.open(unreachable, MUST_NOT_ASK).isPresent(), is(true));
    }

    @Test
    public void releasedFileIsFree()
    {
        ClientFileClaim.open(file, MUST_NOT_ASK).orElseThrow().release();

        assertThat(OpenFileMarker.holder(file), is(Optional.empty()));
    }
}
