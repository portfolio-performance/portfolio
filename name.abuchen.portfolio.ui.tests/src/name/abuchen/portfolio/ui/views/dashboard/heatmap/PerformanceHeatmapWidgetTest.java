package name.abuchen.portfolio.ui.views.dashboard.heatmap;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;

import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Dashboard;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.snapshot.PerformanceIndex;
import name.abuchen.portfolio.snapshot.ReportingPeriod;
import name.abuchen.portfolio.ui.views.dashboard.DashboardData;
import name.abuchen.portfolio.ui.views.dataseries.DataSeries;
import name.abuchen.portfolio.ui.views.dataseries.DataSeriesCache;
import name.abuchen.portfolio.ui.views.dataseries.DataSeriesSet;
import name.abuchen.portfolio.util.Interval;

@SuppressWarnings("nls")
public class PerformanceHeatmapWidgetTest
{
    private static final double BENCHMARK_RETURN = 1.30 / 1.20 - 1;

    private final Client client = new Client();
    private final DataSeriesSet seriesSet = mock(DataSeriesSet.class);
    private final Dashboard.Widget widget = new Dashboard.Widget();
    private DashboardData data;
    private Security comparison;
    private DataSeries holding;
    private DataSeries benchmark;

    @Before
    public void setUp()
    {
        var account = new AccountBuilder().deposit_("2020-02-01", 10000).addTo(client);
        var security = new SecurityBuilder().addPrice("2020-02-01", Values.Quote.factorize(100))
                        .addPrice("2020-03-10", Values.Quote.factorize(110))
                        .addPrice("2020-04-05", Values.Quote.factorize(120))
                        .addPrice("2020-04-20", Values.Quote.factorize(144))
                        .addPrice("2020-05-25", Values.Quote.factorize(150))
                        .addPrice("2020-06-15", Values.Quote.factorize(165)).addTo(client);
        var portfolio = new PortfolioBuilder(account).buyPrice(security, "2020-02-02", 1, 100).addTo(client);
        comparison = new SecurityBuilder().addPrice("2020-04-10", Values.Quote.factorize(100))
                        .addPrice("2020-04-30", Values.Quote.factorize(110))
                        .addPrice("2020-05-15", Values.Quote.factorize(110)).addTo(client);
        holding = series(DataSeries.Type.PORTFOLIO, portfolio, portfolio.getUUID());
        benchmark = series(DataSeries.Type.SECURITY_BENCHMARK, comparison, comparison.getUUID());

        data = new DashboardData(client)
        {
            private final DataSeriesCache cache = new DataSeriesCache(client, getExchangeRateProviderFactory());

            @Override
            public DataSeriesSet getDataSeriesSet()
            {
                return seriesSet;
            }

            @Override
            public PerformanceIndex calculate(DataSeries series, Interval interval)
            {
                return cache.lookup(series, interval);
            }
        };
        var dashboard = new Dashboard("Performance heatmap");
        dashboard.getColumns().add(new Dashboard.Column());
        data.setDashboard(dashboard);
        data.setDefaultReportingPeriod(new ReportingPeriod.FromXtoY(
                        Interval.of(LocalDate.of(2019, 12, 31), LocalDate.of(2020, 12, 31))));

        widget.getConfiguration().put(Dashboard.Config.LAYOUT.name(), HeatmapOrnament.SUM.name());
    }

    @Test
    public void testBenchmarkClipsMonthlyReturnsToCommonDates()
    {
        var row = heatmap(holding, benchmark).getRow(0);

        assertThat(row.getData(3), closeTo(0.20 - BENCHMARK_RETURN, 1e-12));
        assertThat(row.getData(4), closeTo(0.0, 1e-12));
        assertThat(row.getData(2), nullValue());
        assertThat(row.getData(5), nullValue());
    }

    @Test
    public void testBenchmarkClipsYearlySumToCommonDates()
    {
        assertThat(heatmap(holding, benchmark).getRow(0).getData(12), closeTo(0.20 - BENCHMARK_RETURN, 1e-12));
    }

    @Test
    public void testWithoutBenchmarkUsesThePrimarySeriesDates()
    {
        var row = heatmap(holding, null).getRow(0);

        assertThat(row.getData(0), closeTo(0.0, 1e-12));
        assertThat(row.getData(2), closeTo(0.10, 1e-12));
        assertThat(row.getData(3), closeTo(0.309090909091, 1e-12));
        assertThat(row.getData(5), closeTo(0.10, 1e-12));
        assertThat(row.getData(12), closeTo(0.65, 1e-12));
    }

    @Test
    public void testPortfolioComparisonStartsAtLaterHolding()
    {
        var row = heatmap(holding, portfolioComparison(client, comparison)).getRow(0);

        assertThat(row.getData(2), nullValue());
        assertThat(row.getData(3), closeTo(0.10, 1e-12));
        assertThat(row.getData(12), closeTo(0.275, 1e-12));
    }

    @Test
    public void testBenchmarkAsPrimaryUsesSameReturnWithAndWithoutComparison()
    {
        assertThat(heatmap(benchmark, null).getRow(0).getData(3), closeTo(BENCHMARK_RETURN, 1e-12));
        var row = heatmap(benchmark, holding).getRow(0);
        assertThat(row.getData(3), closeTo(BENCHMARK_RETURN - 0.20, 1e-12));
        assertThat(row.getData(12), closeTo(BENCHMARK_RETURN - 0.20, 1e-12));
    }

    @Test
    public void testRelativeReturnUsesCommonDates()
    {
        widget.getConfiguration().put(Dashboard.Config.CALCULATION_METHOD.name(), ExcessReturnOperator.RELATIVE.name());
        var row = heatmap(holding, benchmark).getRow(0);
        double expected = 1.20 / (1 + BENCHMARK_RETURN) - 1;
        assertThat(row.getData(3), closeTo(expected, 1e-12));
        assertThat(row.getData(12), closeTo(expected, 1e-12));
    }

    @Test
    public void testDisjointSeriesHaveNoYearRow()
    {
        var later = new SecurityBuilder().addPrice("2020-06-01", Values.Quote.factorize(100))
                        .addPrice("2020-06-30", Values.Quote.factorize(110)).addTo(client);
        var baseline = series(DataSeries.Type.SECURITY_BENCHMARK, later, later.getUUID());
        assertThat(heatmap(benchmark, baseline).getRows().count(), is(0L));
    }

    private HeatmapModel<Double> heatmap(DataSeries primary, DataSeries baseline)
    {
        when(seriesSet.lookup(primary.getUUID())).thenReturn(primary);
        widget.getConfiguration().put(Dashboard.Config.DATA_SERIES.name(), primary.getUUID());
        if (baseline != null)
        {
            when(seriesSet.lookup(baseline.getUUID())).thenReturn(baseline);
            widget.getConfiguration().put(Dashboard.Config.SECONDARY_DATA_SERIES.name(), baseline.getUUID());
        }

        return new PerformanceHeatmapWidget(widget, data).getUpdateTask().get();
    }

    private static DataSeries portfolioComparison(Client client, Security security)
    {
        var account = new AccountBuilder().deposit_("2020-04-10", 10000).addTo(client);
        var portfolio = new PortfolioBuilder(account).buyPrice(security, "2020-04-10", 1, 100).addTo(client);
        return series(DataSeries.Type.PORTFOLIO, portfolio, portfolio.getUUID());
    }

    private static DataSeries series(DataSeries.Type type, Object instance, String id)
    {
        var series = mock(DataSeries.class);
        when(series.getType()).thenReturn(type);
        when(series.getInstance()).thenReturn(instance);
        when(series.getUUID()).thenReturn(id);
        when(series.isBenchmark()).thenReturn(type == DataSeries.Type.SECURITY_BENCHMARK);
        return series;
    }
}
