package name.abuchen.portfolio.ui.views.actions;

import org.eclipse.jface.action.Action;

import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.AccountTransaction.Type;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.TransactionPair;

public class RevertOptionPremiumAction extends Action
{
    private final Client client;
    private final AccountTransaction transaction;

    public RevertOptionPremiumAction(Client client, TransactionPair<AccountTransaction> pair)
    {
        this.client = client;
        this.transaction = pair.getTransaction();
    }

    public static boolean canRevert(AccountTransaction transaction)
    {
        // A paid premium cannot carry the tax units of a received premium.
        return transaction.getType().isOptionPremium() && transaction.getUnits().findAny().isEmpty();
    }

    @Override
    public void run()
    {
        if (!canRevert(transaction))
            throw new IllegalArgumentException();

        transaction.setType(transaction.getType().isCredit() ? Type.OPTION_PREMIUM_CHARGE : Type.OPTION_PREMIUM);
        client.markDirty();
    }
}
