package name.abuchen.portfolio.rest.internal;

import java.math.BigInteger;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import name.abuchen.portfolio.datatransfer.ImportAction;
import name.abuchen.portfolio.datatransfer.actions.CheckCurrenciesAction;
import name.abuchen.portfolio.datatransfer.actions.CheckForexGrossValueAction;
import name.abuchen.portfolio.datatransfer.actions.CheckSecurityRelatedValuesAction;
import name.abuchen.portfolio.datatransfer.actions.CheckTransactionDateAction;
import name.abuchen.portfolio.datatransfer.actions.CheckValidTypesAction;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.AccountTransferEntry;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.PortfolioTransferEntry;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.TransactionPair;

@SuppressWarnings("nls")
final class TransactionChecks
{
    private TransactionChecks()
    {
    }

    static void validate(TransactionPair<?> pair)
    {
        var errors = new ArrayList<ApiException.FieldError>();
        var tx = pair.getTransaction();
        for (ImportAction check : List.<ImportAction>of(new CheckTransactionDateAction(), new CheckValidTypesAction(),
                        new CheckCurrenciesAction(), new CheckSecurityRelatedValuesAction(), new CheckForexGrossValueAction()))
        {
            var status = switch (tx.getCrossEntry())
            {
                case BuySellEntry entry -> check.process(entry, entry.getAccount(), entry.getPortfolio());
                case AccountTransferEntry entry -> check.process(entry, entry.getSourceAccount(), entry.getTargetAccount());
                case PortfolioTransferEntry entry -> check.process(entry, entry.getSourcePortfolio(), entry.getTargetPortfolio());
                case null -> tx instanceof AccountTransaction cash ? check.process(cash, (Account) pair.getOwner())
                                : check.process((PortfolioTransaction) tx, (Portfolio) pair.getOwner());
                default -> throw new IllegalArgumentException();
            };
            if (status.getCode() == ImportAction.Status.Code.ERROR)
                errors.add(new ApiException.FieldError("", "import-check-failed", status.getMessage()));
        }
        if (!errors.isEmpty())
            throw ApiException.validation(errors);
    }

    private record Position(Portfolio portfolio, Security security)
    {}

    private static final class Delta
    {
        BigInteger original = BigInteger.ZERO;
        BigInteger change = BigInteger.ZERO;
    }

    // Only reject a new or increased shortfall. Legacy issues elsewhere in the history are unrelated.
    static void checkHoldings(List<TransactionPair<?>> removed, List<TransactionPair<?>> added)
    {
        var positions = new HashMap<Position, TreeMap<LocalDate, Delta>>();
        removed.forEach(pair -> collect(positions, pair, -1));
        added.forEach(pair -> collect(positions, pair, 1));
        for (var entry : positions.entrySet())
        {
            var position = entry.getKey();
            var history = entry.getValue();
            for (var tx : position.portfolio().getTransactions())
            {
                if (tx.getSecurity() != position.security())
                    continue;
                var day = history.computeIfAbsent(tx.getDateTime().toLocalDate(), key -> new Delta());
                day.original = day.original.add(signedShares(tx));
            }

            var before = BigInteger.ZERO;
            var change = BigInteger.ZERO;
            for (var day : history.entrySet())
            {
                before = before.add(day.getValue().original);
                change = change.add(day.getValue().change);
                var after = before.add(change);
                if (after.compareTo(before.min(BigInteger.ZERO)) < 0 || after.bitLength() > 63)
                    throw ApiException.validation(List.of(new ApiException.FieldError("shares", "invalid-position",
                                    "Invalid end-of-day position on " + day.getKey() + " for "
                                                    + position.security().getUUID() + " in " + position.portfolio().getUUID())));
            }
        }
    }

    private static void collect(Map<Position, TreeMap<LocalDate, Delta>> positions, TransactionPair<?> pair, int direction)
    {
        var tx = pair.getTransaction();
        if (tx instanceof PortfolioTransaction investment)
            add(positions, (Portfolio) pair.getOwner(), investment, direction);
        var cross = tx.getCrossEntry();
        if (cross != null && cross.getCrossTransaction(tx) instanceof PortfolioTransaction other)
            add(positions, (Portfolio) cross.getCrossOwner(tx), other, direction);
    }

    private static void add(Map<Position, TreeMap<LocalDate, Delta>> positions, Portfolio portfolio,
                    PortfolioTransaction tx, int direction)
    {
        var history = positions.computeIfAbsent(new Position(portfolio, tx.getSecurity()), key -> new TreeMap<>());
        var day = history.computeIfAbsent(tx.getDateTime().toLocalDate(), key -> new Delta());
        day.change = day.change.add(signedShares(tx).multiply(BigInteger.valueOf(direction)));
    }

    private static BigInteger signedShares(PortfolioTransaction tx)
    {
        var shares = BigInteger.valueOf(tx.getShares());
        return tx.getType().isPurchase() ? shares : shares.negate();
    }
}
