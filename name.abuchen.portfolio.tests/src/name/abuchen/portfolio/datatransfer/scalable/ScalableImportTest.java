package name.abuchen.portfolio.datatransfer.scalable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import name.abuchen.portfolio.datatransfer.ImportAction.Status.Code;
import name.abuchen.portfolio.datatransfer.actions.CheckCurrenciesAction;
import name.abuchen.portfolio.datatransfer.actions.CheckValidTypesAction;
import name.abuchen.portfolio.datatransfer.scalable.ScalableData.Movement;
import name.abuchen.portfolio.datatransfer.scalable.ScalableData.Report;
import name.abuchen.portfolio.datatransfer.scalable.ScalableImport.Row;
import name.abuchen.portfolio.datatransfer.scalable.ScalableImport.Status;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.AccountTransaction.Type;
import name.abuchen.portfolio.model.AccountTransferEntry;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ClientFactory;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.SaveFlag;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Transaction.Unit;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class ScalableImportTest
{
    private static final String ISIN = "DE0007164600";
    private static final LocalDate DATE = LocalDate.of(2024, 6, 3);

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final Client client = new Client();
    private final Portfolio portfolio = new Portfolio("Portfolio");
    private final Account cash = new Account("Cash");
    private final Security security = new Security("Security", "EUR");

    @Before
    public void setup()
    {
        cash.setCurrencyCode("EUR");
        client.addAccount(cash);
        portfolio.setReferenceAccount(cash);
        client.addPortfolio(portfolio);
        security.setIsin(ISIN);
        client.addSecurity(security);
    }

    private static BigDecimal number(String value)
    {
        return value == null ? null : new BigDecimal(value);
    }

    private static Movement move(String id, String type, String amount, String isin, String quantity, String gross,
                    String fees, String taxes)
    {
        return new Movement(id, DATE, type, "EUR", number(amount), isin, number(quantity), number(gross), number(fees),
                        number(taxes), "SETTLED", false);
    }

    private static Movement buy()
    {
        return move("trade", "BUY", "-11.50", ISIN, "0.12345678", "10.00", "1.25", "0.25");
    }

    private static Movement fee()
    {
        return move("cash", "FEE", "-4.50", null, null, null, null, null);
    }

    private static Report report(Movement... entries)
    {
        return new Report("example", DATE, BigDecimal.TEN, Map.of(), List.of(entries), false);
    }

    private List<Row> preview(Report report)
    {
        return ScalableImport.preview(client, portfolio, report);
    }

    private Status status(Movement entry)
    {
        return preview(report(entry)).getFirst().status();
    }

    @Test
    public void previewIsReadOnlyAndApplyCreatesLinkedEntries()
    {
        var dividend = move("payout", "DISTRIBUTION", "6.56", ISIN, null, "7.00", null, "0.44");
        var interest = move("yield", "INTEREST", "2.00", null, null, "2.50", null, "0.50");
        var expense = move("charge", "INTEREST", "-1.00", null, null, "1.00", null, null);
        var sell = move("sale", "SELL", "34.00", ISIN, "0.1", "36.00", "1.00", "1.00");
        var input = report(buy(), dividend, fee(), interest, expense, sell);
        var rows = preview(input);
        assertTrue(rows.stream().allMatch(row -> row.status() == Status.READY));
        assertTrue(client.getAllTransactions().isEmpty());
        ScalableImport.apply(client, portfolio, input, rows);
        assertEquals(6, client.getAllTransactions().size());
        assertEquals(2, portfolio.getTransactions().size());
        assertEquals(List.of(Type.BUY, Type.DIVIDENDS, Type.FEES, Type.INTEREST, Type.INTEREST_CHARGE, Type.SELL),
                        cash.getTransactions().stream().map(AccountTransaction::getType).toList());
        var purchase = portfolio.getTransactions().getFirst();
        assertSame(purchase, ((BuySellEntry) cash.getTransactions().getFirst().getCrossEntry()).getPortfolioTransaction());
        assertEquals(12_345_678L, purchase.getShares());
        assertEquals(10_00L, purchase.getGrossValueAmount());
        assertEquals(1_25L, purchase.getUnitSum(Unit.Type.FEE).getAmount());
        assertEquals(25L, purchase.getUnitSum(Unit.Type.TAX).getAmount());
        assertEquals(36_00L, portfolio.getTransactions().getLast().getGrossValueAmount());
        assertFalse(purchase.getSource().contains("trade"));
        assertFalse(purchase.getSource().contains("example"));
        assertEquals(7_00L, cash.getTransactions().get(1).getGrossValueAmount());
        assertEquals(2_50L, cash.getTransactions().get(3).getGrossValueAmount());
        assertEquals(25_56L, cash.getCurrentAmount(DATE.plusDays(1).atStartOfDay()));
        for (var tx : cash.getTransactions())
        {
            if (tx.getCrossEntry() instanceof BuySellEntry trade)
            {
                assertEquals(Code.OK, new CheckCurrenciesAction().process(trade, cash, portfolio).getCode());
                assertEquals(Code.OK, new CheckValidTypesAction().process(trade, cash, portfolio).getCode());
            }
            else
            {
                assertEquals(Code.OK, new CheckCurrenciesAction().process(tx, cash).getCode());
                assertEquals(Code.OK, new CheckValidTypesAction().process(tx, cash).getCode());
            }
        }
        assertTrue(preview(input).stream().allMatch(row -> row.status() == Status.DUPLICATE));
        assertThrows(IllegalArgumentException.class, () -> ScalableImport.apply(client, portfolio, input, rows));
    }

    private void fill(long shares, long amount)
    {
        var entry = new BuySellEntry(portfolio, cash);
        entry.setDate(DATE.atTime(12, 30));
        entry.setType(PortfolioTransaction.Type.SELL);
        entry.setCurrencyCode("EUR");
        entry.setSecurity(security);
        entry.setShares(shares * Values.Share.factor());
        entry.setAmount(amount);
        entry.insert();
    }

    @Test
    public void recognizesAggregatedFillsEvenWithoutFeeDetails()
    {
        var sale = move("sell", "SELL", "123.45", ISIN, "10.0", null, null, null);
        assertEquals(Status.INCOMPLETE, status(sale));
        fill(4, 51_00);
        assertEquals(Status.AMBIGUOUS, status(sale));
        fill(6, 72_45);
        assertEquals(Status.DUPLICATE, status(sale));
        assertEquals(Status.AMBIGUOUS, status(move("sale", "SELL", "123.45", ISIN, "11", null, null, null)));
        assertEquals(Status.AMBIGUOUS, status(move("sale", "SELL", "123.47", ISIN, "10", null, null, null)));
    }

    @Test
    public void partialImportOfTwoIdenticalPurchasesResumesByBrokerId()
    {
        var next = move("second", "BUY", "-11.50", ISIN, "0.12345678", "10.00", "1.25", "0.25");
        var input = report(buy(), next);
        var original = preview(input);
        ScalableImport.apply(client, portfolio, input, List.of(original.getFirst()));
        var remaining = preview(input);
        assertEquals(Status.DUPLICATE, remaining.getFirst().status());
        assertEquals(Status.READY, remaining.getLast().status());
        assertThrows(IllegalArgumentException.class, () -> ScalableImport.apply(client, portfolio, input, original));
        ScalableImport.apply(client, portfolio, input, List.of(remaining.getLast()));
        assertEquals(2, portfolio.getTransactions().size());
        assertTrue(preview(input).stream().allMatch(row -> row.status() == Status.DUPLICATE));
    }

    @Test
    public void editedSameDayEntryCannotBeConfusedWithSecondPurchase()
    {
        var next = move("second", "BUY", "-11.50", ISIN, "0.12345678", "10.00", "1.25", "0.25");
        var input = report(buy(), next);
        ScalableImport.apply(client, portfolio, input, List.of(preview(input).getFirst()));
        var trade = (BuySellEntry) cash.getTransactions().getFirst().getCrossEntry();
        trade.setAmount(23_00);
        trade.setShares(24_691_356L);
        assertTrue(preview(input).stream().allMatch(row -> row.status() == Status.AMBIGUOUS));
    }

    @Test
    public void anotherBookingDoesNotHideAnIndividualMatchOnNearbyDate()
    {
        cash.addTransaction(new AccountTransaction(DATE.minusDays(2).atStartOfDay(), "EUR", 450, null, Type.FEES));
        cash.addTransaction(new AccountTransaction(DATE.minusDays(2).atStartOfDay(), "EUR", 120, null, Type.FEES));
        assertEquals(Status.AMBIGUOUS, status(fee()));
    }

    @Test
    public void preventsStaleTargetsAndPartialBatches()
    {
        var input = report(fee(), buy());
        var rows = preview(input);
        assertThrows(IllegalArgumentException.class,
                        () -> ScalableImport.apply(client, portfolio, input, List.of(rows.getFirst(), rows.getFirst())));
        assertTrue(client.getAllTransactions().isEmpty());
        var other = new Account("Other");
        other.setCurrencyCode("EUR");
        client.addAccount(other);
        portfolio.setReferenceAccount(other);
        assertThrows(IllegalArgumentException.class, () -> ScalableImport.apply(client, portfolio, input, rows));
        assertTrue(client.getAllTransactions().isEmpty());
        portfolio.setReferenceAccount(cash);
        security.setCurrencyCode("USD");
        assertThrows(IllegalArgumentException.class, () -> ScalableImport.apply(client, portfolio, input, rows));
        assertTrue(client.getAllTransactions().isEmpty());
        ScalableImport.apply(client, portfolio, input, List.of(rows.getFirst()));
        assertEquals(1, client.getAllTransactions().size());
        assertEquals(Type.FEES, cash.getTransactions().getFirst().getType());
    }

    @Test
    public void rollsBackBothSidesAfterInsertFailure()
    {
        var broken = new Portfolio("Broken")
        {
            @Override
            public void addTransaction(PortfolioTransaction transaction)
            {
                super.addTransaction(transaction);
                throw new IllegalStateException();
            }
        };
        broken.setReferenceAccount(cash);
        client.addPortfolio(broken);
        var input = report(fee(), buy());
        var rows = ScalableImport.preview(client, broken, input);
        assertThrows(IllegalStateException.class, () -> ScalableImport.apply(client, broken, input, rows));
        assertTrue(broken.getTransactions().isEmpty());
        assertTrue(cash.getTransactions().isEmpty());
    }

    @Test
    public void rejectsUnknownOrAmbiguousSecurityAndMissingFx()
    {
        assertEquals(Status.UNKNOWN_SECURITY, status(move("a", "BUY", "-1", null, "1", "1", null, null)));
        assertEquals(Status.UNKNOWN_SECURITY, status(move("a", "DISTRIBUTION", "1", "DE0000000000", null, "1", null, null)));
        security.setCurrencyCode("USD");
        assertEquals(Status.CURRENCY, status(buy()));
        var another = new Security("Second", "EUR");
        another.setIsin(ISIN);
        client.addSecurity(another);
        assertEquals(Status.UNKNOWN_SECURITY, status(buy()));
        cash.setRetired(true);
        assertThrows(IllegalArgumentException.class, () -> status(fee()));
    }

    @Test
    public void rejectsInconsistentCostsSignsRoundingAndDuplicates()
    {
        assertEquals(Status.READY, status(move("a", "BUY", "-3", ISIN, "1", "3", null, null)));
        assertEquals(Status.READY, status(move("a", "SELL", "3", ISIN, "1", "4", null, "1")));
        assertEquals(Status.INCOMPLETE, status(move("a", "BUY", "-3", ISIN, "1", "2", null, null)));
        assertEquals(Status.INCOMPLETE, status(move("a", "BUY", "-3", ISIN, "1", "4", "-1", null)));
        assertEquals(Status.INCOMPLETE, status(move("a", "BUY", "3", ISIN, "1", "3", null, null)));
        assertEquals(Status.INCOMPLETE, status(move("a", "BUY", "-3", ISIN, "0.000000001", "3", null, null)));
        assertEquals(Status.INCOMPLETE, status(move("a", "SELL", "3", ISIN, "0", "3", null, null)));
        assertEquals(Status.INCOMPLETE, status(move("a", "FEE", "-0.001", null, null, null, null, null)));
        assertEquals(Status.INCOMPLETE, status(move("a", "FEE", null, null, null, null, null, null)));
        assertEquals(Status.INCOMPLETE, status(move("a", "FEE", "-1e19", null, null, null, null, null)));
        assertEquals(Status.INCOMPLETE, status(move("a", "DISTRIBUTION", "3", ISIN, null, null, null, null)));
        assertTrue(preview(report(buy(), buy())).stream().allMatch(row -> row.status() == Status.AMBIGUOUS));
    }

    @Test
    public void cancellationAndPendingNeverCreateCash()
    {
        var pending = new Movement("p", DATE, "FEE", "EUR", number("-1"), null, null, null, null, null, "PENDING", false);
        var cancel = new Movement("c", DATE, "FEE", "EUR", number("1"), null, null, null, null, null, "SETTLED", true);
        assertEquals(Status.CANCELLED, status(cancel));
        assertEquals(Status.PENDING, status(pending));
        assertEquals(Status.AMBIGUOUS, preview(report(fee(), cancel)).getFirst().status());
        assertEquals(Status.UNSUPPORTED, status(move("t", "SWAP_IN", "1", ISIN, "1", null, null, null)));
        var input = report(fee(), pending);
        assertThrows(IllegalArgumentException.class, () -> ScalableImport.apply(client, portfolio, input, preview(input)));
        assertTrue(client.getAllTransactions().isEmpty());
    }

    @Test
    public void noDoubleCountingDepositsAlreadyRepresentedByTransfers()
    {
        var input = move("d", "DEPOSIT", "4.00", null, null, null, null, null);
        assertEquals(Status.UNSUPPORTED, status(input));
        var from = new Account("From");
        from.setCurrencyCode("EUR");
        client.addAccount(from);
        var transfer = new AccountTransferEntry(from, cash);
        transfer.setDate(DATE.atStartOfDay());
        transfer.setCurrencyCode("EUR");
        transfer.setAmount(400L);
        transfer.insert();
        assertEquals(Status.DUPLICATE, status(input));
    }

    @Test
    public void duplicateProtectionSurvivesPersistenceAndPostImportEdits() throws IOException
    {
        var input = report(fee(), buy());
        ScalableImport.apply(client, portfolio, input, preview(input));
        for (var flags : List.of(EnumSet.of(SaveFlag.XML), EnumSet.of(SaveFlag.BINARY, SaveFlag.COMPRESSED)))
        {
            var file = folder.newFile(flags.contains(SaveFlag.XML) ? "import.xml" : "import.portfolio");
            ClientFactory.saveAs(client, file, null, flags);
            var copy = ClientFactory.load(file, null, new NullProgressMonitor());
            var target = copy.getPortfolios().getFirst();
            assertTrue(ScalableImport.preview(copy, target, input).stream().allMatch(r -> r.status() == Status.DUPLICATE));
            var cashEntry = target.getReferenceAccount().getTransactions().stream().filter(t -> t.getType() == Type.FEES)
                            .findFirst().orElseThrow();
            cashEntry.setDateTime(DATE.minusMonths(1).atStartOfDay());
            assertEquals(Status.AMBIGUOUS, ScalableImport.preview(copy, target, input).getFirst().status());
        }
    }

    @Test
    public void uncertainDatesDetailsAndAChangedReportRequireReview()
    {
        cash.addTransaction(new AccountTransaction(DATE.minusDays(2).atStartOfDay(), "EUR", 450, null, Type.FEES));
        assertEquals(Status.AMBIGUOUS, status(fee()));
        assertEquals(Status.INCOMPLETE, status(move("a", "INTEREST", "-2", null, null, null, null, null)));
        assertEquals(Status.INCOMPLETE, status(move("a", "INTEREST", "-2", null, null, "2", null, "1")));
        var original = report(buy());
        var rows = preview(original);
        var replacement = new Report("other", DATE, BigDecimal.TEN, Map.of(), List.of(buy()), false);
        assertThrows(IllegalArgumentException.class, () -> ScalableImport.apply(client, portfolio, replacement, rows));
        assertTrue(portfolio.getTransactions().isEmpty());
        assertEquals(1, cash.getTransactions().size());
    }

    @Test
    public void noSecondTradeAfterDeliveryOrUseOfAnotherCashAccount()
    {
        var other = new Account("Other");
        other.setCurrencyCode("EUR");
        client.addAccount(other);
        var pair = new BuySellEntry(portfolio, other);
        pair.setType(PortfolioTransaction.Type.BUY);
        pair.setSecurity(security);
        pair.setDate(DATE.atStartOfDay());
        pair.setCurrencyCode("EUR");
        pair.setAmount(1150);
        pair.setShares(12_345_678L);
        pair.insert();
        assertEquals(Status.AMBIGUOUS, status(buy()));
        portfolio.deleteTransaction(pair.getPortfolioTransaction(), client);
        var inbound = new PortfolioTransaction();
        inbound.setType(PortfolioTransaction.Type.DELIVERY_INBOUND);
        inbound.setSecurity(security);
        inbound.setDateTime(DATE.atStartOfDay());
        inbound.setCurrencyCode("EUR");
        inbound.setAmount(1150);
        inbound.setShares(12_345_678L);
        portfolio.addTransaction(inbound);
        assertEquals(Status.AMBIGUOUS, status(buy()));
    }
}
