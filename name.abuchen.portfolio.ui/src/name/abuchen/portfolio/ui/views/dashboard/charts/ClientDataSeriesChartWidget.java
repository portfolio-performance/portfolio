package name.abuchen.portfolio.ui.views.dashboard.charts;

import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;

import name.abuchen.portfolio.model.Dashboard;
import name.abuchen.portfolio.model.Dashboard.Widget;
import name.abuchen.portfolio.snapshot.PerformanceIndex;
import name.abuchen.portfolio.ui.Messages;
import name.abuchen.portfolio.ui.util.DataSeriesColors;
import name.abuchen.portfolio.ui.util.chart.TimelineChart;
import name.abuchen.portfolio.ui.util.format.AmountNumberFormat;
import name.abuchen.portfolio.ui.util.format.ThousandsNumberFormat;
import name.abuchen.portfolio.ui.views.dashboard.ChartHeightConfig;
import name.abuchen.portfolio.ui.views.dashboard.ChartShowYAxisConfig;
import name.abuchen.portfolio.ui.views.dashboard.DashboardData;
import name.abuchen.portfolio.ui.views.dashboard.DashboardResources;
import name.abuchen.portfolio.ui.views.dashboard.DataSeriesConfig;
import name.abuchen.portfolio.ui.views.dashboard.EnumBasedConfig;
import name.abuchen.portfolio.ui.views.dashboard.ReportingPeriodConfig;
import name.abuchen.portfolio.ui.views.dashboard.WidgetDelegate;
import name.abuchen.portfolio.ui.views.dataseries.DataSeries;
import name.abuchen.portfolio.ui.views.dataseries.DataSeries.ClientDataSeries;
import name.abuchen.portfolio.ui.views.dataseries.DataSeriesCache;
import name.abuchen.portfolio.ui.views.dataseries.StatementOfAssetsSeriesBuilder;
import name.abuchen.portfolio.util.Interval;
import name.abuchen.portfolio.util.TextUtil;

public class ClientDataSeriesChartWidget extends WidgetDelegate<PerformanceIndex>
{
    private final DataSeriesColors colors = DataSeriesColors.instance();

    private Label title;
    private TimelineChart chart;

    public enum ClientDataSeriesType
    {
        TOTALS(ClientDataSeries.TOTALS, Style.LINE, DataSeriesColors::totalsColor), //
        TRANSFERALS(ClientDataSeries.TRANSFERALS, Style.BAR, DataSeriesColors::transferalsColor), //
        TRANSFERALS_ACCUMULATED(ClientDataSeries.TRANSFERALS_ACCUMULATED, Style.AREA, //
                        DataSeriesColors::transferalsAccumulatedColor), //
        INVESTED_CAPITAL(ClientDataSeries.INVESTED_CAPITAL, Style.AREA, DataSeriesColors::investedCapitalColor), //
        ABSOLUTE_INVESTED_CAPITAL(ClientDataSeries.ABSOLUTE_INVESTED_CAPITAL, Style.AREA, //
                        DataSeriesColors::absoluteInvestedCapitalColor), //
        ABSOLUTE_DELTA(ClientDataSeries.ABSOLUTE_DELTA, Style.LINE, DataSeriesColors::absoluteDeltaColor), //
        ABSOLUTE_DELTA_ALL_RECORDS(ClientDataSeries.ABSOLUTE_DELTA_ALL_RECORDS, Style.LINE, //
                        DataSeriesColors::absoluteDeltaAllRecordColor), //
        DIVIDENDS(ClientDataSeries.DIVIDENDS, Style.BAR, DataSeriesColors::dividendsColor), //
        DIVIDENDS_ACCUMULATED(ClientDataSeries.DIVIDENDS_ACCUMULATED, Style.LINE, //
                        DataSeriesColors::dividendsAccumulatedColor), //
        INTEREST(ClientDataSeries.INTEREST, Style.BAR, DataSeriesColors::interestColor), //
        INTEREST_ACCUMULATED(ClientDataSeries.INTEREST_ACCUMULATED, Style.LINE, //
                        DataSeriesColors::interestAccumulatedColor), //
        INTEREST_CHARGE(ClientDataSeries.INTEREST_CHARGE, Style.BAR, DataSeriesColors::interestChargeColor), //
        INTEREST_CHARGE_ACCUMULATED(ClientDataSeries.INTEREST_CHARGE_ACCUMULATED, Style.LINE, //
                        DataSeriesColors::interestChargeAccumulatedColor), //
        EARNINGS(ClientDataSeries.EARNINGS, Style.BAR, DataSeriesColors::earningsColor), //
        EARNINGS_ACCUMULATED(ClientDataSeries.EARNINGS_ACCUMULATED, Style.LINE, //
                        DataSeriesColors::earningsAccumulatedColor), //
        FEES(ClientDataSeries.FEES, Style.BAR, DataSeriesColors::feesColor), //
        FEES_ACCUMULATED(ClientDataSeries.FEES_ACCUMULATED, Style.LINE, DataSeriesColors::feesAccumulatedColor), //
        TAXES(ClientDataSeries.TAXES, Style.BAR, DataSeriesColors::taxesColor), //
        TAXES_ACCUMULATED(ClientDataSeries.TAXES_ACCUMULATED, Style.AREA, DataSeriesColors::taxesAccumulatedColor);

        private enum Style
        {
            LINE, AREA, BAR
        }

        private final ClientDataSeries aspect;
        private final Style style;
        private final Function<DataSeriesColors, Color> color;

        private ClientDataSeriesType(ClientDataSeries aspect, Style style, Function<DataSeriesColors, Color> color)
        {
            this.aspect = aspect;
            this.style = style;
            this.color = color;
        }

        @Override
        public String toString()
        {
            return aspect.getLabel();
        }
    }

    /**
     * The order in which the series are drawn: later ones are plotted in front
     * of earlier ones.
     */
    /* package */ static final List<ClientDataSeriesType> DRAWING_ORDER = List.of( //
                    ClientDataSeriesType.INVESTED_CAPITAL, //
                    ClientDataSeriesType.ABSOLUTE_INVESTED_CAPITAL, //
                    ClientDataSeriesType.TRANSFERALS, //
                    ClientDataSeriesType.TRANSFERALS_ACCUMULATED, //
                    ClientDataSeriesType.TAXES, //
                    ClientDataSeriesType.TAXES_ACCUMULATED, //
                    ClientDataSeriesType.ABSOLUTE_DELTA, //
                    ClientDataSeriesType.ABSOLUTE_DELTA_ALL_RECORDS, //
                    ClientDataSeriesType.DIVIDENDS, //
                    ClientDataSeriesType.DIVIDENDS_ACCUMULATED, //
                    ClientDataSeriesType.INTEREST, //
                    ClientDataSeriesType.INTEREST_ACCUMULATED, //
                    ClientDataSeriesType.INTEREST_CHARGE, //
                    ClientDataSeriesType.INTEREST_CHARGE_ACCUMULATED, //
                    ClientDataSeriesType.EARNINGS, //
                    ClientDataSeriesType.EARNINGS_ACCUMULATED, //
                    ClientDataSeriesType.FEES, //
                    ClientDataSeriesType.FEES_ACCUMULATED, //
                    ClientDataSeriesType.TOTALS);

    static class AspectConfig extends EnumBasedConfig<ClientDataSeriesType>
    {
        public AspectConfig(WidgetDelegate<?> delegate)
        {
            super(delegate, Messages.LabelAspect, ClientDataSeriesType.class, Dashboard.Config.CLIENT_DATA_SERIES,
                            Policy.MULTIPLE);

            if (getValues().isEmpty())
            {
                getValues().add(ClientDataSeriesType.TOTALS);
                getValues().add(ClientDataSeriesType.INVESTED_CAPITAL);
                getValues().add(ClientDataSeriesType.ABSOLUTE_DELTA);
            }
        }
    }

    public ClientDataSeriesChartWidget(Widget widget, DashboardData dashboardData)
    {
        super(widget, dashboardData);

        addConfig(new DataSeriesConfig(this, false));
        addConfig(new AspectConfig(this));
        addConfig(new ReportingPeriodConfig(this));
        addConfig(new ChartShowYAxisConfig(this, true));
        addConfig(new ChartHeightConfig(this));
    }

    @Override
    public Composite createControl(Composite parent, DashboardResources resources)
    {
        Composite container = new Composite(parent, SWT.NONE);
        GridLayoutFactory.fillDefaults().numColumns(1).margins(5, 5).applyTo(container);

        title = new Label(container, SWT.NONE);
        title.setText(TextUtil.tooltip(getWidget().getLabel()));
        GridDataFactory.fillDefaults().grab(true, false).applyTo(title);

        chart = new TimelineChart(container);
        chart.getTitle().setVisible(false);
        chart.getTitle().setText(title.getText());
        chart.getAxisSet().getYAxis(0).getTick().setVisible(get(ChartShowYAxisConfig.class).getIsShowYAxis());
        chart.getToolTip().setDefaultValueFormat(new AmountNumberFormat());

        chart.getToolTip().reverseLabels(true);

        int yHint = get(ChartHeightConfig.class).getPixel();
        GridDataFactory.fillDefaults().hint(SWT.DEFAULT, yHint).grab(true, false).span(2, 1).applyTo(chart);

        getDashboardData().getStylingEngine().style(chart);

        container.layout();

        return container;
    }

    @Override
    public Control getTitleControl()
    {
        return title;
    }

    @Override
    public Supplier<PerformanceIndex> getUpdateTask()
    {
        DataSeriesCache cache = getDashboardData().getDataSeriesCache();

        DataSeries serie = get(DataSeriesConfig.class).getDataSeries();
        Interval interval = get(ReportingPeriodConfig.class).getReportingPeriod().toInterval(LocalDate.now());

        return () -> cache.lookup(serie, interval);
    }

    @Override
    public void update(PerformanceIndex index)
    {
        title.setText(TextUtil.tooltip(getWidget().getLabel()));

        try
        {
            chart.suspendUpdate(true);

            get(ChartHeightConfig.class).updateGridData(chart, title.getParent());

            chart.getTitle().setText(title.getText());

            for (var s : chart.getSeriesSet().getSeries())
                chart.getSeriesSet().deleteSeries(s.getId());

            chart.getAxisSet().getYAxis(0).getTick().setFormat(new ThousandsNumberFormat());
            chart.getAxisSet().getYAxis(0).getTick().setVisible(get(ChartShowYAxisConfig.class).getIsShowYAxis());

            var metrics = get(AspectConfig.class).getValues();

            for (var type : DRAWING_ORDER)
            {
                if (metrics.contains(type))
                    addSeries(index, type);
            }

            chart.adjustRange();
        }
        finally
        {
            chart.suspendUpdate(false);
        }
        chart.redraw();
    }

    private void addSeries(PerformanceIndex index, ClientDataSeriesType type)
    {
        var values = StatementOfAssetsSeriesBuilder.getValues(index, type.aspect);
        var color = type.color.apply(colors);

        var dataSeries = get(DataSeriesConfig.class).getDataSeries();
        var id = dataSeries.getUUID() + type;
        var label = type + " (" + dataSeries.getLabel() + ")"; //$NON-NLS-1$ //$NON-NLS-2$

        if (type.style == ClientDataSeriesType.Style.BAR)
        {
            var barSeries = chart.addDateBarSeries(id, index.getDates(), values, label);
            barSeries.setBarColor(color);
        }
        else
        {
            var lineSeries = chart.addDateSeries(id, index.getDates(), values, color, label);
            lineSeries.enableArea(type.style == ClientDataSeriesType.Style.AREA);
        }
    }
}
