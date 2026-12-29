package name.abuchen.portfolio.ui.theme;

import static name.abuchen.portfolio.bootstrap.LifeCycleManager.convertPixelFontSizesToPoints;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import org.junit.Test;

@SuppressWarnings("nls")
public class CustomCSSFontSizeMigrationTest
{
    @Test
    public void testFileWrittenByThemePreferencePage()
    {
        var css = """
                        * { font-size: 13px;}
                        .heading1 { font-size: 16px; }
                        .kpi { font-size: 23px; }
                        .datapoint { font-size: 12px; }""";

        assertThat(convertPixelFontSizesToPoints(css), is("""
                        * { font-size: 13pt;}
                        .heading1 { font-size: 16pt; }
                        .kpi { font-size: 23pt; }
                        .datapoint { font-size: 12pt; }"""));
    }

    @Test
    public void testHandEditedFileKeepsOtherPixelValues()
    {
        var css = """
                        .heading1 {
                        \tfont-size:14.5px;
                        \tmargin: 2px;
                        }""";

        assertThat(convertPixelFontSizesToPoints(css), is("""
                        .heading1 {
                        \tfont-size:14.5pt;
                        \tmargin: 2px;
                        }"""));
    }

    @Test
    public void testFileInPointsIsUnchanged()
    {
        var css = "* { font-size: 13pt;}";

        assertThat(convertPixelFontSizesToPoints(css), is(css));
    }
}
