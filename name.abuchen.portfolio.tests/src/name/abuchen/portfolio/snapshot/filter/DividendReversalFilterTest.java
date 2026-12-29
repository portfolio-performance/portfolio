package name.abuchen.portfolio.snapshot.filter;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.junit.TestCurrencyConverter;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.AccountTransaction.Type;
import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Classification.Assignment;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.DividendReversalEntry;
import name.abuchen.portfolio.model.InvestmentVehicle;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Transaction.Unit;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.snapshot.ClientPerformanceSnapshot;
import name.abuchen.portfolio.snapshot.ClientPerformanceSnapshot.CategoryType;
import name.abuchen.portfolio.snapshot.security.LazySecurityPerformanceSnapshot;
import name.abuchen.portfolio.util.Interval;

@SuppressWarnings("nls")
public class DividendReversalFilterTest
{
    private static final int FULL = Classification.ONE_HUNDRED_PERCENT;
    private static final int HALF = Classification.ONE_HUNDRED_PERCENT / 2;

    private static class Scenario
    {
        private final Client client = new Client();
        private final Security security;
        private final Account account;
        private final Portfolio portfolio;

        Scenario()
        {
            security = new SecurityBuilder().addPrice("2024-01-01", Values.Quote.factorize(100)).addTo(client);
            account = new AccountBuilder().deposit_("2024-01-01", Values.Amount.factorize(1000)).addTo(client);
            portfolio = new PortfolioBuilder(account) //
                            .buy(security, "2024-01-01", Values.Share.factorize(10), Values.Amount.factorize(1000)) //
                            .addTo(client);
        }

        Scenario with(Type type, String date, double net, double taxes, double fees)
        {
            var tx = new AccountTransaction(LocalDate.parse(date).atStartOfDay(), CurrencyUnit.EUR,
                            Values.Amount.factorize(net), security, type);
            tx.addUnit(new Unit(Unit.Type.TAX, Money.of(CurrencyUnit.EUR, Values.Amount.factorize(taxes))));
            tx.addUnit(new Unit(Unit.Type.FEE, Money.of(CurrencyUnit.EUR, Values.Amount.factorize(fees))));
            account.addTransaction(tx);
            return this;
        }

        /** reverses the dividend that has been added last */
        Scenario reversedOn(String date)
        {
            new DividendReversalEntry(account, account.getTransactions().getLast(), LocalDate.parse(date)).insert();
            return this;
        }

        ClientFilter classification(Map<InvestmentVehicle, Integer> weights)
        {
            var classification = new Classification(new Classification("root", "Root"), "id", "Name");
            weights.forEach((vehicle, weight) -> classification.addAssignment(new Assignment(vehicle, weight)));
            return new ClientClassificationFilter(classification);
        }
    }

    private static Scenario withReversal()
    {
        return new Scenario() //
                        .with(Type.DIVIDENDS, "2025-06-01", 70, 25, 5) //
                        .reversedOn("2025-09-01") //
                        .with(Type.DIVIDENDS, "2025-09-01", 56, 20, 4);
    }

    private static Map<String, Function<Scenario, ClientFilter>> filters()
    {
        var filters = new LinkedHashMap<String, Function<Scenario, ClientFilter>>();

        filters.put("without taxes", s -> new WithoutTaxesFilter());
        filters.put("security", s -> new ClientSecurityFilter(s.security));

        filters.put("portfolio", s -> new PortfolioClientFilter(s.portfolio));
        filters.put("portfolio + account", s -> new PortfolioClientFilter(s.portfolio, s.account));
        filters.put("account", s -> new PortfolioClientFilter(List.of(), List.of(s.account)));
        filters.put("portfolio 50%",
                        s -> new PortfolioClientFilter(List.of(s.portfolio), List.of(), Map.of(s.portfolio, HALF)));
        filters.put("portfolio 50% + account", s -> new PortfolioClientFilter(List.of(s.portfolio), List.of(s.account),
                        Map.of(s.portfolio, HALF)));
        filters.put("portfolio + account 50%", s -> new PortfolioClientFilter(List.of(s.portfolio), List.of(s.account),
                        Map.of(s.account, HALF)));

        filters.put("classification: security", s -> s.classification(Map.of(s.security, FULL)));
        filters.put("classification: account", s -> s.classification(Map.of(s.account, FULL)));
        filters.put("classification: both", s -> s.classification(Map.of(s.security, FULL, s.account, FULL)));
        filters.put("classification: security 50%",
                        s -> s.classification(Map.of(s.security, HALF, s.account, FULL)));
        filters.put("classification: account 50%",
                        s -> s.classification(Map.of(s.security, FULL, s.account, HALF)));

        return filters;
    }

    private static ClientPerformanceSnapshot snapshot(Client client)
    {
        return new ClientPerformanceSnapshot(client, new TestCurrencyConverter(), LocalDate.parse("2024-12-31"),
                        LocalDate.parse("2025-12-31"));
    }

    @Test
    public void testReversalCancelsOriginalDividendInAllFilters()
    {
        filters().forEach((name, filter) -> {
            var actual = withReversal();
            var expected = new Scenario().with(Type.DIVIDENDS, "2025-09-01", 56, 20, 4);

            var actualSnapshot = snapshot(filter.apply(actual).filter(actual.client));
            var expectedSnapshot = snapshot(filter.apply(expected).filter(expected.client));

            for (var category : CategoryType.values())
                assertThat(name + " " + category, actualSnapshot.getValue(category),
                                is(expectedSnapshot.getValue(category)));
        });
    }

    @Test
    public void testAccountBalanceBetweenReversalAndOriginal()
    {
        // before the reversal, the filtered client is the same as without it

        filters().forEach((name, filter) -> {
            var actual = withReversal();
            var expected = new Scenario().with(Type.DIVIDENDS, "2025-06-01", 70, 25, 5);

            assertThat(name, balance(filter.apply(actual).filter(actual.client), "2025-08-31"),
                            is(balance(filter.apply(expected).filter(expected.client), "2025-08-31")));
        });
    }

    private static long balance(Client client, String date)
    {
        return client.getAccounts().stream()
                        .mapToLong(a -> a.getCurrentAmount(LocalDateTime.parse(date + "T00:00"))).sum();
    }

    @Test
    public void testLinkedDividendIsReversedInAllFilters()
    {
        filters().forEach((name, filter) -> {
            var actual = new Scenario().with(Type.DIVIDENDS, "2025-01-15", 70, 25, 5) //
                            .with(Type.DIVIDENDS, "2025-04-15", 70, 25, 5).reversedOn("2025-11-01")
                            .with(Type.DIVIDENDS, "2025-07-15", 70, 25, 5);
            var expected = new Scenario().with(Type.DIVIDENDS, "2025-01-15", 70, 25, 5) //
                            .with(Type.DIVIDENDS, "2025-07-15", 70, 25, 5);

            assertThat(name, payments(filter.apply(actual), actual), is(payments(filter.apply(expected), expected)));
        });
    }

    private static String payments(ClientFilter filter, Scenario scenario)
    {
        var interval = Interval.of(LocalDate.parse("2024-12-31"), LocalDate.parse("2025-12-31"));
        return LazySecurityPerformanceSnapshot
                        .create(filter.filter(scenario.client), new TestCurrencyConverter(), interval)
                        .getRecord(scenario.security)
                        .map(r -> r.getDividendEventCount() + " " + r.getLastDividendPayment() + " "
                                        + r.getPeriodicity() + " " + r.getSumOfDividends() + " "
                                        + Math.round(r.getRateOfReturnPerYear() * 1000000))
                        .orElse("none");
    }

    @Test
    public void testFilteredReversalIsLinkedToFilteredDividend()
    {
        filters().forEach((name, filter) -> {
            var scenario = withReversal();

            // the order of the transactions in the account does not matter
            var reversal = scenario.account.getTransactions().stream()
                            .filter(t -> t.getType() == Type.DIVIDEND_REVERSAL).findAny().orElseThrow();
            var original = (DividendReversalEntry) reversal.getCrossEntry();
            var dividend = original.getDividend();
            scenario.account.shallowDeleteTransaction(dividend, scenario.client);
            scenario.account.addTransaction(dividend);

            var transactions = filter.apply(scenario).filter(scenario.client).getAccounts().stream()
                            .flatMap(a -> a.getTransactions().stream()).toList();
            var reversals = transactions.stream().filter(t -> t.getType() == Type.DIVIDEND_REVERSAL).toList();

            // without the security, only cash flows remain
            assertThat(name, reversals.size(), is(name.endsWith("account") && !name.contains("+") ? 0 : 1));

            for (var filtered : reversals)
            {
                var entry = (DividendReversalEntry) filtered.getCrossEntry();
                assertThat(name, entry.getReversal() == filtered, is(true));
                assertThat(name, transactions.stream().anyMatch(t -> t == entry.getDividend()), is(true));
                assertThat(name, entry.getDividend().getDateTime(), is(dividend.getDateTime()));
                assertThat(name, entry.getDividend().getAmount(), is(filtered.getAmount()));
            }

            assertThat(name, dividend.getCrossEntry() == original, is(true));
            assertThat(name, reversal.getCrossEntry() == original, is(true));
        });
    }

    @Test
    public void testWithoutTaxesBooksGrossReversalAndDeposit()
    {
        var scenario = withReversal();
        var transactions = new WithoutTaxesFilter().filter(scenario.client).getAccounts().get(0).getTransactions();

        // the net reversal of 70 is split into 95 without taxes and a deposit
        assertThat(amountsOf(transactions, Type.DIVIDEND_REVERSAL), is(List.of(Values.Amount.factorize(95))));
        assertThat(amountsOf(transactions, Type.DEPOSIT),
                        is(List.of(Values.Amount.factorize(1000), Values.Amount.factorize(25))));
        assertThat(snapshot(new WithoutTaxesFilter().filter(scenario.client)).getValue(CategoryType.EARNINGS),
                        is(Money.of(CurrencyUnit.EUR, Values.Amount.factorize(80))));
    }

    @Test
    public void testSecurityFilterKeepsReversal()
    {
        var scenario = withReversal();
        var filtered = new ClientSecurityFilter(scenario.security).filter(scenario.client);
        var transactions = filtered.getAccounts().get(0).getTransactions();

        assertThat(amountsOf(transactions, Type.DIVIDEND_REVERSAL), is(List.of(Values.Amount.factorize(95))));
        assertThat(amountsOf(transactions, Type.DEPOSIT), is(List.of(Values.Amount.factorize(95))));
        assertThat(balance(filtered, "2025-12-31"), is(0L));
        assertThat(snapshot(filtered).getValue(CategoryType.EARNINGS),
                        is(Money.of(CurrencyUnit.EUR, Values.Amount.factorize(80))));
    }

    private static List<Long> amountsOf(List<AccountTransaction> transactions, Type type)
    {
        return transactions.stream().filter(t -> t.getType() == type).map(AccountTransaction::getAmount).toList();
    }
}
