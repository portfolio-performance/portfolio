package name.abuchen.portfolio.ui.util.chart;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

import org.junit.Test;

public class MousePressTest
{
    private static final MousePress PRESS = new MousePress(100, 50, 10_000);

    @Test
    public void aQuickReleaseInPlaceIsAClick()
    {
        assertThat(PRESS.isClickWhenReleasedAt(100, 50, 10_100), is(true));
    }

    @Test
    public void aReleaseWithinTheToleranceIsAClick()
    {
        assertThat(PRESS.isClickWhenReleasedAt(103, 47, 10_100), is(true));
    }

    @Test
    public void aReleaseAfterMovingIsNoClick()
    {
        assertThat(PRESS.isClickWhenReleasedAt(104, 50, 10_100), is(false));
        assertThat(PRESS.isClickWhenReleasedAt(100, 54, 10_100), is(false));
    }

    @Test
    public void aReleaseAtTheTimeLimitIsAClick()
    {
        assertThat(PRESS.isClickWhenReleasedAt(100, 50, 10_300), is(true));
    }

    @Test
    public void holdingTheButtonToReadTheToolTipIsNoClick()
    {
        assertThat(PRESS.isClickWhenReleasedAt(100, 50, 10_301), is(false));
        assertThat(PRESS.isClickWhenReleasedAt(100, 50, 15_000), is(false));
    }

    @Test
    public void aQuickReleaseIsAClickWhenTheEventTimeWrapsAround()
    {
        var press = new MousePress(100, 50, Integer.MAX_VALUE - 50);

        assertThat(press.isClickWhenReleasedAt(100, 50, Integer.MIN_VALUE + 50), is(true));
    }

    @Test
    public void holdingIsNoClickWhenTheEventTimeWrapsAround()
    {
        var press = new MousePress(100, 50, Integer.MAX_VALUE - 50);

        assertThat(press.isClickWhenReleasedAt(100, 50, Integer.MIN_VALUE + 500), is(false));
    }
}
