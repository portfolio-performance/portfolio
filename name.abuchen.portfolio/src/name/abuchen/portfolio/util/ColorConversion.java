package name.abuchen.portfolio.util;

import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.RGBA;

public class ColorConversion
{
    private ColorConversion()
    {
    }

    public static RGB hex2RGB(String hex)
    {
        return hex2RGBA(hex).rgb;
    }

    public static RGBA hex2RGBA(String hex)
    {
        try
        {
            long i = Long.decode(hex).longValue();
            return new RGBA((int) ((i >> 16) & 0xFF), // R
                            (int) ((i >> 8) & 0xFF), // G
                            (int) (i & 0xFF), // B
                            (int) ((i >> 24) & 0xFF) // A
            );
        }
        catch (NumberFormatException ignore)
        {
            return new RGBA(0, 0, 0, 0);
        }
    }

    public static float[] toHSB(String hex)
    {
        return hex2RGB(hex).getHSB();
    }

    public static String toHex(RGB rgb)
    {
        return toHex(rgb.red, rgb.green, rgb.blue);
    }

    public static String toHex(RGBA rgba)
    {
        return toHex(rgba.alpha, rgba.rgb.red, rgba.rgb.green, rgba.rgb.blue);
    }

    public static String toHex(int red, int green, int blue)
    {
        return String.format("#%02x%02x%02x", red, green, blue); //$NON-NLS-1$
    }

    public static String toHex(int alpha, int red, int green, int blue)
    {
        return String.format("#%02x%02x%02x%02x", alpha, red, green, blue); //$NON-NLS-1$
    }

    public static String toHex(float hue, float saturation, float brightness)
    {
        return toHex(new RGB(hue, saturation, brightness));
    }

    private static final float GRAY_SATURATION = 0.05f;

    /**
     * Returns the color adjusted just enough to stand out against the
     * background: on a light background, pale colors get darker; on a dark
     * background, dark colors get brighter. Keeps hue and saturation, and two
     * colors keep their brightness order. Other colors are returned unchanged.
     */
    public static RGB ensureVisible(RGB color, RGB background)
    {
        float[] hsb = color.getHSB();
        float brightness = hsb[2];

        if (background.getHSB()[2] < 0.5f)
        {
            // dark colors vanish on a dark background regardless of saturation
            if (brightness >= 0.5f)
                return color;
            return new RGB(hsb[0], hsb[1], 0.35f + brightness * 0.3f);
        }

        float paleness = Math.max(0f, 1f - hsb[1] / 0.25f);
        if (brightness <= 0.6f || paleness == 0f)
            return color;

        // compress instead of cap so that white and light gray stay distinct
        float compressed = 0.6f + (brightness - 0.6f) * 0.5f;
        return new RGB(hsb[0], hsb[1], brightness - (brightness - compressed) * paleness);
    }

    /**
     * Returns a color that is at least as bright and at most as saturated as
     * the given one, but not brighter than 0.9.
     */
    public static RGB brighter(RGB rgb)
    {
        float[] hsb = rgb.getHSB();
        float saturation = Math.max(hsb[1] / 2, hsb[1] - 0.2f);
        float brightness = Math.max(hsb[2], Math.min(0.9f, hsb[2] + 0.2f));
        return new RGB(hsb[0], saturation, brightness);
    }

    public static String brighter(String hex)
    {
        return toHex(brighter(hex2RGB(hex)));
    }

    /**
     * Returns a color that is at most as bright as the given one, but not
     * darker than 0.25. A gray stays gray.
     */
    public static RGB darker(RGB rgb)
    {
        float[] hsb = rgb.getHSB();
        // a gray has hue 0, more saturation would tint it red
        float saturation = hsb[1] < GRAY_SATURATION ? hsb[1] : Math.min(1f, hsb[1] + 0.2f);
        float brightness = Math.min(hsb[2], Math.max(0.25f, hsb[2] - 0.2f));
        return new RGB(hsb[0], saturation, brightness);
    }

    public static String darker(String hex)
    {
        return toHex(darker(hex2RGB(hex)));
    }
}
