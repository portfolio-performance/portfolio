package name.abuchen.portfolio.ui.util.chart;

/**
 * Where and when the mouse button went down, with x and y in pixels and the
 * time in milliseconds of the SWT event.
 */
record MousePress(int x, int y, int time)
{
    /** in pixels */
    private static final int CLICK_TOLERANCE = 3;

    /** in milliseconds: a longer press reads the tool tip */
    private static final int CLICK_DURATION = 300;

    boolean isClickWhenReleasedAt(int releaseX, int releaseY, int releaseTime)
    {
        // subtracting ints stays correct when the event time wraps around
        return Math.abs(releaseX - x) <= CLICK_TOLERANCE && Math.abs(releaseY - y) <= CLICK_TOLERANCE
                        && releaseTime - time <= CLICK_DURATION;
    }
}
