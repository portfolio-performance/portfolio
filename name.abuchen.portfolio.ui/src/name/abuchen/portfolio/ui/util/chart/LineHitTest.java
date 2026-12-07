package name.abuchen.portfolio.ui.util.chart;

import java.util.Arrays;
import java.util.function.DoubleUnaryOperator;

/**
 * Finds out which line of a chart is under the mouse pointer.
 */
public final class LineHitTest
{
    private LineHitTest()
    {
    }

    /**
     * Returns the distance in pixels from the pointer to the line drawn
     * through the data points, or {@link Double#POSITIVE_INFINITY} if the line
     * has no segment in the window. Measures to the drawn segments, not along
     * the y axis, so that steep lines are hit as easily as flat ones.
     *
     * @param xs
     *            ascending x values
     * @param ys
     *            y values, same length as xs
     * @param fromX
     *            start of the window in x values: only segments that overlap
     *            the window are looked at
     * @param toX
     *            end of the window in x values
     * @param pixelX
     *            converts an x value to pixels
     * @param pixelY
     *            converts a y value to pixels
     * @param x
     *            pointer, in pixels
     * @param y
     *            pointer, in pixels
     */
    public static double distance(double[] xs, double[] ys, double fromX, double toX, DoubleUnaryOperator pixelX,
                    DoubleUnaryOperator pixelY, double x, double y)
    {
        int length = xs.length;
        if (length == 0 || toX < xs[0] || fromX > xs[length - 1])
            return Double.POSITIVE_INFINITY;

        // the segment that starts before the window can reach into it
        int first = Math.max(0, insertionPoint(xs, fromX) - 1);
        int last = Math.min(length - 1, insertionPoint(xs, toX));

        double best = Double.POSITIVE_INFINITY;

        // a window that touches only one data point (or a line with only one)
        int segments = Math.max(1, last - first);
        for (int ii = first; ii < first + segments; ii++)
        {
            int next = Math.min(ii + 1, length - 1);

            // A gap in the data is nothing to point at. Checked before
            // converting: the axes turn NaN into the pixel 0.
            if (Double.isNaN(ys[ii]) || Double.isNaN(ys[next]))
                continue;

            double distance = distanceToSegment(x, y, pixelX.applyAsDouble(xs[ii]), pixelY.applyAsDouble(ys[ii]),
                            pixelX.applyAsDouble(xs[next]), pixelY.applyAsDouble(ys[next]));

            best = Math.min(best, distance);
        }
        return best;
    }

    private static int insertionPoint(double[] xs, double value)
    {
        int index = Arrays.binarySearch(xs, value);
        return index >= 0 ? index : -index - 1;
    }

    /**
     * Returns the distance from the point to the closest point of the segment
     * (including its ends).
     */
    static double distanceToSegment(double px, double py, double x1, double y1, double x2, double y2)
    {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double lengthSquared = dx * dx + dy * dy;

        // share of the way along the segment of the closest point
        double share = lengthSquared == 0 ? 0 : ((px - x1) * dx + (py - y1) * dy) / lengthSquared;
        share = Math.max(0, Math.min(1, share));

        return Math.hypot(px - (x1 + share * dx), py - (y1 + share * dy));
    }
}
