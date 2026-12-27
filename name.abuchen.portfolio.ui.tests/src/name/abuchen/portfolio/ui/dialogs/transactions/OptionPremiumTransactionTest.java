package name.abuchen.portfolio.ui.dialogs.transactions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction.Type;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Transaction.Unit;
import name.abuchen.portfolio.model.TransactionPair;
import name.abuchen.portfolio.ui.util.viewers.TransactionTypeEditingSupport;
import name.abuchen.portfolio.ui.views.actions.RevertOptionPremiumAction;

public class OptionPremiumTransactionTest
{
    private final Client client = new Client();
    private final Account account = new Account();

    @Test
    public void testCreateAndEditReceivedPremium()
    {
        client.addAccount(account);
        var model = new AccountTransactionModel(client, Type.OPTION_PREMIUM);
        assertFalse(model.supportsSecurity());
        assertFalse(model.supportsShares());
        assertFalse(model.supportsFees());
        assertTrue(model.supportsTaxUnits());

        model.setAccount(account);
        model.setFxGrossAmount(10000);
        model.setTaxes(1000);
        model.setNote("Call 100"); //$NON-NLS-1$
        assertTrue(model.getCalculationStatus().isOK());
        model.applyChanges();

        var tx = account.getTransactions().getFirst();
        assertEquals(Type.OPTION_PREMIUM, tx.getType());
        assertEquals(9000, tx.getAmount());
        assertEquals(1000, tx.getUnitSum(Unit.Type.TAX).getAmount());
        assertNull(tx.getSecurity());
        assertEquals(0, tx.getShares());
        assertFalse(new TransactionTypeEditingSupport(client).canEdit(tx));

        var editor = new AccountTransactionModel(client, tx.getType());
        editor.setSource(account, tx);
        assertEquals("Call 100", editor.getNote()); //$NON-NLS-1$
        assertEquals(10000, editor.getGrossAmount());
        editor.setTotal(9500);
        editor.applyChanges();

        assertEquals(1, account.getTransactions().size());
        assertSame(tx, account.getTransactions().getFirst());
        assertEquals(10500, tx.getGrossValueAmount());
        assertEquals(9500, tx.getAmount());
    }

    @Test
    public void testPaidPremiumAndChangingDirection()
    {
        client.addAccount(account);
        var model = new AccountTransactionModel(client, Type.OPTION_PREMIUM_CHARGE);
        assertFalse(model.supportsSecurity());
        assertFalse(model.supportsShares());
        assertFalse(model.supportsFees());
        assertFalse(model.supportsTaxUnits());

        model.setAccount(account);
        model.setFxGrossAmount(4000);
        model.applyChanges();

        var tx = account.getTransactions().getFirst();
        assertEquals(Type.OPTION_PREMIUM_CHARGE, tx.getType());
        assertEquals(4000, tx.getAmount());
        var pair = new TransactionPair<>(account, tx);
        var editing = new TransactionTypeEditingSupport(client);
        assertTrue(editing.canEdit(pair));
        var action = new RevertOptionPremiumAction(client, pair);
        action.run();
        assertEquals(Type.OPTION_PREMIUM, tx.getType());
        assertTrue(editing.canEdit(tx));
        action.run();
        assertEquals(Type.OPTION_PREMIUM_CHARGE, tx.getType());
        assertEquals(4000, tx.getAmount());
    }
}
