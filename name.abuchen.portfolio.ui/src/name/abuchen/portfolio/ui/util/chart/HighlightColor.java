package name.abuchen.portfolio.ui.util.chart;

import org.eclipse.swt.graphics.RGB;

import name.abuchen.portfolio.util.ColorConversion;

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
        float current = ColorConversion.luminance(color);
        boolean lighter = current >= ColorConversion.luminance(background);
        float target = Math.max(0f, Math.min(1f, current + (lighter ? SHIFT : -SHIFT)));

        float[] hsb = color.getHSB();
        float saturation = ColorConversion.saturationFor(hsb[0], hsb[1], target);
        return new RGB(hsb[0], saturation, ColorConversion.brightnessFor(hsb[0], saturation, target));
    }
}
