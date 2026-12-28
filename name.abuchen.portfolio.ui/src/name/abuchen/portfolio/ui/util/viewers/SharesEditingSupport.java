package name.abuchen.portfolio.ui.util.viewers;

import java.text.MessageFormat;

import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.ui.Messages;

/**
 * Edits the number of shares of a transaction. Only dividends can be recorded
 * without shares.
 */
public class SharesEditingSupport extends ValueEditingSupport
{
    public SharesEditingSupport()
    {
        super(Transaction.class, "shares", Values.Share); //$NON-NLS-1$
    }

    @Override
    protected void validate(Object subject, Number newValue)
    {
        if (subject instanceof PortfolioTransaction && newValue.longValue() == 0)
            throw new IllegalArgumentException(
                            MessageFormat.format(Messages.MsgDialogInputRequired, Messages.ColumnShares));
    }
}
