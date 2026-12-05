package name.abuchen.portfolio.ui.views.dataseries;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.number.OrderingComparison.greaterThanOrEqualTo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import org.eclipse.swt.graphics.RGB;
import org.junit.Test;

import name.abuchen.portfolio.util.ColorConversion;

@SuppressWarnings("nls")
public class ColorWheelTest
{
    /** relative luminance of the dark theme chart background (see dark.css) */
    private static final float DARK_BACKGROUND = ColorConversion.luminance(new RGB(0x51, 0x56, 0x58));

    private static final float WHITE_BACKGROUND = 1f;

    private static List<RGB> colors()
    {
        var wheel = new ColorWheel();
        var answer = new ArrayList<RGB>();
        for (int ii = 0; ii < ColorWheel.MAX_SIZE; ii++)
            answer.add(wheel.next());
        return answer;
    }

    private static double contrast(float luminance, float background)
    {
        return (Math.max(luminance, background) + 0.05) / (Math.min(luminance, background) + 0.05);
    }

    private static double closestPair(List<RGB> colors)
    {
        var closest = Double.MAX_VALUE;
        for (int ii = 0; ii < colors.size(); ii++)
            for (int jj = ii + 1; jj < colors.size(); jj++)
                closest = Math.min(closest, ColorWheel.distance(colors.get(ii), colors.get(jj)));
        return closest;
    }

    @Test
    public void colorsAreReadableOnLightAndDarkBackground()
    {
        for (RGB rgb : colors())
        {
            float luminance = ColorConversion.luminance(rgb);
            assertThat(rgb + " on white", contrast(luminance, WHITE_BACKGROUND), greaterThanOrEqualTo(1.8));
            assertThat(rgb + " on dark", contrast(luminance, DARK_BACKGROUND), greaterThanOrEqualTo(1.8));
        }
    }

    @Test
    public void allColorsOfThePaletteAreDifferent()
    {
        var colors = colors();
        assertThat(new HashSet<>(colors).size(), is(colors.size()));
    }

    /**
     * The first colors matter most, because most charts show only a few
     * series. The thresholds are CIE76 distances: about 10 is easy to see
     * between two lines. The values measured are higher: 39, 25, 18 and 13.
     */
    @Test
    public void colorsAreWellSeparated()
    {
        var colors = colors();

        assertThat("first 12", closestPair(colors.subList(0, 12)), greaterThanOrEqualTo(25.0));
        assertThat("first 30", closestPair(colors.subList(0, 30)), greaterThanOrEqualTo(20.0));
        assertThat("first 60", closestPair(colors.subList(0, 60)), greaterThanOrEqualTo(15.0));
        assertThat("all", closestPair(colors), greaterThanOrEqualTo(10.0));
    }

    @Test
    public void sequenceRepeatsAfterMaxSize()
    {
        var first = colors();

        var wheel = new ColorWheel();
        for (int ii = 0; ii < ColorWheel.MAX_SIZE; ii++)
            wheel.next();

        assertThat(wheel.next(), is(first.get(0)));
        assertThat(wheel.next(), is(first.get(1)));
    }
}
