package name.abuchen.portfolio.ui.util.chart;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.number.IsCloseTo.closeTo;

import java.util.function.DoubleUnaryOperator;

import org.junit.Test;

public class LineHitTestTest
{
    /** like the axes: whole pixels, and NaN becomes 0 */
    private static final DoubleUnaryOperator PIXELS = v -> (int) v;

    private static final double WINDOW = 6;

    private static double distance(double[] xs, double[] ys, double x, double y)
    {
        return LineHitTest.distance(xs, ys, x - WINDOW, x + WINDOW, PIXELS, PIXELS, x, y);
    }

    @Test
    public void distanceToAFlatLineIsTheVerticalDistance()
    {
        assertThat(distance(new double[] { 0, 100 }, new double[] { 50, 50 }, 30, 55), closeTo(5, 1e-9));
    }

    @Test
    public void distanceToASlopedLineIsThePerpendicularDistance()
    {
        // 45 degrees: the vertical distance would be 10, the real one is 7.07
        assertThat(distance(new double[] { 0, 100 }, new double[] { 0, 100 }, 50, 60), closeTo(7.071, 0.001));
    }

    @Test
    public void aVerticalLineIsHitAlongItsWholeLength()
    {
        // one pixel wide, 100 pixels high: the pointer is 2 to 3 pixels away
        // wherever it is along the line (the vertical distance at that x would
        // be up to 100)
        var xs = new double[] { 10, 11 };
        var ys = new double[] { 0, 100 };

        for (double y : new double[] { 5, 50, 95 })
            assertThat(distance(xs, ys, 13, y), closeTo(2.5, 0.6));
    }

    @Test
    public void beyondTheEndOfASegmentTheDistanceIsToItsEnd()
    {
        assertThat(distance(new double[] { 10, 20 }, new double[] { 0, 0 }, 22, 3), closeTo(Math.hypot(2, 3), 1e-9));
    }

    @Test
    public void pointerOutsideOfTheWindowDoesNotSeeTheLine()
    {
        var xs = new double[] { 10, 20 };
        var ys = new double[] { 0, 0 };

        assertThat(distance(xs, ys, 40, 0), is(Double.POSITIVE_INFINITY));
        assertThat(distance(xs, ys, -10, 0), is(Double.POSITIVE_INFINITY));
    }

    @Test
    public void segmentThatStartsBeforeTheWindowIsFound()
    {
        // no data point inside the window [94, 106]
        var xs = new double[] { 0, 200 };
        var ys = new double[] { 0, 0 };

        assertThat(distance(xs, ys, 100, 4), closeTo(4, 1e-9));
    }

    @Test
    public void emptyLineIsNeverHit()
    {
        assertThat(distance(new double[0], new double[0], 1, 1), is(Double.POSITIVE_INFINITY));
    }

    @Test
    public void singlePointIsMeasuredAsAPoint()
    {
        assertThat(distance(new double[] { 5 }, new double[] { 7 }, 8, 11), closeTo(5, 1e-9));
    }

    @Test
    public void gapInTheDataIsNotAHit()
    {
        var xs = new double[] { 0, 10, 20 };
        var ys = new double[] { 0, Double.NaN, 0 };

        assertThat(distance(xs, ys, 10, 0), is(Double.POSITIVE_INFINITY));
    }
}
