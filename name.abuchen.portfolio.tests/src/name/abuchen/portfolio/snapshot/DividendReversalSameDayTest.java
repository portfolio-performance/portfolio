package name.abuchen.portfolio.snapshot;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.closeTo;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.UnaryOperator;

import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.junit.TestCurrencyConverter;
import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Classification.Assignment;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.CostMethod;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.TaxesAndFees;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.snapshot.ClientPerformanceSnapshot.CategoryType;
import name.abuchen.portfolio.snapshot.filter.ClientClassificationFilter;
import name.abuchen.portfolio.snapshot.filter.ClientFilter;
import name.abuchen.portfolio.snapshot.filter.ClientSecurityFilter;
import name.abuchen.portfolio.snapshot.filter.PortfolioClientFilter;
import name.abuchen.portfolio.snapshot.filter.WithoutTaxesFilter;
import name.abuchen.portfolio.snapshot.security.LazySecurityPerformanceSnapshot;
import name.abuchen.portfolio.util.Interval;

/**
 * A dividend that is reversed on the day of its payment must give the same
 * results as if the dividend had been deleted.
 */
@SuppressWarnings("nls")
public class DividendReversalSameDayTest
{
    private static final Interval PERIOD = Interval.of(LocalDate.parse("2014-12-31"), LocalDate.parse("2016-12-30"));

    private static class Scenario
    {
        private final Client client = new Client();
        private final Security security;
        private final AccountBuilder account;
        private Portfolio portfolio;

        Scenario(String currencyCode)
        {
            security = new SecurityBuilder().addPrice("2014-12-10", Values.Quote.factorize(100))
                            .addPrice("2015-06-10", Values.Quote.factorize(92))
                            .addPrice("2015-12-09", Values.Quote.factorize(115))
                            .addPrice("2015-12-10", Values.Quote.factorize(111))
                            .addPrice("2016-09-10", Values.Quote.factorize(124)).addTo(client);
            account = new AccountBuilder(currencyCode).deposit_("2014-12-05", Values.Amount.factorize(10000));
        }

        Scenario dividend(String date, double net, double taxes)
        {
            account.dividend(date, Values.Amount.factorize(net), Values.Amount.factorize(taxes), security);
            return this;
        }

        Scenario reversedDividend(String date, double net, double taxes)
        {
            dividend(date, net, taxes);
            account.dividend_reversal(date);
            return this;
        }

        Scenario build()
        {
            // the portfolio is always in EUR
            var dividends = account.addTo(client);
            var reference = CurrencyUnit.EUR.equals(dividends.getCurrencyCode()) ? dividends
                            : new AccountBuilder().deposit_("2014-12-05", Values.Amount.factorize(10000)).addTo(client);
            portfolio = new PortfolioBuilder(reference) //
                            .buy(security, "2014-12-10", Values.Share.factorize(50), Values.Amount.factorize(5000)) //
                            .buy(security, "2016-02-10", Values.Share.factorize(20), Values.Amount.factorize(2300)) //
                            .sell(security, "2016-08-10", Values.Share.factorize(10), Values.Amount.factorize(1200)) //
                            .addTo(client);
            return this;
        }

        Map<String, ClientFilter> filters()
        {
            var half = new Classification(new Classification("root", "Root"), "id", "Name");
            half.addAssignment(new Assignment(security, Classification.ONE_HUNDRED_PERCENT / 2));

            var filters = new LinkedHashMap<String, ClientFilter>();
            filters.put("client", c -> c);
            filters.put("without taxes", new WithoutTaxesFilter());
            filters.put("portfolio", new PortfolioClientFilter(portfolio));
            filters.put("security", new ClientSecurityFilter(security));
            filters.put("classification 50%", new ClientClassificationFilter(half));
            return filters;
        }

        Map<String, Object> results()
        {
            var results = new LinkedHashMap<String, Object>();
            var converter = new TestCurrencyConverter();

            filters().forEach((name, filter) -> {
                var filtered = filter.filter(client);

                var snapshot = new ClientPerformanceSnapshot(filtered, converter, PERIOD);
                for (var category : CategoryType.values())
                    results.put(name + ": " + category, snapshot.getValue(category));
                results.put(name + ": absolute delta", snapshot.getAbsoluteDelta());
                results.put(name + ": IRR", snapshot.getPerformanceIRR());

                var index = PerformanceIndex.forClient(filtered, converter, PERIOD, new ArrayList<>());
                results.put(name + ": TTWROR", index.getFinalAccumulatedPercentage());
                results.put(name + ": volatility", index.getVolatility().getStandardDeviation());

                var security = LazySecurityPerformanceSnapshot.create(filtered, converter, PERIOD)
                                .getRecord(this.security).orElseThrow();
                results.put(name + ": security delta", security.getDelta());
                results.put(name + ": security IRR", security.getIrr());
                results.put(name + ": security TTWROR", security.getTrueTimeWeightedRateOfReturn());
                results.put(name + ": security taxes", security.getTaxes());
                results.put(name + ": security cost", security.getCost(CostMethod.FIFO, TaxesAndFees.INCLUDED));
                results.put(name + ": dividends", security.getSumOfDividends());
                results.put(name + ": payments", security.getDividendEventCount());
                results.put(name + ": last payment", String.valueOf(security.getLastDividendPayment()));
                results.put(name + ": periodicity", security.getPeriodicity());
                results.put(name + ": rate of return per year", security.getRateOfReturnPerYear());
                results.put(name + ": total rate of return", security.getTotalRateOfReturnDiv(CostMethod.FIFO));
            });

            return results;
        }
    }

    private static void assertSameResults(UnaryOperator<Scenario> deleted, UnaryOperator<Scenario> reversed)
    {
        for (var currencyCode : new String[] { CurrencyUnit.EUR, CurrencyUnit.USD })
        {
            var expected = deleted.apply(new Scenario(currencyCode)).build().results();
            var actual = reversed.apply(new Scenario(currencyCode)).build().results();

            expected.forEach((name, value) -> {
                var reason = currencyCode + " " + name;
                if (value instanceof Double number)
                    assertThat(reason, (Double) actual.get(name), closeTo(number, tolerance(name)));
                else
                    assertThat(reason, actual.get(name), is(value));
            });
        }
    }

    /**
     * Filtered clients book each dividend against a deposit or removal. The
     * cash flows of the day change the performance of that day, as they do for
     * fees that are refunded on the same day.
     */
    private static double tolerance(String name)
    {
        return name.contains("TTWROR") || name.contains("volatility") ? 0.001 : 0.0000001;
    }

    private static Scenario differentDividends(Scenario scenario)
    {
        return scenario.dividend("2015-03-10", 71, 24).dividend("2015-06-10", 72, 24).dividend("2015-09-10", 73, 24)
                        .dividend("2016-03-10", 74, 24);
    }

    private static Scenario equalDividends(Scenario scenario)
    {
        return scenario.dividend("2015-03-10", 75, 25).dividend("2015-06-10", 75, 25).dividend("2015-09-10", 75, 25);
    }

    @Test
    public void testDifferentDividends()
    {
        assertSameResults(s -> differentDividends(s),
                        s -> differentDividends(s).reversedDividend("2015-12-10", 80, 27));
    }

    @Test
    public void testEqualDividends()
    {
        assertSameResults(s -> equalDividends(s), s -> equalDividends(s).reversedDividend("2016-06-10", 75, 25));
        assertSameResults(s -> equalDividends(s), s -> equalDividends(s.reversedDividend("2015-01-12", 75, 25)));
    }

    @Test
    public void testOnlyDividend()
    {
        assertSameResults(s -> s, s -> s.reversedDividend("2015-12-10", 80, 27));
    }

    @Test
    public void testCorrectedDividendOnSameDay()
    {
        assertSameResults(s -> differentDividends(s).dividend("2015-12-10", 60, 20),
                        s -> differentDividends(s).reversedDividend("2015-12-10", 80, 27).dividend("2015-12-10", 60,
                                        20));
    }
}
