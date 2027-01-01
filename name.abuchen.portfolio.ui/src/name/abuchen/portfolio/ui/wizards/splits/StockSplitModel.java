package name.abuchen.portfolio.ui.wizards.splits;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.PortfolioTransferEntry;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityEvent;
import name.abuchen.portfolio.model.SecurityPrice;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.model.TransactionPair;
import name.abuchen.portfolio.ui.util.BindingHelper;

public class StockSplitModel extends BindingHelper.Model
{
    private static class Holding
    {
        private long oldShares;
        private long newShares;

        private void add(long oldDelta, long newDelta)
        {
            oldShares += oldDelta;
            newShares += newDelta;
        }
    }

    // at the same time, purchases first: a position must not look closed
    // because its purchase has not been processed yet
    private static final Comparator<TransactionPair<PortfolioTransaction>> BY_TIME_AND_TYPE = Comparator
                    .comparing((TransactionPair<PortfolioTransaction> p) -> getSortTime(p.getTransaction()))
                    .thenComparing(p -> getSortOrder(p.getTransaction()));

    private Security security;
    private LocalDate exDate = LocalDate.now();
    private BigDecimal newShares = BigDecimal.ONE;
    private BigDecimal oldShares = BigDecimal.ONE;

    private boolean changeTransactions = true;
    private boolean changeHistoricalQuotes = true;

    public StockSplitModel(Client client, Security security)
    {
        super(client);

        this.security = security;
    }

    public Security getSecurity()
    {
        return security;
    }

    public void setSecurity(Security security)
    {
        firePropertyChange("security", this.security, this.security = security); //$NON-NLS-1$
    }

    public LocalDate getExDate()
    {
        return exDate;
    }

    public void setExDate(LocalDate exDate)
    {
        firePropertyChange("exDate", this.exDate, this.exDate = exDate); //$NON-NLS-1$
    }

    public BigDecimal getNewShares()
    {
        return newShares;
    }

    public void setNewShares(BigDecimal newShares)
    {
        firePropertyChange("newShares", this.newShares, this.newShares = newShares); //$NON-NLS-1$
    }

    public BigDecimal getOldShares()
    {
        return oldShares;
    }

    public void setOldShares(BigDecimal oldShares)
    {
        firePropertyChange("oldShares", this.oldShares, this.oldShares = oldShares); //$NON-NLS-1$
    }

    public boolean isChangeTransactions()
    {
        return changeTransactions;
    }

    public void setChangeTransactions(boolean changeTransactions)
    {
        firePropertyChange("changeTransactions", this.changeTransactions, //$NON-NLS-1$
                        this.changeTransactions = changeTransactions);
    }

    public boolean isChangeHistoricalQuotes()
    {
        return changeHistoricalQuotes;
    }

    public void setChangeHistoricalQuotes(boolean changeHistoricalQuotes)
    {
        firePropertyChange("changeHistoricalQuotes", this.changeHistoricalQuotes, //$NON-NLS-1$
                        this.changeHistoricalQuotes = changeHistoricalQuotes);
    }

    public long calculateNewStock(long oldStock)
    {
        return BigDecimal.valueOf(oldStock).multiply(newShares).divide(oldShares, 0, RoundingMode.HALF_EVEN)
                        .longValue();
    }

    /**
     * Returns the shares after the split for every transaction before the ex
     * date. A transaction that closes a position gets the remaining new shares.
     * Otherwise, the individually rounded transactions do not add up to zero.
     */
    public Map<Transaction, Long> calculateNewShares()
    {
        Map<Transaction, Long> answer = new HashMap<>();
        List<TransactionPair<PortfolioTransaction>> portfolioTransactions = new ArrayList<>();

        for (TransactionPair<?> pair : security.getTransactions(getClient()))
        {
            var t = pair.getTransaction();
            if (!t.getDateTime().toLocalDate().isBefore(exDate))
                continue;

            answer.put(t, calculateNewStock(t.getShares()));
            pair.withPortfolioTransaction().ifPresent(portfolioTransactions::add);
        }

        portfolioTransactions.sort(BY_TIME_AND_TYPE);

        Map<Portfolio, Holding> holdings = new HashMap<>();
        while (!portfolioTransactions.isEmpty())
        {
            var pair = removeNext(portfolioTransactions, holdings);
            var t = pair.getTransaction();
            var transfer = t.getCrossEntry() instanceof PortfolioTransferEntry entry ? entry : null;

            // both sides of a transfer are handled with the outbound side
            if (transfer != null && t.getType() == PortfolioTransaction.Type.TRANSFER_IN)
                continue;

            var sign = t.getType().isPurchase() ? 1 : -1;
            var holding = holdings.computeIfAbsent((Portfolio) pair.getOwner(), p -> new Holding());

            var remaining = -sign * holding.newShares;
            if (holding.oldShares + sign * t.getShares() == 0 && remaining > 0)
                answer.put(t, remaining);
            else if (transfer != null)
            {
                // the transfer closes a short position of the target
                var target = holdings.get(transfer.getTargetPortfolio());
                if (target != null && target.oldShares + t.getShares() == 0 && target.newShares < 0)
                    answer.put(t, -target.newShares);
            }

            long shares = answer.get(t);
            holding.add(sign * t.getShares(), sign * shares);

            if (transfer != null)
            {
                answer.put(transfer.getTargetTransaction(), shares);
                holdings.computeIfAbsent(transfer.getTargetPortfolio(), p -> new Holding()).add(t.getShares(),
                                shares);
            }
        }

        return answer;
    }

    private static TransactionPair<PortfolioTransaction> removeNext(
                    List<TransactionPair<PortfolioTransaction>> transactions, Map<Portfolio, Holding> holdings)
    {
        var first = transactions.get(0);
        if (isCovered(first, holdings))
            return transactions.remove(0);

        // a transfer without a time or a chain of transfers can deliver the
        // missing shares later on the same day
        var date = first.getTransaction().getDateTime().toLocalDate();
        for (int ii = 1; ii < transactions.size(); ii++)
        {
            var candidate = transactions.get(ii);
            if (!candidate.getTransaction().getDateTime().toLocalDate().equals(date))
                break;

            if (candidate.getTransaction().getType() != PortfolioTransaction.Type.SELL
                            && candidate.getTransaction().getType() != PortfolioTransaction.Type.DELIVERY_OUTBOUND
                            && isCovered(candidate, holdings))
                return transactions.remove(ii);
        }

        return transactions.remove(0);
    }

    private static boolean isCovered(TransactionPair<PortfolioTransaction> pair, Map<Portfolio, Holding> holdings)
    {
        var t = pair.getTransaction();
        if (t.getType().isPurchase())
            return true;

        var holding = holdings.get(pair.getOwner());
        return holding != null && holding.oldShares >= t.getShares();
    }

    private static LocalDateTime getSortTime(PortfolioTransaction t)
    {
        // without a time, sales and transfers count as the end of the day
        var dateTime = t.getDateTime();
        return !t.getType().isPurchase() && dateTime.toLocalTime().equals(LocalTime.MIDNIGHT)
                        ? dateTime.with(LocalTime.MAX)
                        : dateTime;
    }

    private static int getSortOrder(PortfolioTransaction t)
    {
        return switch (t.getType())
        {
            case BUY, DELIVERY_INBOUND, TRANSFER_IN -> 0;
            case TRANSFER_OUT -> 1;
            case SELL, DELIVERY_OUTBOUND -> 2;
        };
    }

    public long calculateNewQuote(long oldQuote)
    {
        return BigDecimal.valueOf(oldQuote).multiply(oldShares).divide(newShares, 0, RoundingMode.HALF_EVEN)
                        .longValue();
    }

    @Override
    public void applyChanges()
    {
        // save stock split ratio as technical values (and hence do not format
        // in the local of user) in order to restore/retrieve ratio later
        SecurityEvent event = new SecurityEvent(exDate, SecurityEvent.Type.STOCK_SPLIT, newShares + ":" + oldShares); //$NON-NLS-1$
        security.addEvent(event);

        if (isChangeTransactions())
            calculateNewShares().forEach(Transaction::setShares);

        if (isChangeHistoricalQuotes())
        {
            List<SecurityPrice> quotes = security.getPrices();
            for (SecurityPrice p : quotes)
            {
                if (p.getDate().isBefore(exDate))
                    p.setValue(calculateNewQuote(p.getValue()));
            }
        }

    }
}
