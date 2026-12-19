package name.abuchen.portfolio.model;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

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
        clientFile = folder.newFile("portfolio.xml").toPath();
    }

    private static OpenFileMarker.Context context(String host, long pid)
    {
        return new OpenFileMarker.Context(host, pid, p -> false, OpenFileMarker.Context.SYSTEM.locker(),
                        Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    public void fileWithoutMarkerIsNotHeld()
    {
        assertThat(OpenFileMarker.holder(clientFile), is(Optional.empty()));
    }

    @Test
    public void acquiredFileIsHeldByItsOwner() throws IOException
    {
        var marker = OpenFileMarker.acquire(clientFile, context("alpha", 42)).orElseThrow();
        try
        {
            var holder = OpenFileMarker.holder(clientFile, context("alpha", 7)).orElseThrow();

            assertThat(holder.host(), is("alpha"));
            assertThat(holder.pid(), is(42L));
            assertThat(holder.since(), is(NOW));
            assertThat(holder.marker(), is(clientFile.resolveSibling(".portfolio.xml.pp-open")));
        }
        finally
        {
            marker.release();
        }
    }

    @Test
    public void lockedModeMarkerWithoutLockFromThisMachineIsStale() throws IOException
    {
        writeMarker("mode=locked\nhost=alpha\npid=42\nsince=2026-12-01T08:00:00Z\n");

        assertThat(OpenFileMarker.holder(clientFile, context("alpha", 7)), is(Optional.empty()));
    }

    @Test
    public void markerFromAnotherMachineIsHeldWhateverItsLock() throws IOException
    {
        writeMarker("mode=locked\nhost=beta\npid=42\nsince=2026-12-01T08:00:00Z\n");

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
    public void unlockedModeMarkerIsHeldWhileItsProcessRuns() throws IOException
    {
        writeMarker("mode=unlocked\nhost=alpha\npid=42\nsince=2026-12-01T08:00:00Z\n");

        var alive = new OpenFileMarker.Context("alpha", 7, p -> p == 42, OpenFileMarker.Context.SYSTEM.locker(),
                        Clock.fixed(NOW, ZoneOffset.UTC));

        assertThat(OpenFileMarker.holder(clientFile, alive).orElseThrow().pid(), is(42L));
        assertThat(OpenFileMarker.holder(clientFile, context("alpha", 7)), is(Optional.empty()));
    }

    @Test
    public void acquireDoesNotTakeOverAMarkerHeldElsewhere() throws IOException
    {
        writeMarker("mode=locked\nhost=beta\npid=42\nsince=2026-12-01T08:00:00Z\n");

        assertThat(OpenFileMarker.acquire(clientFile, context("alpha", 7)), is(Optional.empty()));
        assertThat(OpenFileMarker.holder(clientFile, context("alpha", 7)).orElseThrow().host(), is("beta"));
    }

    @Test
    public void releaseLeavesAMarkerThatIsNoLongerItsOwn() throws IOException
    {
        var marker = OpenFileMarker.acquire(clientFile, withoutLocking("alpha", 42)).orElseThrow();
        writeMarker("mode=unlocked\nhost=beta\npid=42\nsince=2026-12-01T08:00:00Z\n");

        marker.release();

        assertThat(OpenFileMarker.holder(clientFile, context("alpha", 7)).orElseThrow().host(), is("beta"));
    }

    @Test
    public void releaseDeletesItsOwnMarker() throws IOException
    {
        OpenFileMarker.acquire(clientFile, context("alpha", 42)).orElseThrow().release();

        assertThat(Files.exists(clientFile.resolveSibling(".portfolio.xml.pp-open")), is(false));
        assertThat(OpenFileMarker.holder(clientFile, context("alpha", 7)), is(Optional.empty()));
    }

    @Test
    public void acquireTakesOverAStaleMarker() throws IOException
    {
        writeMarker("mode=locked\nhost=alpha\npid=13\nsince=2026-12-01T08:00:00Z\n");

        var marker = OpenFileMarker.acquire(clientFile, context("alpha", 42)).orElseThrow();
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
    public void withoutLocksTheMarkerIsHeldWhileItsProcessRuns() throws IOException
    {
        var marker = OpenFileMarker.acquire(clientFile, withoutLocking("alpha", 42)).orElseThrow();
        try
        {
            assertThat(OpenFileMarker.holder(clientFile, withoutLocking("alpha", 42)).orElseThrow().pid(), is(42L));
            assertThat(OpenFileMarker.holder(clientFile, context("alpha", 7)), is(Optional.empty()));
        }
        finally
        {
            marker.release();
        }
    }

    private static OpenFileMarker.Context withoutLocking(String host, long pid)
    {
        return new OpenFileMarker.Context(host, pid, p -> p == pid, (channel, shared) -> {
            throw new IOException("locks not supported");
        }, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private void writeMarker(String content) throws IOException
    {
        Files.writeString(clientFile.resolveSibling(".portfolio.xml.pp-open"), content);
    }
}
