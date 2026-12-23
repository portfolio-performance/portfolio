package name.abuchen.portfolio.ui.views.dashboard;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import org.junit.Test;

import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class IndicatorWidgetTest
{
    @Test
    public void testRatioWithZeroDivisorIsShownAsDash()
    {
        assertThat(IndicatorWidget.formatRatio(0.05 / 0.0), is("-"));
        assertThat(IndicatorWidget.formatRatio(-0.05 / 0.0), is("-"));
        assertThat(IndicatorWidget.formatRatio(0.0 / 0.0), is("-"));
    }

    @Test
    public void testRatioIsShownWithTwoDecimals()
    {
        assertThat(IndicatorWidget.formatRatio(-1.234), is(Values.PercentPlain.format(-1.234)));
    }
}
