package name.abuchen.portfolio.model;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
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

    @Test
    public void movingClaimsTheTargetAndFreesTheOldFile() throws IOException
    {
        var target = newFile("target.xml");
        var claim = ClientFileClaim.open(file, MUST_NOT_ASK).orElseThrow();
        try
        {
            var moved = claim.moveTo(target, MUST_NOT_ASK, () -> {
                assertThat("target is claimed before it is written", isClaimedHere(target), is(true));
                assertThat("old file stays claimed until then", isClaimedHere(file), is(true));
            });

            assertThat(moved, is(true));
            assertThat(isClaimedHere(target), is(true));
            assertThat(OpenFileMarker.holder(file), is(Optional.empty()));
        }
        finally
        {
            claim.release();
        }
    }

    @Test
    public void decliningToOverwriteAHeldFileWritesNothingAndKeepsTheOldClaim() throws IOException
    {
        var target = newFile("target.xml");
        holdElsewhere(target);
        var claim = ClientFileClaim.open(file, MUST_NOT_ASK).orElseThrow();
        try
        {
            var moved = claim.moveTo(target, holder -> false, () -> {
                throw new AssertionError("written");
            });

            assertThat(moved, is(false));
            assertThat(isClaimedHere(file), is(true));
            assertThat(OpenFileMarker.holder(target).orElseThrow().host(), is("elsewhere"));
        }
        finally
        {
            claim.release();
        }
    }

    @Test
    public void failedWriteFreesTheTargetAndKeepsTheOldClaim() throws IOException
    {
        var target = newFile("target.xml");
        var claim = ClientFileClaim.open(file, MUST_NOT_ASK).orElseThrow();
        try
        {
            assertThrows(IOException.class, () -> claim.moveTo(target, MUST_NOT_ASK, () -> {
                throw new IOException("disk full");
            }));

            assertThat(isClaimedHere(file), is(true));
            assertThat(OpenFileMarker.holder(target), is(Optional.empty()));
        }
        finally
        {
            claim.release();
        }
    }

    @Test
    public void movingToItsOwnFileKeepsTheClaimThroughout() throws IOException
    {
        var sameFile = file.resolveSibling(".").resolve(file.getFileName());
        var claim = ClientFileClaim.open(file, MUST_NOT_ASK).orElseThrow();
        try
        {
            var moved = claim.moveTo(sameFile, MUST_NOT_ASK, () -> assertThat(isClaimedHere(file), is(true)));

            assertThat(moved, is(true));
            assertThat(isClaimedHere(file), is(true));
        }
        finally
        {
            claim.release();
        }
    }

    @Test
    public void unsavedClientClaimsTheFileItIsSavedTo() throws IOException
    {
        var claim = ClientFileClaim.unsaved();
        try
        {
            assertThat(claim.moveTo(file, MUST_NOT_ASK, () -> {
            }), is(true));
            assertThat(isClaimedHere(file), is(true));
        }
        finally
        {
            claim.release();
        }
    }

    @Test
    public void copyingClaimsTheTargetOnlyWhileItIsWritten() throws IOException
    {
        var target = newFile("copy.xml");
        var claim = ClientFileClaim.open(file, MUST_NOT_ASK).orElseThrow();
        try
        {
            var copied = claim.copyTo(target, MUST_NOT_ASK,
                            () -> assertThat("target is claimed while it is written", isClaimedHere(target), is(true)));

            assertThat(copied, is(true));
            assertThat(OpenFileMarker.holder(target), is(Optional.empty()));
            assertThat(isClaimedHere(file), is(true));
        }
        finally
        {
            claim.release();
        }
    }

    @Test
    public void decliningToCopyOverAHeldFileWritesNothing() throws IOException
    {
        var target = newFile("copy.xml");
        holdElsewhere(target);
        var claim = ClientFileClaim.unsaved();

        var copied = claim.copyTo(target, holder -> false, () -> {
            throw new AssertionError("written");
        });

        assertThat(copied, is(false));
        assertThat(OpenFileMarker.holder(target).orElseThrow().host(), is("elsewhere"));
    }

    @Test
    public void copyingOverAHeldFileAnywayLeavesTheMarkerToItsHolder() throws IOException
    {
        var target = newFile("copy.xml");
        holdElsewhere(target);
        var written = new AtomicBoolean();

        var copied = ClientFileClaim.unsaved().copyTo(target, holder -> true, () -> written.set(true));

        assertThat(copied, is(true));
        assertThat(written.get(), is(true));
        assertThat(OpenFileMarker.holder(target).orElseThrow().host(), is("elsewhere"));
    }

    @Test
    public void failedCopyFreesTheTarget() throws IOException
    {
        var target = newFile("copy.xml");

        assertThrows(IOException.class, () -> ClientFileClaim.unsaved().copyTo(target, MUST_NOT_ASK, () -> {
            throw new IOException("disk full");
        }));

        assertThat(OpenFileMarker.holder(target), is(Optional.empty()));
    }

    @Test
    public void copyingOntoItsOwnFileKeepsTheClaim() throws IOException
    {
        var claim = ClientFileClaim.open(file, MUST_NOT_ASK).orElseThrow();
        try
        {
            var copied = claim.copyTo(file, MUST_NOT_ASK, () -> assertThat(isClaimedHere(file), is(true)));

            assertThat(copied, is(true));
            assertThat(isClaimedHere(file), is(true));
        }
        finally
        {
            claim.release();
        }
    }

    @Test
    public void savingFirstClaimsAFileItsHolderHasClosed() throws IOException
    {
        holdElsewhere(file);
        var claim = ClientFileClaim.open(file, holder -> true).orElseThrow();
        closeElsewhere(file);
        try
        {
            claim.save(() -> assertThat("claimed before it is written", isClaimedHere(file), is(true)));
        }
        finally
        {
            claim.release();
        }
    }

    @Test
    public void retryClaimsAFileOnceItsHolderHasClosedIt() throws IOException
    {
        holdElsewhere(file);
        var claim = ClientFileClaim.open(file, holder -> true).orElseThrow();
        try
        {
            claim.retry();
            assertThat(OpenFileMarker.holder(file).orElseThrow().host(), is("elsewhere"));

            closeElsewhere(file);
            claim.retry();
            assertThat(isClaimedHere(file), is(true));
        }
        finally
        {
            claim.release();
        }
        assertThat(OpenFileMarker.holder(file), is(Optional.empty()));
    }

    @Test
    public void retryClaimsAFileOverwrittenAnyway() throws IOException
    {
        var target = newFile("target.xml");
        holdElsewhere(target);
        var claim = ClientFileClaim.open(file, MUST_NOT_ASK).orElseThrow();
        try
        {
            claim.moveTo(target, holder -> true, () -> {
            });
            closeElsewhere(target);

            claim.retry();

            assertThat(isClaimedHere(target), is(true));
        }
        finally
        {
            claim.release();
        }
    }

    @Test
    public void retryLeavesAFileAloneWhoseMarkerCouldNotBeWritten() throws IOException
    {
        var unreachable = file.resolveSibling("later").resolve("portfolio.xml");
        var claim = ClientFileClaim.open(unreachable, MUST_NOT_ASK).orElseThrow();
        folder.newFolder("later");

        claim.retry();

        assertThat(OpenFileMarker.holder(unreachable), is(Optional.empty()));
    }

    @Test
    public void retryAfterReleaseDoesNotClaimAgain() throws IOException
    {
        holdElsewhere(file);
        var claim = ClientFileClaim.open(file, holder -> true).orElseThrow();
        claim.release();
        closeElsewhere(file);

        claim.retry();

        assertThat(OpenFileMarker.holder(file), is(Optional.empty()));
    }
}
