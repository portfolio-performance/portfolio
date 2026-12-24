package name.abuchen.portfolio.ui.views.dataseries;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.time.LocalDate;
import java.util.ArrayList;

import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.TestCurrencyConverter;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.snapshot.PerformanceIndex;
import name.abuchen.portfolio.ui.views.dataseries.DataSeries.ClientDataSeries;
import name.abuchen.portfolio.util.Interval;

@SuppressWarnings("nls")
public class StatementOfAssetsSeriesBuilderTest
{
    private PerformanceIndex index;

    @Before
    public void setup()
    {
        var client = new Client();

        new AccountBuilder() //
                        .deposit_("2025-01-06", Values.Amount.factorize(100)) //
                        .interest("2025-01-07", Values.Amount.factorize(5)) //
                        .deposit_("2025-01-08", Values.Amount.factorize(50)) //
                        .interest("2025-01-08", Values.Amount.factorize(2)) //
                        .addTo(client);

        index = PerformanceIndex.forClient(client, new TestCurrencyConverter(),
                        Interval.of(LocalDate.of(2025, 1, 5), LocalDate.of(2025, 1, 8)), new ArrayList<>());
    }

    @Test
    public void testValues()
    {
        assertThat(getValues(ClientDataSeries.TOTALS), is(new double[] { 0, 100, 105, 157 }));
        assertThat(getValues(ClientDataSeries.TRANSFERALS), is(new double[] { 0, 100, 0, 50 }));
        assertThat(getValues(ClientDataSeries.TRANSFERALS_ACCUMULATED), is(new double[] { 0, 100, 100, 150 }));
        assertThat(getValues(ClientDataSeries.INVESTED_CAPITAL), is(new double[] { 0, 100, 100, 150 }));
        assertThat(getValues(ClientDataSeries.ABSOLUTE_DELTA), is(new double[] { 0, 0, 5, 7 }));
        assertThat(getValues(ClientDataSeries.INTEREST), is(new double[] { 0, 0, 5, 2 }));
        assertThat(getValues(ClientDataSeries.INTEREST_ACCUMULATED), is(new double[] { 0, 0, 5, 7 }));
        assertThat(getValues(ClientDataSeries.EARNINGS), is(new double[] { 0, 0, 5, 2 }));
        assertThat(getValues(ClientDataSeries.DIVIDENDS), is(new double[] { 0, 0, 0, 0 }));
    }

    @Test
    public void testValuesWithTransactionsBeforeReportingPeriod()
    {
        var client = new Client();

        new AccountBuilder() //
                        .deposit_("2025-01-02", Values.Amount.factorize(100)) //
                        .interest("2025-01-03", Values.Amount.factorize(10)) //
                        .fees____("2025-01-06", Values.Amount.factorize(2)) //
                        .tax_____("2025-01-07", Values.Amount.factorize(3)) //
                        .deposit_("2025-01-08", Values.Amount.factorize(50)) //
                        .fees____("2025-01-08", Values.Amount.factorize(1)) //
                        .addTo(client);

        index = PerformanceIndex.forClient(client, new TestCurrencyConverter(),
                        Interval.of(LocalDate.of(2025, 1, 5), LocalDate.of(2025, 1, 8)), new ArrayList<>());

        assertThat(getValues(ClientDataSeries.TOTALS), is(new double[] { 110, 108, 105, 154 }));
        assertThat(getValues(ClientDataSeries.INVESTED_CAPITAL), is(new double[] { 110, 110, 110, 160 }));
        assertThat(getValues(ClientDataSeries.ABSOLUTE_INVESTED_CAPITAL), is(new double[] { 100, 100, 100, 150 }));
        assertThat(getValues(ClientDataSeries.ABSOLUTE_DELTA), is(new double[] { 0, -2, -5, -6 }));
        assertThat(getValues(ClientDataSeries.ABSOLUTE_DELTA_ALL_RECORDS), is(new double[] { 10, 8, 5, 4 }));
        assertThat(getValues(ClientDataSeries.FEES_ACCUMULATED), is(new double[] { 0, 2, 2, 3 }));
        assertThat(getValues(ClientDataSeries.TAXES_ACCUMULATED), is(new double[] { 0, 0, 3, 3 }));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testDeltaPercentageHasNoValues()
    {
        // only available in the performance chart
        getValues(ClientDataSeries.DELTA_PERCENTAGE);
    }

    private double[] getValues(ClientDataSeries aspect)
    {
        return StatementOfAssetsSeriesBuilder.getValues(index, aspect);
    }
}
