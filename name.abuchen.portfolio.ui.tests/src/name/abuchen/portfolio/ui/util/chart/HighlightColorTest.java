package name.abuchen.portfolio.ui.util.chart;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.number.IsCloseTo.closeTo;
import static org.hamcrest.number.OrderingComparison.greaterThan;
import static org.hamcrest.number.OrderingComparison.lessThan;

import org.eclipse.swt.graphics.RGB;
import org.junit.Test;

import name.abuchen.portfolio.ui.views.dataseries.ColorWheel;
import name.abuchen.portfolio.util.ColorConversion;

@SuppressWarnings("nls")
public class HighlightColorTest
{
    private static final RGB WHITE = new RGB(255, 255, 255);
    private static final RGB DARK = new RGB(0x51, 0x56, 0x58);

    private static double luminance(RGB rgb)
    {
        return ColorConversion.luminance(rgb);
    }

    @Test
    public void colorGetsDarkerOnLightBackground()
    {
        var color = new RGB(200, 90, 60);
        var boosted = HighlightColor.boost(color, WHITE);

        assertThat(luminance(boosted), closeTo(luminance(color) - HighlightColor.SHIFT, 0.01));
    }

    @Test
    public void colorGetsLighterOnDarkBackground()
    {
        var color = new RGB(200, 90, 60);
        var boosted = HighlightColor.boost(color, DARK);

        assertThat(luminance(boosted), closeTo(luminance(color) + HighlightColor.SHIFT, 0.01));
    }

    @Test
    public void hueIsKept()
    {
        var color = new RGB(200, 90, 60);

        for (var background : new RGB[] { WHITE, DARK })
            assertThat((double) HighlightColor.boost(color, background).getHSB()[0], closeTo(color.getHSB()[0], 2.0));
    }

    @Test
    public void paletteColorsChangeOnBothThemes()
    {
        var wheel = new ColorWheel();
        for (int ii = 0; ii < ColorWheel.MAX_SIZE; ii++)
        {
            var color = wheel.next();
            assertThat(luminance(HighlightColor.boost(color, WHITE)), lessThan(luminance(color) - 0.05));
            assertThat(luminance(HighlightColor.boost(color, DARK)), greaterThan(luminance(color) + 0.05));
        }
    }

    @Test
    public void colorThatCannotGetDarkerStaysBlack()
    {
        assertThat(HighlightColor.boost(new RGB(0, 0, 0), WHITE), is(new RGB(0, 0, 0)));
    }

    @Test
    public void whiteCannotGetLighter()
    {
        assertThat(HighlightColor.boost(WHITE, DARK), is(WHITE));
    }

    @Test
    public void colorThatCannotGetLighterAtFullBrightnessGetsPaler()
    {
        // blue is brighter than the dark background, but needs to be paler to
        // gain luminance
        var color = new RGB(60, 60, 255);
        var boosted = HighlightColor.boost(color, DARK);

        assertThat(luminance(boosted), closeTo(luminance(color) + HighlightColor.SHIFT, 0.01));
        assertThat((double) boosted.getHSB()[0], closeTo(color.getHSB()[0], 2.0));
    }

    @Test
    public void dimmedColorIsBlendedTowardTheBackground()
    {
        var dimmed = HighlightColor.dim(new RGB(200, 100, 0), new RGB(100, 100, 100));

        // 60% of the way to the background
        assertThat(dimmed, is(new RGB(140, 100, 60)));
    }

    @Test
    public void dimmedColorOfTheBackgroundIsTheBackground()
    {
        assertThat(HighlightColor.dim(DARK, DARK), is(DARK));
    }

    @Test
    public void dimmedColorsAreCloserToTheBackgroundInLuminance()
    {
        var wheel = new ColorWheel();
        for (int ii = 0; ii < ColorWheel.MAX_SIZE; ii++)
        {
            var color = wheel.next();
            for (var background : new RGB[] { WHITE, DARK })
                assertThat(Math.abs(luminance(HighlightColor.dim(color, background)) - luminance(background)),
                                lessThan(Math.abs(luminance(color) - luminance(background))));
        }
    }
}
