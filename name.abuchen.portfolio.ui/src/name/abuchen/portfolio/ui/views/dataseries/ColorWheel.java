package name.abuchen.portfolio.ui.views.dataseries;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;

import org.eclipse.swt.graphics.RGB;

/**
 * Hands out the colors of a fixed palette in which each color is as far
 * (CIE76) from all colors before it as possible, so the first n colors are
 * well separated for any n.
 */
public class ColorWheel implements Iterator<RGB>
{
    /**
     * The sequence repeats after this many colors; the closest two are still
     * about 12 apart (CIE76).
     */
    public static final int MAX_SIZE = 120;

    /**
     * Relative luminance (WCAG 2) range that gives a contrast of at least 1.8
     * against white and the dark chart background (#515658).
     */
    static final float MIN_LUMINANCE = 0.23f;
    static final float MAX_LUMINANCE = 0.52f;

    private static final float FIRST_HUE = 262.3f;
    private static final float FIRST_SATURATION = 0.5f;
    private static final float FIRST_LUMINANCE = 0.42f;

    private static final int HUE_STEP = 4;
    private static final float[] SATURATIONS = { 0.40f, 0.55f, 0.70f, 0.85f };
    private static final float[] LUMINANCES = { 0.23f, 0.29f, 0.35f, 0.41f, 0.47f, 0.52f };

    private static final float TOLERANCE = 0.97f;

    /** build the palette on first use, not when the class is loaded */
    private static final class Palette
    {
        static final List<RGB> COLORS = build();

        private Palette()
        {
        }
    }

    private int index;
    private final int size;

    /**
     * @param size
     *            number of colors before the sequence repeats, at least 1;
     *            larger values are capped at {@link #MAX_SIZE}
     */
    public ColorWheel(int size)
    {
        if (size < 1)
            throw new IllegalArgumentException("size must be at least 1: " + size); //$NON-NLS-1$

        this.size = Math.min(size, MAX_SIZE);
    }

    @Override
    public boolean hasNext()
    {
        return true;
    }

    @Override
    public RGB next() // NOSONAR
    {
        return Palette.COLORS.get(index++ % size);
    }

    private static List<RGB> build()
    {
        // colorFor reduces the saturation of some hues, so different inputs
        // can give the same color
        var unique = new LinkedHashSet<RGB>();
        for (float hue = 0; hue < 360f; hue += HUE_STEP)
            for (float saturation : SATURATIONS)
                for (float luminance : LUMINANCES)
                    unique.add(colorFor(hue, saturation, luminance));

        var candidates = new ArrayList<>(unique);

        var labs = new ArrayList<double[]>(candidates.size());
        for (RGB rgb : candidates)
            labs.add(lab(rgb));

        var palette = new ArrayList<RGB>(MAX_SIZE);

        var first = colorFor(FIRST_HUE, FIRST_SATURATION, FIRST_LUMINANCE);
        palette.add(first);

        var firstLab = lab(first);
        var nearest = new double[candidates.size()];
        for (int ii = 0; ii < nearest.length; ii++)
            nearest[ii] = distance(labs.get(ii), firstLab);

        while (palette.size() < MAX_SIZE)
        {
            int best = 0;
            for (int ii = 1; ii < nearest.length; ii++)
                if (nearest[ii] > nearest[best])
                    best = ii;

            palette.add(candidates.get(best));

            var bestLab = labs.get(best);
            for (int ii = 0; ii < nearest.length; ii++)
                nearest[ii] = Math.min(nearest[ii], distance(labs.get(ii), bestLab));
        }

        return List.copyOf(palette);
    }

    /**
     * Some hues (blue) cannot reach the target luminance at the given
     * saturation, even at full brightness: they are desaturated until they can.
     */
    private static RGB colorFor(float hue, float saturation, float luminance)
    {
        float s = saturation;
        RGB rgb = withLuminance(hue, s, luminance);
        while (luminance(rgb) < luminance * TOLERANCE && s > 0.05f)
        {
            s -= 0.01f;
            rgb = withLuminance(hue, s, luminance);
        }
        return rgb;
    }

    /** the lowest brightness that reaches the target luminance, or full brightness if none does */
    private static RGB withLuminance(float hue, float saturation, float target)
    {
        float low = 0f;
        float high = 1f;
        for (int ii = 0; ii < 20; ii++)
        {
            float mid = (low + high) / 2f;
            if (luminance(new RGB(hue, saturation, mid)) < target)
                low = mid;
            else
                high = mid;
        }
        return new RGB(hue, saturation, high);
    }

    /** relative luminance as defined by WCAG 2 */
    public static float luminance(RGB rgb)
    {
        return 0.2126f * linear(rgb.red) + 0.7152f * linear(rgb.green) + 0.0722f * linear(rgb.blue);
    }

    /** sRGB channel (0 to 255) to linear light (0 to 1) */
    private static float linear(int channel)
    {
        float c = channel / 255f;
        return c <= 0.04045f ? c / 12.92f : (float) Math.pow((c + 0.055f) / 1.055f, 2.4f);
    }

    /** CIE76: Euclidean distance in CIELAB */
    static double distance(RGB a, RGB b)
    {
        return distance(lab(a), lab(b));
    }

    private static double distance(double[] a, double[] b)
    {
        return Math.sqrt(Math.pow(a[0] - b[0], 2) + Math.pow(a[1] - b[1], 2) + Math.pow(a[2] - b[2], 2));
    }

    /** sRGB to CIELAB (D65) */
    private static double[] lab(RGB rgb)
    {
        double r = linear(rgb.red);
        double g = linear(rgb.green);
        double b = linear(rgb.blue);

        double x = (0.4124 * r + 0.3576 * g + 0.1805 * b) / 0.95047;
        double y = 0.2126 * r + 0.7152 * g + 0.0722 * b;
        double z = (0.0193 * r + 0.1192 * g + 0.9505 * b) / 1.08883;

        double fx = labF(x);
        double fy = labF(y);
        double fz = labF(z);

        return new double[] { 116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz) };
    }

    private static double labF(double t)
    {
        return t > 0.008856 ? Math.cbrt(t) : 7.787 * t + 16.0 / 116.0;
    }

}
