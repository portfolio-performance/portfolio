package name.abuchen.portfolio.ui.views.actions;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.text.MessageFormat;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.ui.Messages;

@SuppressWarnings("nls")
public class ReversedDividendConfirmationTest
{
    private Client client;
    private Account account;
    private AccountTransaction reversed;
    private AccountTransaction reversal;
    private AccountTransaction otherReversed;
    private AccountTransaction otherReversal;
    private AccountTransaction dividend;

    @Before
    public void setup()
    {
        client = new Client();
        var security = new SecurityBuilder().addTo(client);
        account = new AccountBuilder() //
                        .dividend("2024-06-01", Values.Amount.factorize(75), security).dividend_reversal("2024-09-01")
                        .dividend("2024-07-01", Values.Amount.factorize(75), security).dividend_reversal("2024-10-01")
                        .dividend("2024-08-01", Values.Amount.factorize(75), security) //
                        .addTo(client);

        var transactions = account.getTransactions();
        reversed = transactions.get(0);
        reversal = transactions.get(1);
        otherReversed = transactions.get(2);
        otherReversal = transactions.get(3);
        dividend = transactions.get(4);
    }

    private String messageForReversed()
    {
        return MessageFormat.format(Messages.MsgConfirmDeleteReversedDividend,
                        Values.Date.format(LocalDate.parse("2024-06-01")),
                        Values.Date.format(LocalDate.parse("2024-09-01")));
    }

    @Test
    public void testNoQuestionIfNoFurtherTransactionIsDeleted()
    {
        assertThat(ReversedDividendConfirmation.getMessage(List.of()), is(Optional.empty()));
        assertThat(ReversedDividendConfirmation.getMessage(List.of(dividend)), is(Optional.empty()));
        assertThat(ReversedDividendConfirmation.getMessage(List.of(reversal)), is(Optional.empty()));
        assertThat(ReversedDividendConfirmation.getMessage(List.of(reversed, reversal)), is(Optional.empty()));
        assertThat(ReversedDividendConfirmation.getMessage(List.of(otherReversal, dividend, otherReversed)),
                        is(Optional.empty()));
    }

    @Test
    public void testQuestionWithDateOfReversal()
    {
        assertThat(ReversedDividendConfirmation.getMessage(List.of(reversed)), is(Optional.of(messageForReversed())));
        assertThat(ReversedDividendConfirmation.getMessage(
                        List.of(dividend, otherReversed, otherReversal, reversed)),
                        is(Optional.of(messageForReversed())));
    }

    @Test
    public void testOneQuestionForMultipleReversedDividends()
    {
        assertThat(ReversedDividendConfirmation.getMessage(List.of(reversed, dividend, otherReversed)),
                        is(Optional.of(MessageFormat.format(Messages.MsgConfirmDeleteReversedDividends, 2))));
    }

    @Test
    public void testSelectedDividendAndReversalAreDeletedInAnyOrder()
    {
        for (var tx : List.of(reversed, reversal, otherReversal, otherReversed))
            account.deleteTransaction(tx, client);

        assertThat(account.getTransactions(), is(List.of(dividend)));
    }
}
