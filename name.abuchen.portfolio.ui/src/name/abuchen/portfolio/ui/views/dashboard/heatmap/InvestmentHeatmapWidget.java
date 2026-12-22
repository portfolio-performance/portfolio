package name.abuchen.portfolio.ui.views.dashboard.heatmap;

import java.util.function.Function;
import java.util.function.Predicate;

import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Dashboard;
import name.abuchen.portfolio.model.Dashboard.Widget;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.money.CurrencyConverter;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.ui.Messages;
import name.abuchen.portfolio.ui.views.dashboard.ClientFilterConfig;
import name.abuchen.portfolio.ui.views.dashboard.DashboardData;
import name.abuchen.portfolio.ui.views.dashboard.EnumBasedConfig;
import name.abuchen.portfolio.ui.views.dashboard.WidgetDelegate;
import name.abuchen.portfolio.util.Interval;

public class InvestmentHeatmapWidget extends AbstractMonthlyHeatmapWidget
{
    enum InvestmentType
    {

        INVESTMENTS_MINUS_REVENUE(Messages.LabelHeatmapInvestmentsNoSellings,
                        t -> t.getType() == PortfolioTransaction.Type.BUY
                                        || t.getType() == PortfolioTransaction.Type.DELIVERY_INBOUND
                                        || t.getType() == PortfolioTransaction.Type.SELL
                                        || t.getType() == PortfolioTransaction.Type.DELIVERY_OUTBOUND), //
        INVESTMENTS(Messages.LabelHeatmapInvestmentsDirect, //
                        t -> t.getType() == PortfolioTransaction.Type.BUY
                                        || t.getType() == PortfolioTransaction.Type.DELIVERY_INBOUND);

        private String label;
        private Predicate<PortfolioTransaction> predicate;

        private InvestmentType(String label, Predicate<PortfolioTransaction> predicate)
        {
            this.label = label;
            this.predicate = predicate;
        }

        @Override
        public String toString()
        {
            return label;
        }

        public boolean isIncluded(PortfolioTransaction t)
        {
            return predicate.test(t);
        }
    }

    static class EarningsConfig extends EnumBasedConfig<InvestmentType>
    {
        public EarningsConfig(WidgetDelegate<?> delegate)
        {
            super(delegate, Messages.LabelHeatmapInvestmentsDirect, InvestmentType.class, Dashboard.Config.EARNING_TYPE,
                            Policy.EXACTLY_ONE);
        }
    }

    enum GrossNetType
    {
        NET(Messages.LabelAfterTaxAndFees, t -> t.getMonetaryAmount()), //
        GROSS(Messages.LabelBeforeTaxAndFees, t -> t.getGrossValue());

        private String label;
        private Function<PortfolioTransaction, Money> valueExtractor;

        private GrossNetType(String label, Function<PortfolioTransaction, Money> valueExtractor)
        {
            this.label = label;
            this.valueExtractor = valueExtractor;
        }

        @Override
        public String toString()
        {
            return label;
        }

        public Money getValue(PortfolioTransaction t)
        {
            return valueExtractor.apply(t);
        }
    }

    static class GrossNetConfig extends EnumBasedConfig<GrossNetType>
    {
        public GrossNetConfig(WidgetDelegate<?> delegate)
        {
            super(delegate, Messages.LabelGrossNetCalculation, GrossNetType.class, Dashboard.Config.NET_GROSS,
                            Policy.EXACTLY_ONE);
        }
    }

    public InvestmentHeatmapWidget(Widget widget, DashboardData data)
    {
        super(widget, data);

        addConfigAfter(ClientFilterConfig.class, new EarningsConfig(this));
        addConfigAfter(EarningsConfig.class, new GrossNetConfig(this));
    }

    @Override
    protected boolean hasLink()
    {
        // no view shows the same data
        return false;
    }

    @Override
    protected void linkActivated()
    {
        throw new UnsupportedOperationException();
    }

    @Override
    protected void processTransactions(int startYear, Interval interval, HeatmapModel<Long> model,
                    Client filteredClient)
    {
        CurrencyConverter converter = getDashboardData().getCurrencyConverter();
        InvestmentType type = get(EarningsConfig.class).getValue();
        GrossNetType grossNet = get(GrossNetConfig.class).getValue();

        filteredClient.getPortfolios().stream() //
                        .flatMap(a -> a.getTransactions().stream()) //
                        .filter(type::isIncluded) //
                        .filter(t -> interval.contains(t.getDateTime())).forEach(t -> {
                            int row = t.getDateTime().getYear() - startYear;
                            int col = t.getDateTime().getMonth().getValue() - 1;

                            Long value = converter.convert(t.getDateTime(), grossNet.getValue(t)).getAmount();
                            if (t.getType().isLiquidation())
                            {
                                value = -value;
                            }

                            Long oldValue = model.getRow(row).getData(col);

                            model.getRow(row).setData(col, oldValue + value);
                        });
    }
}
