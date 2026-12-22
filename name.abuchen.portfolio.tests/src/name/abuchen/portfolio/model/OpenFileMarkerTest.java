package name.abuchen.portfolio.model;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.instanceOf;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.Assume.assumeNoException;
import static org.junit.Assume.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongPredicate;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import name.abuchen.portfolio.model.OpenFileMarker.Acquisition;

@SuppressWarnings("nls")
public class OpenFileMarkerTest
{
    private static final Instant NOW = Instant.parse("2026-12-19T10:15:30Z");

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Path clientFile;

    @Before
    public void setUp() throws IOException
    {
        // real, as markers are: on macOS the temporary folder lies behind a link
        clientFile = folder.newFile("portfolio.xml").toPath().toRealPath();
    }

    private static OpenFileMarker.Context context(String host, long pid)
    {
        return context(host, pid, p -> false);
    }

    private static OpenFileMarker.Context context(String host, long pid, LongPredicate isAlive)
    {
        return new OpenFileMarker.Context(host, pid, isAlive, OpenFileMarker.Context.SYSTEM.locker(),
                        Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static OpenFileMarker.Context withoutLocking(String host, long pid)
    {
        return new OpenFileMarker.Context(host, pid, p -> p == pid, (channel, shared) -> {
            throw new IOException("locks not supported");
        }, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static OpenFileMarker acquired(Path file, OpenFileMarker.Context context)
    {
        return ((Acquisition.Acquired) OpenFileMarker.acquire(file, context)).marker();
    }

    private Path markerPath()
    {
        return clientFile.resolveSibling(".portfolio.xml.pp-open");
    }

    private void writeMarker(String content) throws IOException
    {
        Files.writeString(markerPath(), content);
    }

    private static String markerContent(String mode, String host, long pid)
    {
        return "mode=" + mode + "\nhost=" + host + "\npid=" + pid + "\nsince=2026-12-01T08:00:00Z\n";
    }

    private void writeMarker(String mode, String host, long pid) throws IOException
    {
        writeMarker(markerContent(mode, host, pid));
    }

    @Test
    public void fileWithoutMarkerIsNotHeld()
    {
        assertThat(OpenFileMarker.holder(clientFile), is(Optional.empty()));
    }

    @Test
    public void acquiredFileIsHeldByItsOwner() throws IOException
    {
        var marker = acquired(clientFile, context("alpha", 42));
        try
        {
            var holder = OpenFileMarker.holder(clientFile, context("alpha", 7)).orElseThrow();

            assertThat(holder.host(), is("alpha"));
            assertThat(holder.pid(), is(42L));
            assertThat(holder.since(), is(NOW));
            assertThat(holder.marker(), is(markerPath()));
        }
        finally
        {
            marker.release();
        }
    }

    @Test
    public void fileHeldInThisProcessIsHeldUnderAnySpellingOfItsPath() throws IOException
    {
        var marker = acquired(clientFile, context("alpha", 42));
        try
        {
            var alias = clientFile.getParent().resolve(".").resolve(clientFile.getFileName());

            assertThat(OpenFileMarker.holder(alias, context("alpha", 7)).orElseThrow().pid(), is(42L));
            assertThat(OpenFileMarker.acquire(alias, context("alpha", 7)), is(instanceOf(Acquisition.Held.class)));
        }
        finally
        {
            marker.release();
        }
    }

    @Test
    public void fileOpenedThroughALinkIsHeldUnderItsTarget() throws IOException
    {
        var link = clientFile.resolveSibling("alias.xml");
        try
        {
            Files.createSymbolicLink(link, clientFile);
        }
        catch (IOException | UnsupportedOperationException e)
        {
            // Windows allows links only in developer mode or as administrator
            assumeNoException(e);
        }

        var marker = acquired(link, context("alpha", 42));
        try
        {
            assertThat(Files.exists(markerPath()), is(true));
            assertThat(OpenFileMarker.holder(clientFile, context("alpha", 7)).orElseThrow().pid(), is(42L));
        }
        finally
        {
            marker.release();
        }
    }

    @Test
    public void lockedModeMarkerWithoutLockFromThisMachineIsStale() throws IOException
    {
        writeMarker("locked", "alpha", 42);

        assertThat(OpenFileMarker.holder(clientFile, context("alpha", 7)), is(Optional.empty()));
    }

    @Test
    public void markerFromAnotherMachineIsHeldWhateverItsLock() throws IOException
    {
        writeMarker("locked", "beta", 42);

        var holder = OpenFileMarker.holder(clientFile, context("alpha", 7)).orElseThrow();

        assertThat(holder.host(), is("beta"));
    }

    @Test
    public void emptyMarkerIsHeld() throws IOException
    {
        writeMarker("");

        var holder = OpenFileMarker.holder(clientFile, context("alpha", 7)).orElseThrow();

        assertThat(holder.host(), is(nullValue()));
        assertThat(holder.pid(), is(nullValue()));
        assertThat(holder.since(), is(nullValue()));
    }

    @Test
    public void sinceBeyondWhatADateTimeCanHoldIsUnknown() throws IOException
    {
        writeMarker("mode=locked\nhost=beta\npid=42\nsince=+1000000000-01-01T00:00:00Z\n");

        var holder = OpenFileMarker.holder(clientFile, context("alpha", 7)).orElseThrow();

        assertThat(holder.host(), is("beta"));
        assertThat(holder.since(), is(nullValue()));
    }

    @Test
    public void unlockedModeMarkerIsHeldWhileItsProcessRuns() throws IOException
    {
        writeMarker("unlocked", "alpha", 42);

        assertThat(OpenFileMarker.holder(clientFile, context("alpha", 7, p -> p == 42)).orElseThrow().pid(),
                        is(42L));
        assertThat(OpenFileMarker.holder(clientFile, context("alpha", 7)), is(Optional.empty()));
    }

    @Test
    public void acquireDoesNotTakeOverAMarkerHeldElsewhere() throws IOException
    {
        writeMarker("locked", "beta", 42);

        var held = (Acquisition.Held) OpenFileMarker.acquire(clientFile, context("alpha", 7));

        assertThat(held.holder().host(), is("beta"));
        assertThat(OpenFileMarker.holder(clientFile, context("alpha", 7)).orElseThrow().host(), is("beta"));
    }

    @Test
    public void fileTakenByAnotherProgramBetweenCheckAndLockIsHeld()
    {
        var beaten = new OpenFileMarker.Context("alpha", 7, p -> false, (channel, shared) -> null,
                        Clock.fixed(NOW, ZoneOffset.UTC));

        var held = (Acquisition.Held) OpenFileMarker.acquire(clientFile, beaten);

        assertThat(held.holder().marker(), is(markerPath()));
    }

    @Test
    public void markerThatCannotBeWrittenIsNotReportedAsHeld()
    {
        var unreachable = clientFile.resolveSibling("missing").resolve("portfolio.xml");

        assertThat(OpenFileMarker.acquire(unreachable, context("alpha", 7)),
                        is(instanceOf(Acquisition.NotWritable.class)));
    }

    @Test
    public void acquireTakesOverAStaleMarker() throws IOException
    {
        writeMarker("locked", "alpha", 13);

        var marker = acquired(clientFile, context("alpha", 42));
        try
        {
            assertThat(OpenFileMarker.holder(clientFile, context("alpha", 7)).orElseThrow().pid(), is(42L));
        }
        finally
        {
            marker.release();
        }
    }

    @Test
    public void releaseDeletesItsOwnMarker() throws IOException
    {
        acquired(clientFile, context("alpha", 42)).release();

        assertThat(Files.exists(markerPath()), is(false));
        assertThat(OpenFileMarker.holder(clientFile, context("alpha", 7)), is(Optional.empty()));
    }

    @Test
    public void releaseLeavesAMarkerThatIsNoLongerItsOwn() throws IOException
    {
        var marker = acquired(clientFile, withoutLocking("alpha", 42));
        writeMarker("unlocked", "beta", 42);

        marker.release();

        assertThat(OpenFileMarker.holder(clientFile, context("alpha", 7)).orElseThrow().host(), is("beta"));
    }

    @Test
    public void releaseLeavesAMarkerReplacedAtItsPath() throws IOException
    {
        var marker = acquired(clientFile, context("alpha", 42));
        var replacement = folder.newFile("replacement").toPath();
        Files.writeString(replacement, markerContent("locked", "beta", 42));
        try
        {
            Files.move(replacement, markerPath(), StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
        }
        catch (IOException e)
        {
            marker.release();
            assumeNoException("file system refuses to replace an open file", e);
        }

        marker.release();

        assertThat(OpenFileMarker.holder(clientFile, context("alpha", 7)).orElseThrow().host(), is("beta"));
    }

    @Test
    public void releaseLeavesAMarkerDeletedAndWrittenAgainAtItsPath() throws IOException
    {
        var marker = acquired(clientFile, context("alpha", 42));
        try
        {
            Files.delete(markerPath());
        }
        catch (IOException e)
        {
            marker.release();
            assumeNoException("file system refuses to delete an open file", e);
        }
        writeMarker("locked", "beta", 42);

        marker.release();

        assertThat(OpenFileMarker.holder(clientFile, context("alpha", 7)).orElseThrow().host(), is("beta"));
    }

    @Test
    public void releaseKeepsTheHolderOfAMarkerAcquiredAgainAtItsPath() throws IOException
    {
        var older = acquired(clientFile, context("alpha", 42));
        try
        {
            Files.delete(markerPath());
        }
        catch (IOException e)
        {
            older.release();
            assumeNoException("file system refuses to delete an open file", e);
        }
        var newer = OpenFileMarker.acquire(clientFile, context("alpha", 43));
        if (!(newer instanceof Acquisition.Acquired))
            older.release();
        assumeTrue("file system refuses to create a file in place of a deleted open one",
                        newer instanceof Acquisition.Acquired);

        try
        {
            older.release();

            var sharedLockAttempts = new AtomicInteger();
            var counting = new OpenFileMarker.Context("alpha", 7, p -> false, (channel, shared) -> {
                if (shared)
                    sharedLockAttempts.incrementAndGet();
                return OpenFileMarker.Context.SYSTEM.locker().tryLock(channel, shared);
            }, Clock.fixed(NOW, ZoneOffset.UTC));

            assertThat(OpenFileMarker.holder(clientFile, counting).orElseThrow().pid(), is(43L));
            // probing the lock would open and close a channel, which frees the newer marker's lock on Linux and macOS
            assertThat(sharedLockAttempts.get(), is(0));
        }
        finally
        {
            ((Acquisition.Acquired) newer).marker().release();
        }
    }

    @Test
    public void withoutLocksTheMarkerSaysUnlockedAndNamesItsProcess() throws IOException
    {
        var marker = acquired(clientFile, withoutLocking("alpha", 42));
        try
        {
            assertThat(Files.readString(markerPath()),
                            is("mode=unlocked\nhost=alpha\npid=42\nsince=2026-12-19T10:15:30Z\n"));
        }
        finally
        {
            marker.release();
        }
    }
}
