package name.abuchen.portfolio.snapshot;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import name.abuchen.portfolio.Messages;
import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.TestCurrencyConverter;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.AccountTransaction.Type;
import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Transaction.Unit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.snapshot.ClientPerformanceSnapshot.CategoryType;
import name.abuchen.portfolio.snapshot.filter.ClientClassificationFilter;
import name.abuchen.portfolio.snapshot.filter.PortfolioClientFilter;
import name.abuchen.portfolio.snapshot.filter.WithoutTaxesFilter;
import name.abuchen.portfolio.util.Interval;

@SuppressWarnings("nls")
public class OptionPremiumTest
{
    private final LocalDate first = LocalDate.of(2023, 1, 1);
    private final Interval period = Interval.of(first.minusDays(1), first.plusDays(1));
    private final TestCurrencyConverter converter = new TestCurrencyConverter();

    private Client createClient()
    {
        var client = new Client();
        var account = new AccountBuilder().deposit_("2022-12-30", 1000_00).interest("2023-01-01", 8_00)
                        .interest_charge("2023-01-02", 3_00).fees____("2023-01-02", 2_00).addTo(client);
        var premium = new AccountTransaction(first.atStartOfDay(), "EUR", 75_00, null, Type.OPTION_PREMIUM);
        premium.addUnit(new Unit(Unit.Type.TAX, Money.of("EUR", 25_00)));
        account.addTransaction(premium);
        account.addTransaction(new AccountTransaction(first.plusDays(1).atStartOfDay(), "EUR", 35_00, null,
                        Type.OPTION_PREMIUM_CHARGE));
        return client;
    }

    @Test
    public void testGrossPremiumsAreSeparateFromInterestAndFees()
    {
        var client = createClient();
        var snapshot = new ClientPerformanceSnapshot(client, converter, period);
        assertEquals(1043_00, client.getAccounts().getFirst().getCurrentAmount(first.plusDays(2).atStartOfDay()));
        assertEquals(Money.of("EUR", 1043_00), snapshot.getValue(CategoryType.FINAL_VALUE));
        assertEquals(Money.of("EUR", 43_00), snapshot.getAbsoluteDelta());
        assertEquals(Money.of("EUR", 0), snapshot.getValue(CategoryType.TRANSFERS));
        assertEquals(Money.of("EUR", 70_00), snapshot.getValue(CategoryType.EARNINGS));
        assertEquals(Money.of("EUR", 25_00), snapshot.getValue(CategoryType.TAXES));
        assertEquals(Money.of("EUR", 2_00), snapshot.getValue(CategoryType.FEES));
        assertEquals(4, snapshot.getEarnings().size());

        var positions = snapshot.getCategoryByType(CategoryType.EARNINGS).getPositions();
        assertEquals(2, positions.size());
        assertEquals(Messages.LabelInterest, positions.get(0).getLabel());
        assertEquals(Money.of("EUR", 5_00), positions.get(0).getValue());
        assertEquals(Messages.LabelOptionPremiums, positions.get(1).getLabel());
        assertEquals(Money.of("EUR", 65_00), positions.get(1).getValue());

        var item = new GroupEarningsByAccount(snapshot).getItems().getFirst();
        assertEquals(Money.of("EUR", 65_00), item.getOptionPremiums());
        assertEquals(Money.of("EUR", 5_00), item.getInterest());
        assertEquals(Money.of("EUR", 70_00), item.getSum());
        assertEquals(Money.of("EUR", 25_00), item.getTaxes());
        assertEquals(Money.of("EUR", 2_00), item.getFees());
    }

    @Test
    public void testDailyNetEarningsAndPerformance()
    {
        var warnings = new ArrayList<Exception>();
        var index = PerformanceIndex.forClient(createClient(), converter, period, warnings);
        assertTrue(warnings.isEmpty());
        assertArrayEquals(new long[] { 0, 75_00, -35_00 }, index.getOptionPremium());
        assertArrayEquals(new long[] { 0, 0, 35_00 }, index.getOptionPremiumCharge());
        assertArrayEquals(new long[] { 0, 8_00, -3_00 }, index.getInterest());
        assertArrayEquals(new long[] { 0, 83_00, -38_00 }, index.calculateEarnings());
        assertArrayEquals(new long[] { 0, 25_00, 0 }, index.getTaxes());
        assertArrayEquals(new long[] { 0, 0, 2_00 }, index.getFees());
        assertArrayEquals(new long[3], index.getInboundTransferals());
        assertArrayEquals(new long[3], index.getOutboundTransferals());
        assertEquals(0.043, index.getAccumulatedPercentage()[2], 0.000001);
    }

    @Test
    public void testFilteredPremiums()
    {
        var client = createClient();
        var account = client.getAccounts().getFirst();
        var cash = new Classification("cash", "Cash");
        cash.addAssignment(new Classification.Assignment(account));
        var half = new PortfolioClientFilter(List.of(), List.of(account),
                        Map.of(account, Classification.ONE_HUNDRED_PERCENT / 2));
        var partial = new ClientPerformanceSnapshot(half.filter(client), converter, period);
        assertEquals(Money.of("EUR", 32_50), new GroupEarningsByAccount(partial).getItems().getFirst().getOptionPremiums());
        assertEquals(Money.of("EUR", 12_50), partial.getValue(CategoryType.TAXES));

        for (var filtered : List.of(new WithoutTaxesFilter().filter(client), new ClientClassificationFilter(cash).filter(client)))
        {
            var snapshot = new ClientPerformanceSnapshot(filtered, converter, period);
            assertEquals(Money.of("EUR", 65_00), new GroupEarningsByAccount(snapshot).getItems().getFirst().getOptionPremiums());
            assertEquals(Money.of("EUR", 0), snapshot.getValue(CategoryType.TAXES));
            assertEquals(Money.of("EUR", 1043_00), snapshot.getValue(CategoryType.FINAL_VALUE));
        }
    }

    @Test
    public void testForeignCurrencyPremiums()
    {
        var client = new Client();
        var account = new AccountBuilder("USD").deposit_("2014-12-31", 121_41).addTo(client);
        var day = LocalDate.of(2015, 1, 2);
        account.addTransaction(new AccountTransaction(day.atStartOfDay(), "USD", 240_86, null, Type.OPTION_PREMIUM));
        account.addTransaction(new AccountTransaction(day.atTime(12, 0), "USD", 120_43, null, Type.OPTION_PREMIUM_CHARGE));
        var snapshot = new ClientPerformanceSnapshot(client, converter, day.minusDays(1), day);
        assertEquals(Money.of("EUR", 100_00), snapshot.getValue(CategoryType.EARNINGS));
        assertEquals(Money.of("EUR", 81), snapshot.getValue(CategoryType.CURRENCY_GAINS));
        assertEquals(Money.of("EUR", 200_81), snapshot.getValue(CategoryType.FINAL_VALUE));
        assertEquals(Money.of("USD", 120_43), new GroupEarningsByAccount(snapshot).getItems().getFirst().getOptionPremiums());
    }
}
