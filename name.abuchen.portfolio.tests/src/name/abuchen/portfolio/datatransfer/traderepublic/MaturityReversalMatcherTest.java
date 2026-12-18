package name.abuchen.portfolio.datatransfer.traderepublic;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import name.abuchen.portfolio.Messages;
import name.abuchen.portfolio.datatransfer.Extractor.BuySellEntryItem;
import name.abuchen.portfolio.datatransfer.Extractor.Item;
import name.abuchen.portfolio.datatransfer.Extractor.TransactionItem;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class MaturityReversalMatcherTest
{
    @Test
    public void pairsReversalWithSaleAndRemovesCancellation()
    {
        var security = newSecurity();
        var sale = saleItem(security, "2024-10-31T15:03:13", Values.Share.factorize(4.94),
                        Values.Amount.factorize(4.94));
        var cancellation = cancellationItem(security, "2025-01-17T17:48:14", Values.Share.factorize(4.94));
        var reversal = reversalItem(security, "2025-01-17T17:48:25", 0, Values.Amount.factorize(4.94));

        var items = new ArrayList<>(List.of(sale, cancellation, reversal));
        MaturityReversalMatcher.reconcile(items);

        assertThat(items.size(), is(0));
    }

    @Test
    public void keepsReversalWhenNoSaleInImport()
    {
        var security = newSecurity();
        var reversal = reversalItem(security, "2025-01-17T17:48:25", 0, Values.Amount.factorize(4.94));

        var items = new ArrayList<>(List.of(reversal));
        MaturityReversalMatcher.reconcile(items);

        assertThat(items.size(), is(1));
        assertThat(items.get(0), is(reversal));
    }

    @Test
    public void keepsItemsWhenSaleBookedAfterReversal()
    {
        var security = newSecurity();
        var sale = saleItem(security, "2025-01-20T09:30:20", Values.Share.factorize(4.94),
                        Values.Amount.factorize(4.94));
        var reversal = reversalItem(security, "2025-01-17T17:48:25", 0, Values.Amount.factorize(4.94));

        var items = new ArrayList<>(List.of(sale, reversal));
        MaturityReversalMatcher.reconcile(items);

        assertThat(items.size(), is(2));
    }

    @Test
    public void pairsWithEarliestPriorSale()
    {
        var security = newSecurity();
        var earlySale = saleItem(security, "2024-10-31T15:03:13", Values.Share.factorize(4.94),
                        Values.Amount.factorize(4.94));
        var laterSale = saleItem(security, "2025-01-20T09:30:20", Values.Share.factorize(4.94),
                        Values.Amount.factorize(4.94));
        var reversal = reversalItem(security, "2025-01-17T17:48:25", 0, Values.Amount.factorize(4.94));

        var items = new ArrayList<>(List.of(earlySale, laterSale, reversal));
        MaturityReversalMatcher.reconcile(items);

        // the reversal of the maturity booked 2024-10-31 pairs with it; the
        // maturity booked again stays
        assertThat(items.size(), is(1));
        assertThat(items.get(0), is(laterSale));
    }

    @Test
    public void differentSecurityDoesNotPair()
    {
        var sale = saleItem(newSecurity(), "2024-10-31T15:03:13", Values.Share.factorize(4.94),
                        Values.Amount.factorize(4.94));
        var reversal = reversalItem(newSecurity(), "2025-01-17T17:48:25", 0, Values.Amount.factorize(4.94));

        var items = new ArrayList<>(List.of(sale, reversal));
        MaturityReversalMatcher.reconcile(items);

        assertThat(items.size(), is(2));
    }

    @Test
    public void differentAmountDoesNotPair()
    {
        var security = newSecurity();
        var sale = saleItem(security, "2024-10-31T15:03:13", Values.Share.factorize(4.94),
                        Values.Amount.factorize(4.94));
        var reversal = reversalItem(security, "2025-01-17T17:48:25", 0, Values.Amount.factorize(4.95));

        var items = new ArrayList<>(List.of(sale, reversal));
        MaturityReversalMatcher.reconcile(items);

        assertThat(items.size(), is(2));
    }

    @Test
    public void sharesMustMatchWhenReversalCarriesThem()
    {
        var security = newSecurity();
        var sale = saleItem(security, "2024-10-31T15:03:13", Values.Share.factorize(4.94),
                        Values.Amount.factorize(4.94));
        var reversal = reversalItem(security, "2025-01-17T17:48:25", Values.Share.factorize(3.00),
                        Values.Amount.factorize(4.94));

        var items = new ArrayList<>(List.of(sale, reversal));
        MaturityReversalMatcher.reconcile(items);

        assertThat(items.size(), is(2));
    }

    @Test
    public void keepsCancellationWhenSharesDiffer()
    {
        var security = newSecurity();
        var sale = saleItem(security, "2024-10-31T15:03:13", Values.Share.factorize(4.94),
                        Values.Amount.factorize(4.94));
        var cancellation = cancellationItem(security, "2025-01-17T17:48:14", Values.Share.factorize(3.00));
        var reversal = reversalItem(security, "2025-01-17T17:48:25", 0, Values.Amount.factorize(4.94));

        var items = new ArrayList<>(List.of(sale, cancellation, reversal));
        MaturityReversalMatcher.reconcile(items);

        assertThat(items.size(), is(1));
        assertThat(items.get(0), is(cancellation));
    }

    @Test
    public void ignoresFailuresWithAnotherMessage()
    {
        var security = newSecurity();
        var sale = saleItem(security, "2024-10-31T15:03:13", Values.Share.factorize(4.94),
                        Values.Amount.factorize(4.94));

        var tx = new AccountTransaction();
        tx.setType(AccountTransaction.Type.REMOVAL);
        tx.setSecurity(security);
        tx.setDateTime(LocalDateTime.parse("2025-01-17T17:48:25"));
        tx.setCurrencyCode("EUR");
        tx.setAmount(Values.Amount.factorize(4.94));
        var item = new TransactionItem(tx);
        item.setFailureMessage("some other failure");

        var items = new ArrayList<>(List.of(sale, item));
        MaturityReversalMatcher.reconcile(items);

        assertThat(items.size(), is(2));
    }

    // -------- helpers --------

    private static Security newSecurity()
    {
        return new Security("Test Security", "EUR");
    }

    private static Item saleItem(Security security, String dateTime, long shares, long amount)
    {
        var entry = new BuySellEntry();
        entry.setType(PortfolioTransaction.Type.SELL);
        entry.setSecurity(security);
        entry.setDate(LocalDateTime.parse(dateTime));
        entry.setCurrencyCode("EUR");
        entry.setShares(shares);
        entry.setAmount(amount);
        return new BuySellEntryItem(entry);
    }

    private static Item cancellationItem(Security security, String dateTime, long shares)
    {
        var tx = new AccountTransaction();
        tx.setType(AccountTransaction.Type.DEPOSIT);
        tx.setSecurity(security);
        tx.setDateTime(LocalDateTime.parse(dateTime));
        tx.setCurrencyCode("EUR");
        tx.setShares(shares);
        tx.setAmount(0);
        var item = new TransactionItem(tx);
        item.setFailureMessage(Messages.MsgErrorTransactionOrderCancellationUnsupported);
        return item;
    }

    private static Item reversalItem(Security security, String dateTime, long shares, long amount)
    {
        var tx = new AccountTransaction();
        tx.setType(AccountTransaction.Type.REMOVAL);
        tx.setSecurity(security);
        tx.setDateTime(LocalDateTime.parse(dateTime));
        tx.setCurrencyCode("EUR");
        tx.setShares(shares);
        tx.setAmount(amount);
        var item = new TransactionItem(tx);
        item.setFailureMessage(Messages.MsgErrorTransactionOrderCancellationUnsupported);
        return item;
    }
}