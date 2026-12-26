package name.abuchen.portfolio.ui.views.dashboard.heatmap;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.util.Arrays;
import java.util.List;

import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Dashboard;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.snapshot.ReportingPeriod;
import name.abuchen.portfolio.ui.views.dashboard.DashboardData;

@SuppressWarnings("nls")
public class InvestmentHeatmapWidgetTest
{
    private Client client;

    @Before
    public void setup()
    {
        client = new Client();

        var security = new Security("Security", "EUR");
        client.addSecurity(security);

        var account = new AccountBuilder().addTo(client);

        new PortfolioBuilder(account) //
                        .buy(security, "2023-12-31", Values.Share.factorize(1), Values.Amount.factorize(999)) //
                        .buy(security, "2024-01-01", Values.Share.factorize(10), Values.Amount.factorize(1000)) //
                        .inbound_delivery(security, "2024-03-31", Values.Share.factorize(1),
                                        Values.Amount.factorize(100)) //
                        .sell(security, "2024-03-15", Values.Share.factorize(5), Values.Amount.factorize(600)) //
                        .buy(security, "2024-12-31", Values.Share.factorize(1), Values.Amount.factorize(110)) //
                        .buy(security, "2025-01-01", Values.Share.factorize(1), Values.Amount.factorize(999)) //
                        .addTo(client);
    }

    @Test
    public void testInvestmentsMinusRevenue()
    {
        assertThat(buildRow("INVESTMENTS_MINUS_REVENUE"),
                        is(values(1000, 0, -500, 0, 0, 0, 0, 0, 0, 0, 0, 110, 610, 610 / 12d)));
    }

    @Test
    public void testInvestmentsOnly()
    {
        assertThat(buildRow("INVESTMENTS"),
                        is(values(1000, 0, 100, 0, 0, 0, 0, 0, 0, 0, 0, 110, 1210, 1210 / 12d)));
    }

    /**
     * Returns the twelve months, the sum, and the average.
     */
    private List<Long> buildRow(String investmentType)
    {
        var widget = new Dashboard.Widget();
        widget.setLabel("");
        widget.getConfiguration().put(Dashboard.Config.REPORTING_PERIOD.name(),
                        new ReportingPeriod.YearX(2024).getCode());
        widget.getConfiguration().put(Dashboard.Config.EARNING_TYPE.name(), investmentType);
        widget.getConfiguration().put(Dashboard.Config.LAYOUT.name(), Average.AVERAGE.name());

        var data = new DashboardData(client);
        var dashboard = new Dashboard("id");
        dashboard.getColumns().add(new Dashboard.Column());
        data.setDashboard(dashboard);

        var model = new InvestmentHeatmapWidget(widget, data).build();

        assertThat(model.getRows().count(), is(1L));
        assertThat(model.getHeaderSize(), is(14));
        return model.getRow(0).getData().toList();
    }

    private List<Long> values(double... amounts)
    {
        return Arrays.stream(amounts).mapToObj(Values.Amount::factorize).toList();
    }
}
