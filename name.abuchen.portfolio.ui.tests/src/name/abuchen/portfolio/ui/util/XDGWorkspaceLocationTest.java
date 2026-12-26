package name.abuchen.portfolio.ui.util;

import static name.abuchen.portfolio.bootstrap.XDGWorkspaceLocation.computeWorkspace;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.io.File;
import java.util.Optional;

import org.junit.Test;

@SuppressWarnings("nls")
public class XDGWorkspaceLocationTest
{
    // absolute on all platforms, including Windows
    private final File userHome = new File("home").getAbsoluteFile();
    private final File xdgDataHome = new File("xdg").getAbsoluteFile();

    private final Optional<File> defaultWorkspace = Optional
                    .of(new File(userHome, ".local/share/PortfolioPerformance/workspace"));

    @Test
    public void testExistingLegacyWorkspaceIsKept()
    {
        assertThat(computeWorkspace(userHome, true, null), is(Optional.empty()));
        assertThat(computeWorkspace(userHome, true, xdgDataHome.getPath()), is(Optional.empty()));
    }

    @Test
    public void testAbsoluteDataHomeIsUsed()
    {
        assertThat(computeWorkspace(userHome, false, xdgDataHome.getPath()),
                        is(Optional.of(new File(xdgDataHome, "PortfolioPerformance/workspace"))));
    }

    @Test
    public void testMissingDataHomeFallsBackToDefault()
    {
        assertThat(computeWorkspace(userHome, false, null), is(defaultWorkspace));
        assertThat(computeWorkspace(userHome, false, ""), is(defaultWorkspace));
        assertThat(computeWorkspace(userHome, false, " "), is(defaultWorkspace));
    }

    @Test
    public void testRelativeDataHomeIsIgnored()
    {
        assertThat(computeWorkspace(userHome, false, "relative/path"), is(defaultWorkspace));
    }
}
