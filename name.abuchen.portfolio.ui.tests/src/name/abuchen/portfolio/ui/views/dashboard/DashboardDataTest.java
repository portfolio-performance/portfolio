package name.abuchen.portfolio.ui.views.dashboard;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.snapshot.filter.PortfolioClientFilter;

public class DashboardDataTest
{
    @Test
    public void testClientFilterIsAppliedToFilteredClient()
    {
        Client client = new Client();

        Account accountA = new AccountBuilder().deposit_("2024-01-01", Values.Amount.factorize(100)).addTo(client);
        Account accountB = new AccountBuilder().deposit_("2024-01-01", Values.Amount.factorize(100)).addTo(client);

        var data = new DashboardData(client);

        assertThat(data.getFilteredClient(), is(client));

        data.setClientFilter(new PortfolioClientFilter(Collections.emptyList(), List.of(accountA)));

        assertThat(data.getFilteredClient().getAccounts().size(), is(1));

        // A widget filter is resolved against the dashboard-filtered client.
        assertThat(data.getFilteredClient(new PortfolioClientFilter(Collections.emptyList(), List.of(accountA)))
                        .getAccounts().size(), is(1));

        // Elements excluded by the dashboard filter cannot be recovered.
        assertThat(data.getFilteredClient(new PortfolioClientFilter(Collections.emptyList(), List.of(accountB)))
                        .getAccounts().size(), is(0));
    }

    @Test
    public void testWeightedClientFilterIsNotAppliedTwice()
    {
        Client client = new Client();

        Account accountA = new AccountBuilder().deposit_("2024-01-01", Values.Amount.factorize(100)).addTo(client);
        PortfolioClientFilter filter = new PortfolioClientFilter(Collections.emptyList(), List.of(accountA),
                        Map.of(accountA, Classification.ONE_HUNDRED_PERCENT / 2));

        var data = new DashboardData(client);
        data.setClientFilter(filter);

        var filteredClient = data.getFilteredClient(filter);
        assertThat(filteredClient.getAccounts().size(), is(1));

        var transactions = filteredClient.getAccounts().get(0).getTransactions();
        assertThat(transactions.size(), is(1));
        assertThat(transactions.get(0).getAmount(), is(Values.Amount.factorize(50)));
    }
}
