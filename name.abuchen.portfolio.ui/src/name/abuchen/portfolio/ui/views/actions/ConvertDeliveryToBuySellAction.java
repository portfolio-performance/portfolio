package name.abuchen.portfolio.ui.views.actions;

import java.text.MessageFormat;
import java.util.Arrays;
import java.util.Collection;

import org.eclipse.jface.action.Action;

import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.PortfolioTransaction.Type;
import name.abuchen.portfolio.model.TransactionPair;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.ui.Messages;

public class ConvertDeliveryToBuySellAction extends Action
{
    private final Client client;
    private final Collection<TransactionPair<PortfolioTransaction>> transactionList;

    public ConvertDeliveryToBuySellAction(Client client, TransactionPair<PortfolioTransaction> transaction)
    {
        this(client, Arrays.asList(transaction));
    }

    public ConvertDeliveryToBuySellAction(Client client,
                    Collection<TransactionPair<PortfolioTransaction>> transactionList)
    {
        this.client = client;
        this.transactionList = transactionList;

        boolean allInbound = true;
        boolean allOutbound = true;

        for (TransactionPair<PortfolioTransaction> tx : transactionList)
        {
            Type type = tx.getTransaction().getType();
            if (type != PortfolioTransaction.Type.DELIVERY_INBOUND
                            && type != PortfolioTransaction.Type.DELIVERY_OUTBOUND)
                throw new IllegalArgumentException("unsupported transaction type " + type + " for transaction " + tx); //$NON-NLS-1$ //$NON-NLS-2$

            allInbound &= type == PortfolioTransaction.Type.DELIVERY_INBOUND;
            allOutbound &= type == PortfolioTransaction.Type.DELIVERY_OUTBOUND;
        }

        if (allInbound)
            setText(Messages.MenuConvertToBuy);
        else if (allOutbound)
            setText(Messages.MenuConvertToSell);
        else
            setText(Messages.MenuConvertToBuySell);
    }

    /**
     * Throws an exception if a delivery with the given type and amount cannot
     * be converted.
     */
    public static void check(Portfolio portfolio, Type type, Money amount)
    {
        if (!amount.isPositive())
            throw new IllegalArgumentException(type == PortfolioTransaction.Type.DELIVERY_OUTBOUND && amount.isZero()
                            ? Messages.MsgHintUseOutboundDeliveryForZeroTotal
                            : MessageFormat.format(Messages.MsgDialogInputRequired, Messages.ColumnTotal));

        // check if the transaction currency fits to the reference account
        var account = portfolio.getReferenceAccount();
        if (!amount.getCurrencyCode().equals(account.getCurrencyCode()))
            throw new IllegalArgumentException(MessageFormat.format(Messages.MsgErrorConvertToBuySellCurrencyMismatch,
                            amount.getCurrencyCode(), account.getCurrencyCode(), account.getName()));
    }

    @Override
    public void run()
    {
        // check first in order to convert either all or no transactions
        for (TransactionPair<PortfolioTransaction> transaction : transactionList)
        {
            var tx = transaction.getTransaction();
            check((Portfolio) transaction.getOwner(), tx.getType(), tx.getMonetaryAmount());
        }

        for (TransactionPair<PortfolioTransaction> transaction : transactionList)
        {
            Portfolio portfolio = (Portfolio) transaction.getOwner();
            Account account = portfolio.getReferenceAccount();
            PortfolioTransaction deliveryTransaction = transaction.getTransaction();

            // delete existing transaction
            transaction.getOwner().deleteTransaction(deliveryTransaction, client);

            // create new buy / sell
            BuySellEntry entry = new BuySellEntry(portfolio, account);

            entry.setType(deliveryTransaction.getType() == PortfolioTransaction.Type.DELIVERY_INBOUND
                            ? PortfolioTransaction.Type.BUY
                            : PortfolioTransaction.Type.SELL);

            entry.setDate(deliveryTransaction.getDateTime());
            entry.setMonetaryAmount(deliveryTransaction.getMonetaryAmount());
            entry.setSecurity(deliveryTransaction.getSecurity());
            entry.setNote(deliveryTransaction.getNote());
            entry.setShares(deliveryTransaction.getShares());
            entry.setSource(deliveryTransaction.getSource());

            deliveryTransaction.getUnits().forEach(entry.getPortfolioTransaction()::addUnit);

            entry.insert();
        }

        client.markDirty();
    }
}
