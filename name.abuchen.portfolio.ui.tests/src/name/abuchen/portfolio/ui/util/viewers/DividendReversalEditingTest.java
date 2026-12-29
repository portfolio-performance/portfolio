package name.abuchen.portfolio.ui.util.viewers;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertThrows;

import java.time.LocalDateTime;

import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.model.TransactionPair;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.ui.Messages;

@SuppressWarnings("nls")
public class DividendReversalEditingTest
{
    private Client client;
    private Account account;
    private AccountTransaction dividend;
    private AccountTransaction reversal;

    @Before
    public void setup()
    {
        client = new Client();
        var security = new SecurityBuilder().addTo(client);
        account = new AccountBuilder() //
                        .dividend("2024-06-01T10:30", Values.Amount.factorize(75), security)
                        .dividend_reversal("2024-09-01").addTo(client);
        dividend = account.getTransactions().get(0);
        reversal = account.getTransactions().get(1);
    }

    private TransactionPair<?> pair(AccountTransaction tx)
    {
        return new TransactionPair<>(account, tx);
    }

    @Test
    public void testLockedColumns()
    {
        var exDate = new ExDateEditingSupport();
        assertThat(exDate.canEdit(dividend), is(true));
        assertThat(exDate.canEdit(reversal), is(false));
        assertThat(exDate.canEdit(pair(reversal)), is(false));

        for (var mode : TransactionOwnerListEditingSupport.EditMode.values())
        {
            var owner = new TransactionOwnerListEditingSupport(client, mode);
            assertThat(owner.canEdit(dividend), is(false));
            assertThat(owner.canEdit(pair(reversal)), is(false));
        }

        var type = new TransactionTypeEditingSupport(client);
        assertThat(type.canEdit(dividend), is(false));
        assertThat(type.canEdit(pair(reversal)), is(false));
    }

    @Test
    public void testDateOfReversal() throws Exception
    {
        var support = new DateTimeEditingSupport(Transaction.class, "dateTime");
        support.addListener((element, newValue, oldValue) -> reversal.getCrossEntry()
                        .updateFrom(((TransactionPair<?>) element).getTransaction()));

        support.setValue(pair(reversal), "2024-10-01");
        assertThat(reversal.getDateTime(), is(LocalDateTime.parse("2024-10-01T10:30")));
        assertThat(dividend.getDateTime(), is(LocalDateTime.parse("2024-06-01T10:30")));

        var e = assertThrows(IllegalArgumentException.class, () -> support.setValue(pair(reversal), "2024-05-31"));
        assertThat(e.getMessage(), is(Messages.MsgDateReversalIsBeforeTheDate));
        assertThat(reversal.getDateTime(), is(LocalDateTime.parse("2024-10-01T10:30")));

        assertThrows(IllegalArgumentException.class, () -> support.setValue(pair(dividend), "2024-10-02"));
        support.setValue(pair(dividend), "2024-10-01");
        assertThat(dividend.getDateTime(), is(LocalDateTime.parse("2024-10-01T00:00")));
        assertThat(reversal.getDateTime(), is(LocalDateTime.parse("2024-10-01T00:00")));
    }
}
