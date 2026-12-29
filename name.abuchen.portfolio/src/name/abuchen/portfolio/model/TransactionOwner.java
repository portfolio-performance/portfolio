package name.abuchen.portfolio.model;

import java.util.List;

/**
 * A transaction owner has transactions.
 * 
 * @see Account
 * @see Portfolio
 */
public interface TransactionOwner<T extends Transaction>
{
    String getUUID();

    List<T> getTransactions();

    /**
     * Adds a new transaction to the transaction owner ({@link Portfolio} or
     * {@link Account}).
     * 
     * @param transaction
     */
    void addTransaction(T transaction);

    /**
     * Deletes the transaction from the transaction owner ({@link Portfolio} or
     * {@link Account}). Deleting a transactions also removes a possible cross
     * entry and removing the transaction from an {@link InvestmentPlan}. An
     * exception is the reversal of a dividend: the dividend is kept and valid
     * again.
     */
    default void deleteTransaction(T transaction, Client client)
    {
        if (DividendReversalEntry.isReversal(transaction))
        {
            ((DividendReversalEntry) transaction.getCrossEntry()).unlink();
        }
        else if (transaction.getCrossEntry() != null)
        {
            Transaction other = transaction.getCrossEntry().getCrossTransaction(transaction);
            @SuppressWarnings("unchecked")
            TransactionOwner<Transaction> owner = (TransactionOwner<Transaction>) transaction.getCrossEntry()
                            .getOwner(other);

            owner.shallowDeleteTransaction(other, client);
        }

        shallowDeleteTransaction(transaction, client);
    }

    /**
     * Deletes the transaction from the transaction owner, and only from the
     * transaction owner (hence shallow).
     */
    void shallowDeleteTransaction(T transaction, Client client);
}
