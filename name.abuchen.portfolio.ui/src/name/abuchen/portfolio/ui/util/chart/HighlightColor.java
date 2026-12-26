package name.abuchen.portfolio.ui.util.chart;

import org.eclipse.swt.graphics.RGB;

import name.abuchen.portfolio.ui.views.dataseries.ColorWheel;

/**
 * A highlighted line keeps its hue, but its relative luminance (WCAG 2)
 * moves away from the background's, so that it stands out. Blues that cannot
 * get lighter at full brightness become paler instead.
 */
public final class HighlightColor
{
    /** change of the relative luminance */
    static final float SHIFT = 0.15f;

    /** share of the background in a dimmed color */
    static final float DIM = 0.6f;

    private HighlightColor()
    {
    }

    public static RGB dim(RGB color, RGB background)
    {
        return new RGB(blend(color.red, background.red), blend(color.green, background.green),
                        blend(color.blue, background.blue));
    }

    private static int blend(int channel, int background)
    {
        return Math.round(channel + (background - channel) * DIM);
    }

    public static RGB boost(RGB color, RGB background)
    {
        float current = ColorWheel.luminance(color);
        boolean lighter = current >= ColorWheel.luminance(background);
        float target = Math.max(0f, Math.min(1f, current + (lighter ? SHIFT : -SHIFT)));

        float[] hsb = color.getHSB();

        // luminance grows with the brightness: bisect
        float low = 0f;
        float high = 1f;
        for (int ii = 0; ii < 20; ii++)
        {
            float mid = (low + high) / 2f;
            if (ColorWheel.luminance(new RGB(hsb[0], hsb[1], mid)) < target)
                low = mid;
            else
                high = mid;
        }

        if (ColorWheel.luminance(new RGB(hsb[0], hsb[1], 1f)) >= target)
            return new RGB(hsb[0], hsb[1], high);

        // even full brightness is too dark: desaturate toward white (luminance 1) until the target is reached
        float saturated = hsb[1];
        float pale = 0f;
        for (int ii = 0; ii < 20; ii++)
        {
            float mid = (pale + saturated) / 2f;
            if (ColorWheel.luminance(new RGB(hsb[0], mid, 1f)) >= target)
                pale = mid;
            else
                saturated = mid;
        }
        return new RGB(hsb[0], pale, 1f);
    }
}
