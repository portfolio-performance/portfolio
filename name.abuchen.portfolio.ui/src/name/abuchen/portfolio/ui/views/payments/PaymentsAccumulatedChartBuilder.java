package name.abuchen.portfolio.ui.views.payments;

import java.text.DateFormatSymbols;
import java.time.LocalDate;
import java.time.Month;
import java.util.Arrays;
import java.util.function.Consumer;

import org.eclipse.swt.SWT;
import org.eclipse.swtchart.Chart;
import org.eclipse.swtchart.IAxis;
import org.eclipse.swtchart.ILineSeries;
import org.eclipse.swtchart.ILineSeries.PlotSymbolType;
import org.eclipse.swtchart.ISeries.SeriesType;
import org.eclipse.swtchart.LineStyle;

import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.ui.Messages;
import name.abuchen.portfolio.ui.util.TabularDataSource;
import name.abuchen.portfolio.ui.util.chart.ChartLineWidth;
import name.abuchen.portfolio.ui.util.chart.TimelineChartToolTip;
import name.abuchen.portfolio.ui.util.format.AmountNumberFormat;
import name.abuchen.portfolio.ui.util.format.ThousandsNumberFormat;
import name.abuchen.portfolio.ui.views.payments.PaymentsViewModel.Line;

public class PaymentsAccumulatedChartBuilder implements PaymentsChartBuilder
{

    @Override
    public String getLabel()
    {
        return Messages.LabelPaymentsPerMonthAccumulated;
    }

    @Override
    public int getTabIndex()
    {
        return 6;
    }

    @Override
    public void configure(Chart chart, Consumer<TabularDataSource> selectionListener)
    {
        IAxis xAxis = chart.getAxisSet().getXAxis(0);
        xAxis.enableCategory(true);
        // format symbols returns 13 values as some calendars have 13 months
        xAxis.setCategorySeries(Arrays.copyOfRange(new DateFormatSymbols().getMonths(), 0, 12));

        IAxis yAxis = chart.getAxisSet().getYAxis(0);
        yAxis.getTick().setFormat(new ThousandsNumberFormat());

        TimelineChartToolTip toolTip = new TimelineChartToolTip(chart);
        toolTip.enableCategory(true);
        toolTip.setDefaultValueFormat(new AmountNumberFormat());
    }

    @Override
    public void createSeries(Chart chart, PaymentsViewModel model)
    {
        LocalDate now = LocalDate.now();
        boolean isJanuary = now.getMonth() == Month.JANUARY;

        for (int index = 0; index < model.getNoOfMonths(); index += 12)
        {
            int year = model.getStartYear() + (index / 12);

            var lineSeries = (ILineSeries<?>) chart.getSeriesSet().createSeries(SeriesType.LINE, String.valueOf(year));
            lineSeries.setDescription(lineSeries.getId());

            double[] series = new double[Math.min(12, model.getNoOfMonths() - index)];

            long value = 0;
            for (int ii = 0; ii < series.length; ii++)
            {
                value += model.getSum().getValue(index + ii);
                series[ii] = value / Values.Amount.divider();
            }
            lineSeries.setYSeries(series);

            lineSeries.setLineColor(PaymentsColors.getColor(year));
            lineSeries.setLineWidth(ChartLineWidth.get());
            lineSeries.setSymbolType(PlotSymbolType.NONE);
            lineSeries.setAntialias(SWT.ON);

            // if January is the only data point, then no line is drawn (there
            // is no February value to draw to). Therefore we make sure that at
            // least a symbol is drawn for the January data point
            if (isJanuary && year == now.getYear())
            {
                lineSeries.setSymbolSize(2);
                lineSeries.setSymbolType(PlotSymbolType.SQUARE);
            }

        }

        createExpectedSeries(chart, model);
    }

    private void createExpectedSeries(Chart chart, PaymentsViewModel model)
    {
        if (!model.showsExpectedDividends())
            return;

        for (int index = 0; index < model.getExpectedSum().getNoOfMonths(); index += 12)
        {
            double[] series = accumulateBookedAndExpected(model, index);
            if (series.length == 0)
                continue;

            int year = model.getStartYear() + (index / 12);

            var lineSeries = (ILineSeries<?>) chart.getSeriesSet().createSeries(SeriesType.LINE,
                            PaymentsViewModel.getExpectedLabel(year));
            lineSeries.setDescription(lineSeries.getId());
            lineSeries.setYSeries(series);

            lineSeries.setLineColor(PaymentsColors.getColor(year));
            lineSeries.setLineWidth(ChartLineWidth.get());
            lineSeries.setLineStyle(LineStyle.DASH);
            lineSeries.setSymbolType(PlotSymbolType.NONE);
            lineSeries.setAntialias(SWT.ON);

            // a single data point draws no line
            if (series.length == 1)
            {
                lineSeries.setSymbolSize(2);
                lineSeries.setSymbolType(PlotSymbolType.SQUARE);
            }
        }
    }

    /**
     * Returns the accumulated booked and expected payments of the year starting
     * at the given index, or an empty array if the year has no expected
     * payments. The values end with the last expected payment, but not before
     * the line of the booked payments: a payment expected in the previous month
     * may still be open while payments of the current month are booked.
     */
    /* package */ static double[] accumulateBookedAndExpected(PaymentsViewModel model, int index)
    {
        Line expected = model.getExpectedSum();

        int length = 0;
        for (int ii = 0; ii < 12; ii++)
        {
            if (expected.getValueOrZero(index + ii) != 0)
                length = ii + 1;
        }

        if (length == 0)
            return new double[0];

        length = Math.max(length, Math.min(12, model.getNoOfMonths() - index));

        double[] series = new double[length];

        long value = 0;
        for (int ii = 0; ii < series.length; ii++)
        {
            value += model.getSum().getValueOrZero(index + ii) + expected.getValueOrZero(index + ii);
            series[ii] = value / Values.Amount.divider();
        }

        return series;
    }
}
