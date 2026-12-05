package name.abuchen.portfolio.ui.views.dataseries;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.number.OrderingComparison.greaterThanOrEqualTo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import org.eclipse.swt.graphics.RGB;
import org.junit.Test;

@SuppressWarnings("nls")
public class ColorWheelTest
{
    /** relative luminance of the dark theme chart background (see dark.css) */
    private static final float DARK_BACKGROUND = ColorWheel.luminance(new RGB(0x51, 0x56, 0x58));

    private static final float WHITE_BACKGROUND = 1f;

    private static List<RGB> colors(int size)
    {
        var wheel = new ColorWheel(size);
        var answer = new ArrayList<RGB>();
        for (int ii = 0; ii < size; ii++)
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
        for (RGB rgb : colors(ColorWheel.MAX_SIZE))
        {
            float luminance = ColorWheel.luminance(rgb);
            assertThat(rgb + " on white", contrast(luminance, WHITE_BACKGROUND), greaterThanOrEqualTo(1.8));
            assertThat(rgb + " on dark", contrast(luminance, DARK_BACKGROUND), greaterThanOrEqualTo(1.8));
        }
    }

    @Test
    public void allColorsOfThePaletteAreDifferent()
    {
        var colors = colors(ColorWheel.MAX_SIZE);
        assertThat(new HashSet<>(colors).size(), is(colors.size()));
    }

    /**
     * The first colors matter most, because most charts show only a few
     * series. The thresholds are CIE76 distances: about 10 is easy to see
     * between two lines. The values measured are higher: 25, 18 and 12.
     */
    @Test
    public void colorsAreWellSeparated()
    {
        var colors = colors(ColorWheel.MAX_SIZE);

        assertThat("first 12", closestPair(colors.subList(0, 12)), greaterThanOrEqualTo(25.0));
        assertThat("first 30", closestPair(colors.subList(0, 30)), greaterThanOrEqualTo(20.0));
        assertThat("first 60", closestPair(colors.subList(0, 60)), greaterThanOrEqualTo(15.0));
        assertThat("all", closestPair(colors), greaterThanOrEqualTo(10.0));
    }

    @Test
    public void smallerWheelHasTheSameFirstColors()
    {
        assertThat(colors(5), is(colors(ColorWheel.MAX_SIZE).subList(0, 5)));
    }

    @Test
    public void sequenceRepeatsAfterSize()
    {
        var wheel = new ColorWheel(5);
        var first = new ArrayList<RGB>();
        for (int ii = 0; ii < 5; ii++)
            first.add(wheel.next());

        for (int ii = 0; ii < 5; ii++)
            assertThat(wheel.next(), is(first.get(ii)));
    }

    @Test
    public void sequenceRepeatsAfterMaxSizeEvenForLargerWheels()
    {
        var wheel = new ColorWheel(ColorWheel.MAX_SIZE * 2);
        var first = new ArrayList<RGB>();
        for (int ii = 0; ii < ColorWheel.MAX_SIZE; ii++)
            first.add(wheel.next());

        assertThat(wheel.next(), is(first.get(0)));
        assertThat(wheel.next(), is(first.get(1)));
    }

    @Test(expected = IllegalArgumentException.class)
    public void zeroSizeIsRejected()
    {
        new ColorWheel(0);
    }

    @Test(expected = IllegalArgumentException.class)
    public void negativeSizeIsRejected()
    {
        new ColorWheel(-1);
    }
}
