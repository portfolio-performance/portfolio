package name.abuchen.portfolio.ui.util;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.snapshot.filter.ClientFilter;
import name.abuchen.portfolio.snapshot.filter.PortfolioClientFilter;

@SuppressWarnings("nls")
public class ClientFilterMenuTest
{
    @Test
    public void testWeightedFiltersComposeWithoutDoubleScaling()
    {
        Client client = new Client();
        Account account = new AccountBuilder().deposit_("2024-01-01", Values.Amount.factorize(100)).addTo(client);

        PortfolioClientFilter filter = new PortfolioClientFilter(Collections.emptyList(), List.of(account),
                        Map.of(account, Classification.ONE_HUNDRED_PERCENT / 2));

        Client filtered = ClientFilterMenu.applyFilter(filter, filter, client);
        assertThat(filtered.getAccounts().size(), is(1));

        var transactions = filtered.getAccounts().get(0).getTransactions();
        assertThat(transactions.size(), is(1));
        assertThat(transactions.get(0).getAmount(), is(Values.Amount.factorize(50)));
    }

    @Test
    public void testCustomFilterChangesReachOtherMenus()
    {
        Client client = new Client();
        Account accountA = new AccountBuilder().deposit_("2024-01-01", Values.Amount.factorize(100)).addTo(client);
        Account accountB = new AccountBuilder().deposit_("2024-01-01", Values.Amount.factorize(100)).addTo(client);

        ClientFilterMenu first = new ClientFilterMenu(client, null);
        ClientFilterMenu second = new ClientFilterMenu(client, null);

        var filter = new PortfolioClientFilter(Collections.emptyList(), List.of(accountA));
        first.getModifiableCustomItems().add(new ClientFilterMenu.Item("f1", "filter", accountA.getUUID(), filter));
        first.storeCustomItems();

        assertThat(second.getCustomItems().size(), is(1));

        second.select(second.getCustomItems().get(0));
        AtomicReference<ClientFilter> notified = new AtomicReference<>();
        second.addListener(notified::set);

        first.getModifiableCustomItems().get(0).setUUIDs(accountB.getUUID());
        first.storeCustomItems();

        assertThat(second.getSelectedItem().getUUIDs(), is(accountB.getUUID()));
        assertNotNull(notified.get());
    }

    @Test
    public void testDefinitionChangesAreReportedWithoutSelectionChange()
    {
        Client client = new Client();
        Account accountA = new AccountBuilder().deposit_("2024-01-01", Values.Amount.factorize(100)).addTo(client);
        Account accountB = new AccountBuilder().deposit_("2024-01-01", Values.Amount.factorize(100)).addTo(client);

        ClientFilterMenu first = new ClientFilterMenu(client, null);
        ClientFilterMenu second = new ClientFilterMenu(client, null);

        var filter = new PortfolioClientFilter(Collections.emptyList(), List.of(accountA));
        first.getModifiableCustomItems().add(new ClientFilterMenu.Item("f1", "filter", accountA.getUUID(), filter));
        first.storeCustomItems();

        Set<String> changedIds = new HashSet<>();
        AtomicBoolean selectionNotified = new AtomicBoolean(false);
        second.addDefinitionsChangedListener(changedIds::addAll);
        second.addListener(f -> selectionNotified.set(true));

        first.getModifiableCustomItems().get(0).setUUIDs(accountB.getUUID());
        first.storeCustomItems();

        assertTrue(changedIds.contains("f1"));
        assertFalse(selectionNotified.get());
    }

    @Test
    public void testDisposedMenuIsNotNotifiedOrReloaded()
    {
        Client client = new Client();
        Account accountA = new AccountBuilder().deposit_("2024-01-01", Values.Amount.factorize(100)).addTo(client);
        Account accountB = new AccountBuilder().deposit_("2024-01-01", Values.Amount.factorize(100)).addTo(client);

        ClientFilterMenu first = new ClientFilterMenu(client, null);
        ClientFilterMenu second = new ClientFilterMenu(client, null);

        var filter = new PortfolioClientFilter(Collections.emptyList(), List.of(accountA));
        first.getModifiableCustomItems().add(new ClientFilterMenu.Item("f1", "filter", accountA.getUUID(), filter));
        first.storeCustomItems();

        AtomicBoolean notified = new AtomicBoolean(false);
        second.addListener(f -> notified.set(true));
        second.dispose();

        first.getModifiableCustomItems().get(0).setUUIDs(accountB.getUUID());
        first.storeCustomItems();

        assertFalse(notified.get());
        assertThat(second.getCustomItems().get(0).getUUIDs(), is(accountA.getUUID()));
    }

    @Test
    public void testAllMenusAreReloadedBeforeListenersAreNotified()
    {
        Client client = new Client();
        Account accountA = new AccountBuilder().deposit_("2024-01-01", Values.Amount.factorize(100)).addTo(client);
        Account accountB = new AccountBuilder().deposit_("2024-01-01", Values.Amount.factorize(100)).addTo(client);

        ClientFilterMenu first = new ClientFilterMenu(client, null);
        ClientFilterMenu second = new ClientFilterMenu(client, null);
        ClientFilterMenu third = new ClientFilterMenu(client, null);

        var filter = new PortfolioClientFilter(Collections.emptyList(), List.of(accountA));
        first.getModifiableCustomItems().add(new ClientFilterMenu.Item("f1", "filter", accountA.getUUID(), filter));
        first.storeCustomItems();

        second.select(second.getCustomItems().get(0));
        third.select(third.getCustomItems().get(0));

        AtomicReference<String> thirdUuidsWhenSecondNotified = new AtomicReference<>();
        second.addListener(f -> thirdUuidsWhenSecondNotified.set(third.getSelectedItem().getUUIDs()));

        first.getModifiableCustomItems().get(0).setUUIDs(accountB.getUUID());
        first.storeCustomItems();

        assertThat(thirdUuidsWhenSecondNotified.get(), is(accountB.getUUID()));
    }
}
