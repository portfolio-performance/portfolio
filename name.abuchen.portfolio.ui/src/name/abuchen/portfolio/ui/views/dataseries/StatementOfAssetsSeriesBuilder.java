package name.abuchen.portfolio.ui.views.dataseries;

import static name.abuchen.portfolio.util.ArraysUtil.accumulateAndToDouble;
import static name.abuchen.portfolio.util.ArraysUtil.add;
import static name.abuchen.portfolio.util.ArraysUtil.toDouble;

import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.snapshot.PerformanceIndex;
import name.abuchen.portfolio.ui.util.chart.TimelineChart;
import name.abuchen.portfolio.ui.views.dataseries.DataSeries.ClientDataSeries;
import name.abuchen.portfolio.util.Interval;

public class StatementOfAssetsSeriesBuilder extends AbstractChartSeriesBuilder
{
    public StatementOfAssetsSeriesBuilder(TimelineChart chart, DataSeriesCache cache)
    {
        super(chart, cache);
    }

    public void build(DataSeries series, Interval reportingPeriod)
    {
        if (!series.isVisible())
            return;

        PerformanceIndex index = getCache().lookup(series, reportingPeriod);

        if (series.getType() == DataSeries.Type.CLIENT || series.getType() == DataSeries.Type.DERIVED_DATA_SERIES)
        {
            addClient(series, index);
        }
        else
        {
            var lineSeries = getChart().addDateSeries(series.getUUID(), index.getDates(),
                            toDouble(index.getTotals(), Values.Amount.divider()), series.getLabel());
            configure(series, lineSeries);
        }
    }

    private void addClient(DataSeries series, PerformanceIndex clientIndex)
    {
        var aspect = series.getInstance() instanceof DerivedDataSeries derived ? derived.getAspect()
                        : (ClientDataSeries) series.getInstance();

        var values = getValues(clientIndex, aspect);

        if (series.isLineChart())
        {
            var lineSeries = getChart().addDateSeries(series.getUUID(), clientIndex.getDates(), values,
                            series.getLabel());
            configure(series, lineSeries);
        }
        else
        {
            var barSeries = getChart().addDateBarSeries(series.getUUID(), clientIndex.getDates(), values,
                            series.getLabel());
            configure(series, barSeries);
        }
    }

    /**
     * Returns the values of the given data series, one per date of the index.
     */
    public static double[] getValues(PerformanceIndex index, ClientDataSeries aspect)
    {
        var divider = Values.Amount.divider();

        return switch (aspect)
        {
            case TOTALS -> toDouble(index.getTotals(), divider);
            case TRANSFERALS -> toDouble(index.getTransferals(), divider);
            case TRANSFERALS_ACCUMULATED -> accumulateAndToDouble(index.getTransferals(), divider);
            case INVESTED_CAPITAL -> toDouble(index.calculateInvestedCapital(), divider);
            case ABSOLUTE_INVESTED_CAPITAL -> toDouble(index.calculateAbsoluteInvestedCapital(), divider);
            case ABSOLUTE_DELTA -> toDouble(index.calculateDelta(), divider);
            case ABSOLUTE_DELTA_ALL_RECORDS -> toDouble(index.calculateAbsoluteDelta(), divider);
            case TAXES -> toDouble(index.getTaxes(), divider);
            case TAXES_ACCUMULATED -> accumulateAndToDouble(index.getTaxes(), divider);
            case DIVIDENDS -> toDouble(index.getDividends(), divider);
            case DIVIDENDS_ACCUMULATED -> accumulateAndToDouble(index.getDividends(), divider);
            case INTEREST -> toDouble(index.getInterest(), divider);
            case INTEREST_ACCUMULATED -> accumulateAndToDouble(index.getInterest(), divider);
            case INTEREST_CHARGE -> toDouble(index.getInterestCharge(), divider);
            case INTEREST_CHARGE_ACCUMULATED -> accumulateAndToDouble(index.getInterestCharge(), divider);
            case EARNINGS -> toDouble(add(index.getDividends(), index.getInterest()), divider);
            case EARNINGS_ACCUMULATED -> accumulateAndToDouble(add(index.getDividends(), index.getInterest()), divider);
            case FEES -> toDouble(index.getFees(), divider);
            case FEES_ACCUMULATED -> accumulateAndToDouble(index.getFees(), divider);
            default -> throw new IllegalArgumentException(aspect.name());
        };
    }
}
