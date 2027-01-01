package name.abuchen.portfolio.ui.dialogs.transactions;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.time.LocalDateTime;

import org.eclipse.core.databinding.validation.ValidationStatus;
import org.junit.Test;

import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class AccountTransactionModelTest
{
    @Test
    public void testStatusAfterLoadingDividendTransaction()
    {
        var client = new Client();
        var account = new Account("Account");
        client.addAccount(account);
        var security = new Security("Acme Corporation", CurrencyUnit.EUR);
        client.addSecurity(security);

        var transaction = new AccountTransaction(LocalDateTime.of(2026, 1, 2, 0, 0), CurrencyUnit.EUR,
                        50 * Values.Amount.factor(), security, AccountTransaction.Type.DIVIDENDS);
        transaction.setShares(10 * Values.Share.factor());
        account.addTransaction(transaction);

        var model = new AccountTransactionModel(client, AccountTransaction.Type.DIVIDENDS);

        // the dialog preselects the only account before it loads the transaction
        model.setAccount(account);
        assertThat(model.getCalculationStatus().isOK(), is(false));

        model.setSource(account, transaction);
        assertThat(model.getCalculationStatus(), is(ValidationStatus.ok()));
    }

    @Test
    public void testStatusAfterLoadingDepositTransaction()
    {
        var client = new Client();
        var account = new Account("Account");
        client.addAccount(account);

        var transaction = new AccountTransaction(LocalDateTime.of(2026, 1, 2, 0, 0), CurrencyUnit.EUR,
                        100 * Values.Amount.factor(), null, AccountTransaction.Type.DEPOSIT);
        account.addTransaction(transaction);

        var model = new AccountTransactionModel(client, AccountTransaction.Type.DEPOSIT);

        model.setAccount(account);
        assertThat(model.getCalculationStatus().isOK(), is(false));

        model.setSource(account, transaction);
        assertThat(model.getCalculationStatus(), is(ValidationStatus.ok()));
    }
}
