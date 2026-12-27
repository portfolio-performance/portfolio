package name.abuchen.portfolio.model;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertThrows;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import name.abuchen.portfolio.json.JTransaction;
import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Transaction.Unit;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class DividendReversalTest
{
    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private Client client;
    private Security security;
    private Account account;

    @Before
    public void setup()
    {
        client = new Client();
        security = new SecurityBuilder().addTo(client);
        account = new AccountBuilder().addTo(client);
    }

    private AccountTransaction add(AccountTransaction.Type type, String date, double net, double taxes, double fees)
    {
        var tx = new AccountTransaction(type);
        tx.setDateTime(LocalDateTime.parse(date));
        tx.setCurrencyCode(CurrencyUnit.EUR);
        tx.setAmount(Values.Amount.factorize(net));
        tx.setSecurity(security);
        tx.setShares(Values.Share.factorize(10));
        if (taxes != 0)
            tx.addUnit(new Unit(Unit.Type.TAX, Money.of(CurrencyUnit.EUR, Values.Amount.factorize(taxes))));
        if (fees != 0)
            tx.addUnit(new Unit(Unit.Type.FEE, Money.of(CurrencyUnit.EUR, Values.Amount.factorize(fees))));
        account.addTransaction(tx);
        return tx;
    }

    @Test
    public void testReversalMirrorsDividend()
    {
        var dividend = add(AccountTransaction.Type.DIVIDENDS, "2026-06-01T00:00", 70, 25, 5);
        var reversal = add(AccountTransaction.Type.DIVIDEND_REVERSAL, "2026-09-01T00:00", 70, 25, 5);

        assertThat(reversal.getType().isDebit(), is(true));
        assertThat(reversal.getGrossValue(), is(Money.of(CurrencyUnit.EUR, Values.Amount.factorize(100))));
        assertThat(reversal.getGrossValue(), is(dividend.getGrossValue()));
    }

    @Test
    public void testGrossValueOfOtherDebitsIsUnchanged()
    {
        var tx = add(AccountTransaction.Type.INTEREST_CHARGE, "2026-06-01T00:00", 100, 25, 0);

        assertThat(tx.getGrossValue(), is(Money.of(CurrencyUnit.EUR, Values.Amount.factorize(75))));
    }

    @Test
    public void testAccountBalanceWithReversalAndCorrectedDividend()
    {
        add(AccountTransaction.Type.DIVIDENDS, "2026-06-01T00:00", 75, 25, 0);
        add(AccountTransaction.Type.DIVIDEND_REVERSAL, "2026-09-01T00:00", 75, 25, 0);
        add(AccountTransaction.Type.DIVIDENDS, "2026-09-01T00:00", 60, 20, 0);

        assertThat(account.getCurrentAmount(LocalDateTime.parse("2026-08-31T00:00")), is(Values.Amount.factorize(75)));
        assertThat(account.getCurrentAmount(LocalDateTime.parse("2026-09-02T00:00")), is(Values.Amount.factorize(60)));
    }

    @Test
    public void testReversalIsSortedAfterDividendOnSameDay()
    {
        var reversal = add(AccountTransaction.Type.DIVIDEND_REVERSAL, "2026-06-01T00:00", 75, 25, 0);
        var dividend = add(AccountTransaction.Type.DIVIDENDS, "2026-06-01T00:00", 75, 25, 0);

        var sorted = account.getTransactions().stream().sorted(Transaction.BY_DATE).toList();

        assertThat(sorted, is(List.of(dividend, reversal)));
    }

    @Test
    public void testLinkedReversalHasValuesOfDividend()
    {
        var dividend = add(AccountTransaction.Type.DIVIDENDS, "2026-06-01T10:30", 70, 25, 5);
        dividend.setNote("note");
        dividend.setSource("source");
        addForex(dividend);

        var entry = new DividendReversalEntry(account, dividend, LocalDate.parse("2026-09-01"));
        entry.insert();
        var reversal = entry.getReversal();

        assertThat(account.getTransactions(), is(List.of(dividend, reversal)));
        assertThat(dividend.getType(), is(AccountTransaction.Type.DIVIDENDS));
        assertThat(reversal.getType(), is(AccountTransaction.Type.DIVIDEND_REVERSAL));
        assertThat(reversal.getDateTime(), is(LocalDateTime.parse("2026-09-01T10:30")));
        assertSameValues(reversal, dividend);

        assertThat(dividend.getCrossEntry(), is(entry));
        assertThat(reversal.getCrossEntry(), is(entry));
        assertThat(entry.getCrossTransaction(dividend), is(reversal));
        assertThat(entry.getCrossTransaction(reversal), is(dividend));
        assertThat(account.getCurrentAmount(LocalDateTime.parse("2026-12-31T00:00")), is(0L));
    }

    @Test
    public void testDividendCanBeReversedOnlyOnce()
    {
        var dividend = add(AccountTransaction.Type.DIVIDENDS, "2026-06-01T00:00", 75, 25, 0);
        var date = LocalDate.parse("2026-09-01");
        var entry = new DividendReversalEntry(account, dividend, date);

        assertThrows(IllegalArgumentException.class, () -> new DividendReversalEntry(account, dividend, date));
        assertThat(dividend.getCrossEntry(), is(entry));
    }

    @Test
    public void testChangedDividendUpdatesReversal()
    {
        var dividend = add(AccountTransaction.Type.DIVIDENDS, "2026-06-01T00:00", 75, 25, 0);
        var entry = new DividendReversalEntry(account, dividend, LocalDate.parse("2026-09-01"));
        entry.insert();

        dividend.setDateTime(LocalDateTime.parse("2026-06-02T09:15"));
        dividend.setShares(Values.Share.factorize(12));
        dividend.setAmount(Values.Amount.factorize(90));
        dividend.clearUnits();
        dividend.addUnit(new Unit(Unit.Type.TAX, Money.of(CurrencyUnit.EUR, Values.Amount.factorize(30))));
        entry.updateFrom(dividend);

        assertThat(entry.getReversal().getDateTime(), is(LocalDateTime.parse("2026-09-01T09:15")));
        assertSameValues(entry.getReversal(), dividend);
    }

    @Test
    public void testChangedReversalDoesNotUpdateDividend()
    {
        var dividend = add(AccountTransaction.Type.DIVIDENDS, "2026-06-01T10:30", 75, 25, 0);
        dividend.setNote("note");
        var entry = new DividendReversalEntry(account, dividend, LocalDate.parse("2026-09-01"));
        entry.insert();
        var reversal = entry.getReversal();

        reversal.setDateTime(LocalDateTime.parse("2026-10-01T00:00"));
        reversal.setShares(Values.Share.factorize(1));
        reversal.setNote("other");
        entry.updateFrom(reversal);

        assertThat(dividend.getDateTime(), is(LocalDateTime.parse("2026-06-01T10:30")));
        assertThat(dividend.getShares(), is(Values.Share.factorize(10)));
        assertThat(dividend.getNote(), is("note"));
        assertThat(reversal.getDateTime(), is(LocalDateTime.parse("2026-10-01T10:30")));
        assertSameValues(reversal, dividend);
    }

    @Test
    public void testDeletingReversalKeepsDividend()
    {
        var dividend = add(AccountTransaction.Type.DIVIDENDS, "2026-06-01T00:00", 75, 25, 0);
        var entry = new DividendReversalEntry(account, dividend, LocalDate.parse("2026-09-01"));
        entry.insert();

        account.deleteTransaction(entry.getReversal(), client);

        assertThat(account.getTransactions(), is(List.of(dividend)));
        assertThat(dividend.getCrossEntry(), is(nullValue()));

        // can be reversed again
        new DividendReversalEntry(account, dividend, LocalDate.parse("2026-10-01")).insert();
        assertThat(account.getTransactions().size(), is(2));
    }

    @Test
    public void testDeletingDividendDeletesReversal()
    {
        var dividend = add(AccountTransaction.Type.DIVIDENDS, "2026-06-01T00:00", 75, 25, 0);
        var other = add(AccountTransaction.Type.DIVIDENDS, "2026-09-01T00:00", 60, 20, 0);
        new DividendReversalEntry(account, dividend, LocalDate.parse("2026-09-01")).insert();

        account.deleteTransaction(dividend, client);

        assertThat(account.getTransactions(), is(List.of(other)));
    }

    @Test
    public void testDeletingSecurityDeletesBoth()
    {
        var dividend = add(AccountTransaction.Type.DIVIDENDS, "2026-06-01T00:00", 75, 25, 0);
        new DividendReversalEntry(account, dividend, LocalDate.parse("2026-09-01")).insert();

        client.removeSecurity(security);

        assertThat(account.getTransactions(), is(List.of()));
    }

    @Test
    public void testFileFormatsKeepLink() throws IOException
    {
        var dividend = add(AccountTransaction.Type.DIVIDENDS, "2026-06-01T10:30", 70, 25, 5);
        dividend.setExDate(LocalDateTime.parse("2026-05-29T00:00"));
        dividend.setNote("note");
        dividend.setSource("source");
        addForex(dividend);
        var entry = new DividendReversalEntry(account, dividend, LocalDate.parse("2026-09-01"));
        entry.insert();
        var reversal = entry.getReversal();

        // a dividend without reversal must not be linked
        add(AccountTransaction.Type.DIVIDENDS, "2026-09-01T00:00", 60, 20, 0);

        var formats = List.of(EnumSet.of(SaveFlag.XML), EnumSet.of(SaveFlag.XML, SaveFlag.ID_REFERENCES),
                        EnumSet.of(SaveFlag.BINARY, SaveFlag.COMPRESSED));

        for (var flags : formats)
        {
            var file = new File(tempFolder.getRoot(), flags.contains(SaveFlag.XML) ? "client.xml" : "client.portfolio");
            ClientFactory.saveAs(client, file, null, flags);
            var loaded = ClientFactory.load(file, null, new NullProgressMonitor());

            assertThat(loaded.getFileVersionAfterRead(), is(71));

            var loadedAccount = loaded.getAccounts().get(0);
            var transactions = loadedAccount.getTransactions().stream().sorted(Transaction.BY_DATE).toList();
            assertThat(transactions.size(), is(3));

            var loadedDividend = transactions.get(0);
            var loadedReversal = transactions.stream()
                            .filter(t -> t.getType() == AccountTransaction.Type.DIVIDEND_REVERSAL).findFirst()
                            .orElseThrow();
            var other = transactions.stream().filter(t -> t != loadedDividend && t != loadedReversal).findFirst()
                            .orElseThrow();

            assertThat(loadedDividend.getUUID(), is(dividend.getUUID()));
            assertThat(loadedDividend.getDateTime(), is(dividend.getDateTime()));
            assertThat(loadedDividend.getExDate(), is(dividend.getExDate()));
            assertThat(loadedDividend.getUpdatedAt(), is(dividend.getUpdatedAt()));
            assertThat(loadedDividend.getUnits().toList().size(), is(3));

            assertThat(loadedReversal.getUUID(), is(reversal.getUUID()));
            assertThat(loadedReversal.getDateTime(), is(LocalDateTime.parse("2026-09-01T10:30")));
            assertThat(loadedReversal.getUpdatedAt(), is(reversal.getUpdatedAt()));
            assertThat(loadedReversal.getAmount(), is(reversal.getAmount()));
            assertSameValues(loadedReversal, loadedDividend);

            var loadedEntry = (DividendReversalEntry) loadedDividend.getCrossEntry();
            assertThat(loadedReversal.getCrossEntry(), is(loadedEntry));
            assertThat(loadedEntry.getDividend(), is(loadedDividend));
            assertThat(loadedEntry.getReversal(), is(loadedReversal));
            assertThat(loadedEntry.getAccount(), is(loadedAccount));
            assertThat(other.getCrossEntry(), is(nullValue()));
        }
    }

    private void addForex(AccountTransaction tx)
    {
        tx.addUnit(new Unit(Unit.Type.GROSS_VALUE, //
                        Money.of(CurrencyUnit.EUR, Values.Amount.factorize(100)),
                        Money.of(CurrencyUnit.USD, Values.Amount.factorize(125)), BigDecimal.valueOf(0.8)));
    }

    private void assertSameValues(AccountTransaction reversal, AccountTransaction dividend)
    {
        assertThat(reversal.getSecurity(), is(dividend.getSecurity()));
        assertThat(reversal.getShares(), is(dividend.getShares()));
        assertThat(reversal.getMonetaryAmount(), is(dividend.getMonetaryAmount()));
        assertThat(reversal.getGrossValue(), is(dividend.getGrossValue()));
        assertThat(reversal.getUnits().map(Unit::toString).toList(),
                        is(dividend.getUnits().map(Unit::toString).toList()));
        assertThat(reversal.getNote(), is(dividend.getNote()));
        assertThat(reversal.getSource(), is(dividend.getSource()));
    }

    @Test
    public void testJSONType()
    {
        var reversal = add(AccountTransaction.Type.DIVIDEND_REVERSAL, "2026-09-01T00:00", 75, 25, 0);

        var json = JTransaction.from(new TransactionPair<>(account, reversal));

        assertThat(json.getType(), is(JTransaction.Type.DIVIDEND_REVERSAL));
    }
}
