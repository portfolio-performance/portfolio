package name.abuchen.portfolio.ui.views;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.MatcherAssert.assertThat;

import java.time.LocalDate;

import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityPrice;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.ui.views.SecuritiesChart.ChartInterval;

@SuppressWarnings("nls")
public class BollingerBandsTest
{
    private static final LocalDate FIRST_DAY = LocalDate.parse("2024-01-01");

    private Security security;

    @Before
    public void createSecurity()
    {
        security = new Security();
        for (int i = 0; i < 30; i++)
            security.addPrice(new SecurityPrice(FIRST_DAY.plusDays(i), Values.Quote.factorize(10 + i)));
    }

    @Test
    public void testNoLinesIfIntervalEndsBeforeFirstValue()
    {
        var bands = new BollingerBands(20, 2, security, new ChartInterval(FIRST_DAY, FIRST_DAY.plusDays(19)));

        for (var band : new ChartLineSeriesAxes[] { bands.getLowerBand(), bands.getMiddleBand(), bands.getUpperBand() })
        {
            assertThat(band.getDates(), is(nullValue()));
            assertThat(band.getValues(), is(nullValue()));
        }
    }

    @Test
    public void testLinesStartWithFirstValue()
    {
        var bands = new BollingerBands(20, 2, security, new ChartInterval(FIRST_DAY, FIRST_DAY.plusDays(20)));

        for (var band : new ChartLineSeriesAxes[] { bands.getLowerBand(), bands.getMiddleBand(), bands.getUpperBand() })
        {
            assertThat(band.getDates().length, is(1));
            assertThat(band.getDates()[0], is(FIRST_DAY.plusDays(20)));
        }
    }
}
