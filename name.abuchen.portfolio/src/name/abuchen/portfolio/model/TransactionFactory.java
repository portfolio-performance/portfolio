package name.abuchen.portfolio.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Creates new transactions with a caller-provided identity. Only the primary
 * leg is named, the counter transaction always gets its own generated UUID.
 */
public final class TransactionFactory
{
    private TransactionFactory()
    {
    }

    public static AccountTransaction cash(UUID uuid)
    {
        var transaction = new AccountTransaction(uuid.toString());
        transaction.setUpdatedAt(Instant.now());
        return transaction;
    }

    public static PortfolioTransaction delivery(UUID uuid)
    {
        var transaction = new PortfolioTransaction(uuid.toString());
        transaction.setUpdatedAt(Instant.now());
        return transaction;
    }

    public static BuySellEntry buySell(UUID uuid, Portfolio portfolio, Account account)
    {
        return new BuySellEntry(portfolio, delivery(uuid), account, new AccountTransaction());
    }

    public static AccountTransferEntry transfer(UUID uuid, Account from, Account to)
    {
        return new AccountTransferEntry(from, cash(uuid), to, new AccountTransaction());
    }

    public static PortfolioTransferEntry transfer(UUID uuid, Portfolio from, Portfolio to)
    {
        return new PortfolioTransferEntry(from, delivery(uuid), to, new PortfolioTransaction());
    }
}
