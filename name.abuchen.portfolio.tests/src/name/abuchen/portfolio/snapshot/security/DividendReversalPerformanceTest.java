package name.abuchen.portfolio.snapshot.security;

import static org.hamcrest.CoreMatchers.instanceOf;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.closeTo;

import java.time.LocalDate;

import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.junit.TestCurrencyConverter;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.CostMethod;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.TaxesAndFees;
import name.abuchen.portfolio.model.Transaction.Unit;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.MoneyCollectors;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.snapshot.ClientPerformanceSnapshot;
import name.abuchen.portfolio.snapshot.ClientPerformanceSnapshot.CategoryType;
import name.abuchen.portfolio.snapshot.security.BaseSecurityPerformanceRecord.Periodicity;
import name.abuchen.portfolio.util.Interval;

@SuppressWarnings("nls")
public class DividendReversalPerformanceTest
{
    private static final Interval YEAR = Interval.of(LocalDate.parse("2024-12-31"), LocalDate.parse("2025-12-31"));

    private Client client;
    private Security security;

    @Before
    public void setup()
    {
        client = new Client();
        security = new SecurityBuilder().addPrice("2023-01-01", Values.Quote.factorize(100)).addTo(client);
    }

    private static Money eur(double amount)
    {
        return Money.of(CurrencyUnit.EUR, Values.Amount.factorize(amount));
    }

    private static long amount(double amount)
    {
        return Values.Amount.factorize(amount);
    }

    private AccountBuilder account()
    {
        return new AccountBuilder().deposit_("2023-01-01", amount(1000));
    }

    /** gross 100, taxes 25 */
    private AccountBuilder dividend(AccountBuilder builder, String date)
    {
        return builder.dividend(date, amount(75), amount(25), security);
    }

    private Account build(AccountBuilder builder)
    {
        var account = builder.addTo(client);
        new PortfolioBuilder(account) //
                        .buy(security, "2023-01-01", Values.Share.factorize(10), amount(1000)) //
                        .addTo(client);
        return account;
    }

    private LazySecurityPerformanceRecord record(Interval interval)
    {
        return LazySecurityPerformanceSnapshot.create(client, new TestCurrencyConverter(), interval)
                        .getRecord(security).orElseThrow();
    }

    /** dividend of 100 is reversed and replaced by one of 80 (taxes 20) */
    private Account buildCorrection()
    {
        var builder = dividend(account(), "2025-06-01").dividend_reversal("2025-09-01");
        return build(builder.dividend("2025-09-01", amount(60), amount(20), security));
    }

    @Test
    public void testCorrectedDividend()
    {
        buildCorrection();
        var record = record(YEAR);

        assertThat(record.getDelta(), is(eur(60)));
        assertThat(record.getDeltaPercent(), closeTo(0.06, 0.000001));
        assertThat(record.getTaxes(), is(eur(20)));
        assertThat(record.getFees(), is(eur(0)));
        assertThat(record.getCost(CostMethod.FIFO, TaxesAndFees.INCLUDED), is(eur(1000)));

        assertThat(record.getSumOfDividends(), is(eur(80)));
        assertThat(record.getDividendEventCount(), is(1));
        assertThat(record.getLastDividendPayment(), is(LocalDate.parse("2025-09-01")));
        assertThat(record.getPeriodicity(), is(Periodicity.UNKNOWN));
        assertThat(record.getRateOfReturnPerYear(), closeTo(0.08, 0.000001));
        assertThat(record.getTotalRateOfReturnDiv(CostMethod.FIFO), closeTo(0.08, 0.000001));

        // before taxes: 100 in June, -100 and 80 in September
        assertThat(npv(record.getIrr(), 100, -20), closeTo(0, 0.01));
    }

    /**
     * Net present value of an investment of 1000 with the given cash flows on
     * 2025-06-01 (day 152) and 2025-09-01 (day 244).
     */
    private static double npv(double irr, double june, double september)
    {
        return -1000 + june * Math.pow(1 + irr, -152 / 365d) + september * Math.pow(1 + irr, -244 / 365d)
                        + 1000 / (1 + irr);
    }

    @Test
    public void testFeesAreTakenBack()
    {
        buildCorrection().getTransactions().stream().filter(t -> t.getAmount() == amount(75))
                        .forEach(t -> t.addUnit(new Unit(Unit.Type.FEE, eur(5))));
        var record = record(YEAR);

        assertThat(record.getFees(), is(eur(0)));
        assertThat(record.getTaxes(), is(eur(20)));
        assertThat(record.getDividendEventCount(), is(1));
    }

    @Test
    public void testCompleteReversal()
    {
        build(dividend(account(), "2025-06-01").dividend_reversal("2025-09-01"));
        var record = record(YEAR);

        assertThat(record.getDelta(), is(eur(0)));
        assertThat(record.getTaxes(), is(eur(0)));
        assertThat(record.getSumOfDividends(), is(eur(0)));
        assertThat(record.getDividendEventCount(), is(0));
        assertThat(record.getLastDividendPayment(), is(nullValue()));
        assertThat(record.getPeriodicity(), is(Periodicity.NONE));
        assertThat(record.getRateOfReturnPerYear(), is(0d));
    }

    @Test
    public void testReversalOfDividendInEarlierPeriod()
    {
        buildCorrection();
        var record = record(Interval.of(LocalDate.parse("2025-08-31"), LocalDate.parse("2025-12-31")));

        assertThat(record.getDelta(), is(eur(-15)));
        assertThat(record.getTaxes(), is(eur(-5)));
        assertThat(record.getSumOfDividends(), is(eur(-20)));
        assertThat(record.getDividendEventCount(), is(1));
        assertThat(record.getRateOfReturnPerYear(), closeTo(-0.02, 0.000001));
    }

    @Test
    public void testPeriodWithReversalOnly()
    {
        build(dividend(account(), "2025-06-01").dividend_reversal("2025-09-01"));
        var record = record(Interval.of(LocalDate.parse("2025-08-31"), LocalDate.parse("2025-12-31")));

        assertThat(record.getDelta(), is(eur(-75)));
        assertThat(record.getSumOfDividends(), is(eur(-100)));
        assertThat(record.getDividendEventCount(), is(0));
        assertThat(record.getPeriodicity(), is(Periodicity.NONE));
        assertThat(record.getRateOfReturnPerYear(), closeTo(-0.1, 0.000001));
    }

    @Test
    public void testLinkedDividendIsReversedAmongEqualDividends()
    {
        // the reversal takes back the second of four equal dividends
        var builder = dividend(dividend(account(), "2025-01-01"), "2025-04-01").dividend_reversal("2025-11-01");
        build(dividend(dividend(builder, "2025-07-01"), "2025-10-01"));
        var record = record(YEAR);

        assertThat(record.getSumOfDividends(), is(eur(300)));
        assertThat(record.getDividendEventCount(), is(3));
        assertThat(record.getLastDividendPayment(), is(LocalDate.parse("2025-10-01")));
        // 273 days between three instead of four payments
        assertThat(record.getPeriodicity(), is(Periodicity.SEMIANNUAL));
        assertThat(record.getRateOfReturnPerYear(), closeTo(0.3, 0.000001));
    }

    @Test
    public void testReversalAfterPeriodKeepsPayment()
    {
        build(dividend(account(), "2025-06-01").dividend_reversal("2026-02-01"));
        var record = record(YEAR);

        assertThat(record.getSumOfDividends(), is(eur(100)));
        assertThat(record.getDividendEventCount(), is(1));
        assertThat(record.getLastDividendPayment(), is(LocalDate.parse("2025-06-01")));
        assertThat(record.getRateOfReturnPerYear(), closeTo(0.1, 0.000001));
    }

    @Test
    public void testDividendBookedAgainOnDayOfReversal()
    {
        build(dividend(dividend(account(), "2025-06-01").dividend_reversal("2025-09-01"), "2025-09-01"));
        var record = record(YEAR);

        assertThat(record.getSumOfDividends(), is(eur(100)));
        assertThat(record.getDividendEventCount(), is(1));
        assertThat(record.getLastDividendPayment(), is(LocalDate.parse("2025-09-01")));
    }

    @Test
    public void testReversalOnSameDay()
    {
        build(dividend(account(), "2025-06-01").dividend_reversal("2025-06-01"));

        assertThat(record(YEAR).getDividendEventCount(), is(0));
    }

    @Test
    public void testEqualDividendInPeriodIsNotReversed()
    {
        // the reversed dividend was paid before the reporting period
        build(dividend(dividend(account(), "2025-06-01").dividend_reversal("2025-09-01"), "2025-08-01"));
        var record = record(Interval.of(LocalDate.parse("2025-06-30"), LocalDate.parse("2025-12-31")));

        assertThat(record.getSumOfDividends(), is(eur(0)));
        assertThat(record.getDividendEventCount(), is(1));
        assertThat(record.getLastDividendPayment(), is(LocalDate.parse("2025-08-01")));
        assertThat(record.getRateOfReturnPerYear(), closeTo(0, 0.000001));
    }

    @Test
    public void testReversalAfterSale()
    {
        var account = dividend(account(), "2025-06-01").dividend_reversal("2025-09-01").addTo(client);
        new PortfolioBuilder(account) //
                        .buy(security, "2023-01-01", Values.Share.factorize(10), amount(1000)) //
                        .sell(security, "2025-07-01", Values.Share.factorize(10), amount(1000)) //
                        .addTo(client);

        assertThat(record(YEAR).getDividendEventCount(), is(0));
        assertThat(record(YEAR).getRateOfReturnPerYear(), is(0d));
    }

    @Test
    public void testForeignCurrency()
    {
        security = new SecurityBuilder(CurrencyUnit.USD).addPrice("2014-12-31", Values.Quote.factorize(100))
                        .addTo(client);
        new AccountBuilder(CurrencyUnit.USD) //
                        .dividend("2015-01-05", amount(750), amount(250), security) //
                        .dividend_reversal("2015-01-12") //
                        .addTo(client);

        var interval = Interval.of(LocalDate.parse("2014-12-31"), LocalDate.parse("2015-01-16"));
        var record = record(interval);
        var converter = new TestCurrencyConverter();
        var gross = Money.of(CurrencyUnit.USD, amount(1000));
        var exchangeRateDifference = gross.with(converter.at(LocalDate.parse("2015-01-05")))
                        .subtract(gross.with(converter.at(LocalDate.parse("2015-01-12"))));

        assertThat(exchangeRateDifference.isZero(), is(false));
        assertThat(record.getSumOfDividends(), is(exchangeRateDifference));
        assertThat(record.getDividendEventCount(), is(0));
    }

    @Test
    public void testConsistentWithClientPerformance()
    {
        buildCorrection();
        var snapshot = new ClientPerformanceSnapshot(client, new TestCurrencyConverter(), YEAR);
        var records = LazySecurityPerformanceSnapshot.create(client, new TestCurrencyConverter(), YEAR).getRecords();

        assertThat(records.stream().map(r -> r.getSumOfDividends()).collect(MoneyCollectors.sum(CurrencyUnit.EUR)),
                        is(snapshot.getValue(CategoryType.EARNINGS)));
        assertThat(records.stream().map(r -> r.getTaxes()).collect(MoneyCollectors.sum(CurrencyUnit.EUR)),
                        is(snapshot.getValue(CategoryType.TAXES)));

        // before taxes; the reversed 100 are inbound, the corrected 80 outbound
        assertThat(record(YEAR).getTrueTimeWeightedRateOfReturn(), closeTo(1.1 * 1080 / 1100 - 1, 0.000001));
    }

    @Test
    public void testLineItem()
    {
        buildCorrection();
        var items = record(YEAR).getLineItems().stream()
                        .filter(CalculationLineItem.DividendReversal.class::isInstance).toList();

        assertThat(items.size(), is(1));
        assertThat(items.get(0), instanceOf(CalculationLineItem.DividendItem.class));
        assertThat(((CalculationLineItem.DividendReversal) items.get(0)).getGrossValue(), is(eur(100)));
        assertThat(items.get(0).getValue(), is(eur(75)));
    }
}
