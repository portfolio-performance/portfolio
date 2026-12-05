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

    public static RGB brighter(RGB rgb)
    {
        float[] hsb = rgb.getHSB();
        float saturation = Math.max(0f, hsb[1] - 0.2f);
        float brightness = Math.min(1f, hsb[2] + 0.2f);
        return new RGB(hsb[0], saturation, brightness);
    }

    public static String brighter(String hex)
    {
        return toHex(brighter(hex2RGB(hex)));
    }

    public static RGB darker(RGB rgb)
    {
        float[] hsb = rgb.getHSB();
        float saturation = Math.min(1f, hsb[1] + 0.2f);
        float brightness = Math.max(0f, hsb[2] - 0.2f);
        return new RGB(hsb[0], saturation, brightness);
    }

    public static String darker(String hex)
    {
        return toHex(darker(hex2RGB(hex)));
    }

    /** relative luminance as defined by WCAG 2 */
    public static float luminance(RGB rgb)
    {
        return 0.2126f * linear(rgb.red) + 0.7152f * linear(rgb.green) + 0.0722f * linear(rgb.blue);
    }

    /** sRGB channel (0 to 255) to linear light (0 to 1) */
    public static float linear(int channel)
    {
        float c = channel / 255f;
        return c <= 0.04045f ? c / 12.92f : (float) Math.pow((c + 0.055f) / 1.055f, 2.4f);
    }

    /**
     * The lowest brightness at which the color reaches the given relative
     * luminance, or 1 if even full brightness does not.
     */
    public static float brightnessFor(float hue, float saturation, float luminance)
    {
        // luminance grows with the brightness
        float low = 0f;
        float high = 1f;
        for (int ii = 0; ii < 20; ii++)
        {
            float mid = (low + high) / 2f;
            if (luminance(new RGB(hue, saturation, mid)) < luminance)
                low = mid;
            else
                high = mid;
        }
        return high;
    }

    /**
     * The highest saturation, up to the given one, at which the color reaches
     * the given relative luminance at full brightness.
     */
    public static float saturationFor(float hue, float saturation, float luminance)
    {
        if (luminance(new RGB(hue, saturation, 1f)) >= luminance)
            return saturation;

        // at full brightness, luminance grows toward white (1) as the saturation drops
        float pale = 0f;
        float saturated = saturation;
        for (int ii = 0; ii < 20; ii++)
        {
            float mid = (pale + saturated) / 2f;
            if (luminance(new RGB(hue, mid, 1f)) >= luminance)
                pale = mid;
            else
                saturated = mid;
        }
        return pale;
    }
}
