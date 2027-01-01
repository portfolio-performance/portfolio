package name.abuchen.portfolio.ui.views;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.closeTo;

import java.time.LocalDate;

import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityPrice;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.ui.views.SecuritiesChart.ChartInterval;

@SuppressWarnings("nls")
public class ExponentialMovingAverageTest
{
    private static final LocalDate FIRST_DAY = LocalDate.parse("2024-01-01");

    private Security security;

    @Before
    public void createSecurity()
    {
        security = new Security();
        int[] quotes = { 10, 20, 30, 40, 50 };
        for (int i = 0; i < quotes.length; i++)
            security.addPrice(new SecurityPrice(FIRST_DAY.plusDays(i), Values.Quote.factorize(quotes[i])));
    }

    @Test
    public void testValues()
    {
        // smoothing factor for 3 days is 0.5
        double[] expected = { 10, 15, 22.5, 31.25, 40.625 };

        double[] values = calculate(FIRST_DAY);

        assertThat(values.length, is(expected.length));
        for (int i = 0; i < expected.length; i++)
            assertThat(values[i], closeTo(expected[i], 0.000001));
    }

    @Test
    public void testValueOfADayDoesNotDependOnStartOfInterval()
    {
        for (int i = 0; i < 5; i++)
        {
            double[] values = calculate(FIRST_DAY.plusDays(i));

            assertThat(values.length, is(5 - i));
            assertThat(values[values.length - 1], closeTo(40.625, 0.000001));
        }
    }

    @Test
    public void testNoLineIfAllPricesAreAfterTheInterval()
    {
        ChartLineSeriesAxes ema = new ExponentialMovingAverage(3, security,
                        new ChartInterval(FIRST_DAY.minusDays(10), FIRST_DAY.minusDays(1))).getEMA();

        assertThat(ema.getDates(), is(nullValue()));
        assertThat(ema.getValues(), is(nullValue()));
    }

    private double[] calculate(LocalDate start)
    {
        return new ExponentialMovingAverage(3, security, new ChartInterval(start, FIRST_DAY.plusDays(4))).getEMA()
                        .getValues();
    }
}
