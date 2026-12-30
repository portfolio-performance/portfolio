package name.abuchen.portfolio.ui.util.chart;

import org.eclipse.swt.graphics.RGB;

/**
 * Colors for the slices of a pie chart, in slice order. Does not require an
 * SWT display.
 */
public final class PieColors
{
    private static final int SIZE = 11;
    private static final float STEP = 360.0f / SIZE;

    private static final float HUE = 262.3f;
    private static final float SATURATION = 0.464f;
    private static final float BRIGHTNESS = 0.886f;

    private static final float[][] LATER_ROUNDS = { { 0.36f, 0.96f }, { 0.58f, 0.80f } };

    private int nextSlice = 0;

    public RGB next()
    {
        int round = nextSlice / SIZE;
        int slice = nextSlice % SIZE;
        nextSlice++;

        if (round == 0)
        {
            float brightness = Math.min(1.0f, BRIGHTNESS + (0.05f * (slice / (float) SIZE)));
            return new RGB((HUE + (STEP * slice)) % 360f, SATURATION, brightness);
        }

        // each round places its hues into the gaps left by the earlier
        // rounds instead of repeating them (issue #2829)
        float hue = HUE + STEP * (slice + radicalInverse(round));
        // the hues of one generation (round 1, rounds 2-3, rounds 4-7, ...)
        // sit next to those of the previous one, so alternate per generation
        int generation = 31 - Integer.numberOfLeadingZeros(round);
        float[] tier = LATER_ROUNDS[generation % LATER_ROUNDS.length];
        return new RGB(hue % 360f, tier[0], tier[1]);
    }

    // van der Corput sequence: 1/2, 1/4, 3/4, 1/8, 5/8, ...
    private static float radicalInverse(int n)
    {
        float result = 0f;
        float fraction = 0.5f;
        while (n > 0)
        {
            if ((n & 1) != 0)
                result += fraction;
            fraction /= 2;
            n >>= 1;
        }
        return result;
    }
}
