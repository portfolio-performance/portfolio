package name.abuchen.portfolio.snapshot;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.closeTo;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;

import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.junit.TestCurrencyConverter;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Transaction.Unit;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.snapshot.ClientPerformanceSnapshot.CategoryType;
import name.abuchen.portfolio.util.Dates;
import name.abuchen.portfolio.util.Interval;

@SuppressWarnings("nls")
public class DividendReversalSnapshotTest
{
    private static final LocalDate START = LocalDate.parse("2024-12-31");
    private static final LocalDate END = LocalDate.parse("2025-12-31");

    private Client client;
    private Security security;
    private Account account;

    /**
     * Creates a dividend (gross 100, taxes 25) that is reversed three months
     * later and replaced by a lower one (gross 80, taxes 20).
     */
    @Before
    public void setup()
    {
        client = new Client();
        security = new SecurityBuilder().addPrice("2024-01-01", Values.Quote.factorize(100)).addTo(client);
        account = new AccountBuilder() //
                        .deposit_("2024-01-01", Values.Amount.factorize(1000)) //
                        .dividend("2025-06-01", Values.Amount.factorize(75), Values.Amount.factorize(25), security) //
                        .dividend_reversal("2025-09-01") //
                        .dividend("2025-09-01", Values.Amount.factorize(60), Values.Amount.factorize(20), security) //
                        .addTo(client);
        new PortfolioBuilder(account) //
                        .buy(security, "2024-01-01", Values.Share.factorize(10), Values.Amount.factorize(1000)) //
                        .addTo(client);
    }

    private static Money eur(double amount)
    {
        return Money.of(CurrencyUnit.EUR, Values.Amount.factorize(amount));
    }

    private ClientPerformanceSnapshot snapshot(LocalDate start, LocalDate end)
    {
        return new ClientPerformanceSnapshot(client, new TestCurrencyConverter(), start, end);
    }

    @Test
    public void testPerformanceSnapshot()
    {
        var snapshot = snapshot(START, END);

        assertThat(snapshot.getValue(CategoryType.INITIAL_VALUE), is(eur(1000)));
        assertThat(snapshot.getValue(CategoryType.EARNINGS), is(eur(80)));
        assertThat(snapshot.getValue(CategoryType.TAXES), is(eur(20)));
        assertThat(snapshot.getValue(CategoryType.FEES), is(eur(0)));
        assertThat(snapshot.getValue(CategoryType.TRANSFERS), is(eur(0)));
        assertThat(snapshot.getValue(CategoryType.FINAL_VALUE), is(eur(1060)));

        var positions = snapshot.getCategoryByType(CategoryType.EARNINGS).getPositions();
        assertThat(positions.size(), is(1));
        assertThat(positions.get(0).getSecurity(), is(security));
        assertThat(positions.get(0).getValue(), is(eur(80)));

        // the transaction lists are complete
        assertThat(snapshot.getEarnings().size(), is(3));
        assertThat(snapshot.getTaxes().size(), is(3));

        // internal rate of return ignores the cash flows within the client
        assertThat(snapshot.getPerformanceIRR(), closeTo(0.06, 0.0001));
    }

    @Test
    public void testReversalInLaterReportingPeriod()
    {
        var first = snapshot(START, LocalDate.parse("2025-08-31"));
        assertThat(first.getValue(CategoryType.EARNINGS), is(eur(100)));
        assertThat(first.getValue(CategoryType.TAXES), is(eur(25)));
        assertThat(first.getValue(CategoryType.FINAL_VALUE), is(eur(1075)));

        var second = snapshot(LocalDate.parse("2025-08-31"), END);
        assertThat(second.getValue(CategoryType.INITIAL_VALUE), is(eur(1075)));
        assertThat(second.getValue(CategoryType.EARNINGS), is(eur(-20)));
        assertThat(second.getValue(CategoryType.TAXES), is(eur(-5)));
        assertThat(second.getValue(CategoryType.FINAL_VALUE), is(eur(1060)));
    }

    @Test
    public void testReversalTakesBackFees()
    {
        // turns the dividend and its reversal into gross 105 and fees 5
        account.getTransactions().stream().filter(t -> t.getAmount() == Values.Amount.factorize(75))
                        .forEach(t -> t.addUnit(new Unit(Unit.Type.FEE, eur(5))));

        var snapshot = snapshot(START, END);

        assertThat(snapshot.getValue(CategoryType.EARNINGS), is(eur(80)));
        assertThat(snapshot.getValue(CategoryType.TAXES), is(eur(20)));
        assertThat(snapshot.getValue(CategoryType.FEES), is(eur(0)));
        assertThat(snapshot.getFees().size(), is(2));
        assertThat(snapshot.getCategoryByType(CategoryType.FEES).getPositions().isEmpty(), is(true));
    }

    @Test
    public void testClientIndex()
    {
        account.getTransactions().stream().filter(t -> t.getAmount() == Values.Amount.factorize(75))
                        .forEach(t -> t.addUnit(new Unit(Unit.Type.FEE, eur(5))));

        var warnings = new ArrayList<Exception>();
        var index = PerformanceIndex.forClient(client, new TestCurrencyConverter(), Interval.of(START, END), warnings);
        assertThat(warnings.isEmpty(), is(true));

        int dividendDay = Dates.daysBetween(START, LocalDate.parse("2025-06-01"));
        int reversalDay = Dates.daysBetween(START, LocalDate.parse("2025-09-01"));

        // net values: 75 and -75 + 60
        assertThat(index.getDividends()[dividendDay], is(Values.Amount.factorize(75)));
        assertThat(index.getDividends()[reversalDay], is(Values.Amount.factorize(-15)));
        assertThat(index.getTaxes()[dividendDay], is(Values.Amount.factorize(25)));
        assertThat(index.getTaxes()[reversalDay], is(Values.Amount.factorize(-5)));
        assertThat(index.getFees()[dividendDay], is(Values.Amount.factorize(5)));
        assertThat(index.getFees()[reversalDay], is(Values.Amount.factorize(-5)));
        assertThat(Arrays.stream(index.getDividends()).sum(), is(Values.Amount.factorize(60)));

        assertThat(index.getAccumulatedPercentage()[reversalDay - 1], closeTo(0.075, 0.000001));
        assertThat(index.getFinalAccumulatedPercentage(), closeTo(0.06, 0.000001));
    }

    @Test
    public void testEarningsByAccount()
    {
        var items = new GroupEarningsByAccount(snapshot(START, END)).getItems();

        assertThat(items.size(), is(1));
        assertThat(items.get(0).getDividends(), is(eur(80)));
        assertThat(items.get(0).getSum(), is(eur(80)));
        assertThat(items.get(0).getTaxes(), is(eur(20)));
        assertThat(items.get(0).getFees(), is(eur(0)));
    }

    @Test
    public void testCurrencyGainsWithReversalInForeignCurrency()
    {
        client = new Client();
        security = new SecurityBuilder(CurrencyUnit.USD).addTo(client);
        new AccountBuilder(CurrencyUnit.USD) //
                        .deposit_("2014-12-31", Values.Amount.factorize(1000)) //
                        .dividend("2015-01-05", Values.Amount.factorize(750), Values.Amount.factorize(250), security) //
                        .dividend_reversal("2015-01-12") //
                        .addTo(client);

        var snapshot = snapshot(LocalDate.parse("2014-12-31"), LocalDate.parse("2015-01-16"));

        // initial value plus all changes must add up to the final value
        var sum = snapshot.getValue(CategoryType.INITIAL_VALUE) //
                        .add(snapshot.getValue(CategoryType.EARNINGS)) //
                        .subtract(snapshot.getValue(CategoryType.TAXES)) //
                        .add(snapshot.getValue(CategoryType.CURRENCY_GAINS));
        var difference = sum.subtract(snapshot.getValue(CategoryType.FINAL_VALUE)).getAmount();

        // each converted amount is rounded to cents
        assertThat((double) difference, closeTo(0, 2));
    }
}
