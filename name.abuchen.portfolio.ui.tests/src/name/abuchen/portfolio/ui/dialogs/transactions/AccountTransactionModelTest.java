package name.abuchen.portfolio.ui.dialogs.transactions;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.Assert.assertThrows;

import java.time.LocalDate;
import java.util.List;

import org.eclipse.core.databinding.validation.ValidationStatus;
import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.DividendReversalEntry;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Transaction.Unit;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.ExchangeRateProviderFactory;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.ui.Messages;

@SuppressWarnings("nls")
public class AccountTransactionModelTest
{
    private Client client;
    private Security security;
    private Account account;

    @Before
    public void setup()
    {
        client = new Client();
        security = new SecurityBuilder().addTo(client);
        account = new AccountBuilder() //
                        .dividend("2024-06-01", Values.Amount.factorize(75), Values.Amount.factorize(25), security) //
                        .addTo(client);
        account.getTransactions().get(0).setShares(Values.Share.factorize(10));
    }

    private AccountTransactionModel edit(AccountTransaction tx)
    {
        var model = new AccountTransactionModel(client, AccountTransaction.Type.DIVIDENDS);
        model.setSource(account, tx);
        return model;
    }

    private DividendReversalEntry reverse(AccountTransaction tx, String date)
    {
        var entry = new DividendReversalEntry(account, tx, LocalDate.parse(date));
        entry.insert();
        return entry;
    }

    @Test
    public void testNewDividendWithReversal()
    {
        var model = new AccountTransactionModel(client, AccountTransaction.Type.DIVIDENDS);
        model.setExchangeRateProviderFactory(new ExchangeRateProviderFactory(client));
        model.setAccount(account);
        model.setSecurity(security);
        model.setDate(LocalDate.parse("2024-08-01"));
        model.setShares(Values.Share.factorize(10));
        model.setFxGrossAmount(Values.Amount.factorize(80));
        model.setTaxes(Values.Amount.factorize(20));
        model.setReversalDate(LocalDate.parse("2024-09-01"));
        assertThat(model.getCalculationStatus(), is(ValidationStatus.ok()));

        model.applyChanges();

        assertThat(account.getTransactions().size(), is(3));

        var dividend = account.getTransactions().get(1);
        var reversal = account.getTransactions().get(2);
        var entry = (DividendReversalEntry) dividend.getCrossEntry();

        assertThat(dividend.getType(), is(AccountTransaction.Type.DIVIDENDS));
        assertThat(entry.getReversal(), is(reversal));
        assertThat(entry.getAccount(), is(account));
        assertThat(reversal.getType(), is(AccountTransaction.Type.DIVIDEND_REVERSAL));
        assertThat(reversal.getDateTime().toLocalDate(), is(LocalDate.parse("2024-09-01")));
        assertThat(reversal.getSecurity(), is(security));
        assertThat(reversal.getShares(), is(Values.Share.factorize(10)));
        assertThat(reversal.getMonetaryAmount(), is(Money.of(CurrencyUnit.EUR, Values.Amount.factorize(60))));
        assertThat(reversal.getUnitSum(Unit.Type.TAX), is(Money.of(CurrencyUnit.EUR, Values.Amount.factorize(20))));
    }

    @Test
    public void testExistingDividendIsReversed()
    {
        var dividend = account.getTransactions().get(0);

        var model = edit(dividend);
        assertThat(model.getReversalDate(), is(nullValue()));
        model.setReversalDate(LocalDate.parse("2024-09-01"));
        model.applyChanges();

        assertThat(account.getTransactions().size(), is(2));
        assertThat(((DividendReversalEntry) dividend.getCrossEntry()).getReversalDate(),
                        is(LocalDate.parse("2024-09-01")));
        assertThat(account.getCurrentAmount(LocalDate.parse("2024-12-31").atStartOfDay()), is(0L));
    }

    @Test
    public void testChangedDividendUpdatesReversal()
    {
        var dividend = account.getTransactions().get(0);
        var entry = reverse(dividend, "2024-09-01");
        var reversal = entry.getReversal();

        var model = edit(dividend);
        assertThat(model.getReversalDate(), is(LocalDate.parse("2024-09-01")));
        model.setFxGrossAmount(Values.Amount.factorize(80));
        model.setNote("note");
        model.setReversalDate(LocalDate.parse("2024-10-01"));
        model.applyChanges();

        assertThat(account.getTransactions(), is(List.of(dividend, reversal)));
        assertThat(dividend.getCrossEntry(), is(entry));
        assertThat(reversal.getDateTime().toLocalDate(), is(LocalDate.parse("2024-10-01")));
        assertThat(reversal.getMonetaryAmount(), is(Money.of(CurrencyUnit.EUR, Values.Amount.factorize(55))));
        assertThat(reversal.getNote(), is("note"));
    }

    @Test
    public void testReversalIsRemoved()
    {
        var dividend = account.getTransactions().get(0);
        reverse(dividend, "2024-09-01");

        var model = edit(dividend);
        model.setReversed(false);
        model.applyChanges();

        assertThat(account.getTransactions(), is(List.of(dividend)));
        assertThat(dividend.getCrossEntry(), is(nullValue()));
    }

    @Test
    public void testReversalMovesWithDividendToOtherAccount()
    {
        var other = new AccountBuilder().addTo(client);
        var dividend = account.getTransactions().get(0);
        dividend.setSource("source");
        reverse(dividend, "2024-09-01");

        var model = edit(dividend);
        model.setAccount(other);
        model.applyChanges();

        assertThat(account.getTransactions().size(), is(0));
        assertThat(other.getTransactions().size(), is(2));

        var entry = (DividendReversalEntry) other.getTransactions().get(0).getCrossEntry();
        assertThat(entry.getAccount(), is(other));
        assertThat(entry.getDividend(), is(other.getTransactions().get(0)));
        assertThat(entry.getReversal(), is(other.getTransactions().get(1)));
        assertThat(entry.getReversalDate(), is(LocalDate.parse("2024-09-01")));
        assertThat(entry.getReversal().getSource(), is("source"));
    }

    @Test
    public void testCopiedAndNextDividendAreNotReversed()
    {
        var dividend = account.getTransactions().get(0);
        reverse(dividend, "2024-09-01");

        var copy = new AccountTransactionModel(client, AccountTransaction.Type.DIVIDENDS);
        copy.presetFromSource(account, dividend);
        assertThat(copy.getReversalDate(), is(nullValue()));

        var model = edit(dividend);
        model.resetToNewTransaction();
        assertThat(model.getReversalDate(), is(nullValue()));
    }

    @Test
    public void testReversalMustNotBeBeforeDividend()
    {
        var model = edit(account.getTransactions().get(0));

        model.setReversalDate(LocalDate.parse("2024-05-31"));
        assertThat(model.getCalculationStatus().getMessage(), is(Messages.MsgDateReversalIsBeforeTheDate));

        model.setReversalDate(LocalDate.parse("2024-06-01"));
        assertThat(model.getCalculationStatus(), is(ValidationStatus.ok()));

        model.setDate(LocalDate.parse("2024-06-02"));
        assertThat(model.getCalculationStatus().getMessage(), is(Messages.MsgDateReversalIsBeforeTheDate));

        model.setReversed(false);
        assertThat(model.getCalculationStatus(), is(ValidationStatus.ok()));
    }

    @Test
    public void testSuggestedReversalDate()
    {
        var model = edit(account.getTransactions().get(0));

        model.setReversed(true);
        assertThat(model.getReversalDate(), is(LocalDate.now()));

        var future = LocalDate.now().plusDays(10);
        model.setDate(future);
        model.setReversed(true);
        assertThat(model.getReversalDate(), is(future));
    }

    @Test
    public void testReversalCannotBeCreatedOnItsOwn()
    {
        assertThrows(UnsupportedOperationException.class,
                        () -> new AccountTransactionModel(client, AccountTransaction.Type.DIVIDEND_REVERSAL));
    }
}
