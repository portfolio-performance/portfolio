package name.abuchen.portfolio.datatransfer.actions;

import java.text.MessageFormat;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import name.abuchen.portfolio.Messages;
import name.abuchen.portfolio.datatransfer.ImportAction;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.AccountTransferEntry;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Named;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.PortfolioTransferEntry;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.model.Transaction.Unit;

public class DetectDuplicatesAction implements ImportAction
{
    private final Client client;

    public DetectDuplicatesAction(Client client)
    {
        this.client = client;
    }

    @Override
    public Status process(AccountTransaction transaction, Account account)
    {
        return toStatus(findDuplicate(transaction, account.getTransactions()));
    }

    @Override
    public Status process(PortfolioTransaction transaction, Portfolio portfolio)
    {
        return toStatus(findDuplicate(transaction, portfolio.getTransactions()));
    }

    @Override
    public Status process(BuySellEntry entry, Account account, Portfolio portfolio)
    {
        // search for a match in existing investment plan transactions
        var plans = client.getPlans();
        var i = plans.stream() //
                        .filter(p -> p.getSecurity() != null
                                        && p.getSecurity().equals(entry.getPortfolioTransaction().getSecurity()))
                        .iterator();
        while (i.hasNext())
        {
            var transactions = i.next().getTransactions();
            for (Transaction t : transactions)
            {
                // use portfolio transaction, because it contains the number of
                // shares
                if (isInvestmentPlanDuplicate(entry.getPortfolioTransaction(), t))
                    return new Status(Status.Code.WARNING, Messages.InvestmentPlanItemImportToolTip);
            }
        }

        var status = toStatus(findDuplicate(entry.getAccountTransaction(), account.getTransactions()));
        if (status.getCode() != Status.Code.OK)
            return status;
        return toStatus(findDuplicate(entry.getPortfolioTransaction(), portfolio.getTransactions()));
    }

    @Override
    public Status process(AccountTransferEntry entry, Account source, Account target)
    {
        // one side may already exist on its own, e.g. as a deposit
        var inSource = findDuplicate(entry.getSourceTransaction(), source.getTransactions());
        var inTarget = findDuplicate(entry.getTargetTransaction(), target.getTransactions());

        if (inSource.isPresent() && inTarget.isEmpty())
            return oneSideExists(inSource.get().getType(), source);
        if (inTarget.isPresent() && inSource.isEmpty())
            return oneSideExists(inTarget.get().getType(), target);
        return toStatus(inSource);
    }

    @Override
    public Status process(PortfolioTransferEntry entry, Portfolio source, Portfolio target)
    {
        // one side may already exist on its own, e.g. as a delivery
        var inSource = findDuplicate(entry.getSourceTransaction(), source.getTransactions());
        var inTarget = findDuplicate(entry.getTargetTransaction(), target.getTransactions());

        if (inSource.isPresent() && inTarget.isEmpty())
            return oneSideExists(inSource.get().getType(), source);
        if (inTarget.isPresent() && inSource.isEmpty())
            return oneSideExists(inTarget.get().getType(), target);
        return toStatus(inSource);
    }

    public Transaction findInvestmentPlanTransaction(Transaction subject, List<Transaction> transactions)
    {
        for (Transaction t : transactions)
        {
            // search investment plan transactions for potential duplicates
            if (isInvestmentPlanDuplicate(subject, t))
                return t;
        }
        return null;
    }

    private Status toStatus(Optional<? extends Transaction> duplicate)
    {
        return duplicate.isPresent() ? new Status(Status.Code.WARNING, Messages.LabelPotentialDuplicate)
                        : Status.OK_STATUS;
    }

    private Status oneSideExists(Enum<?> type, Named owner)
    {
        return new Status(Status.Code.WARNING,
                        MessageFormat.format(Messages.LabelPotentialDuplicateOneSide, type, owner.getName()));
    }

    private static <T extends Transaction> Optional<T> findDuplicate(T subject, List<T> transactions)
    {
        return findDuplicates(subject, transactions).findFirst();
    }

    private static <T extends Transaction> Stream<T> findDuplicates(T subject, List<T> transactions)
    {
        return transactions.stream().filter(t -> isEquivalentType(subject, t) && isPotentialDuplicate(subject, t));
    }

    private static boolean isEquivalentType(Transaction subject, Transaction other)
    {
        if (subject instanceof AccountTransaction s && other instanceof AccountTransaction o)
            return equivalentTypesOf(s.getType()).contains(o.getType());
        else if (subject instanceof PortfolioTransaction s && other instanceof PortfolioTransaction o)
            return equivalentTypesOf(s.getType()).contains(o.getType());
        else
            return false;
    }

    private static EnumSet<AccountTransaction.Type> equivalentTypesOf(AccountTransaction.Type type)
    {
        return switch (type)
        {
            case DEPOSIT, TRANSFER_IN -> EnumSet.of(AccountTransaction.Type.DEPOSIT,
                            AccountTransaction.Type.TRANSFER_IN);
            case REMOVAL, TRANSFER_OUT -> EnumSet.of(AccountTransaction.Type.REMOVAL,
                            AccountTransaction.Type.TRANSFER_OUT);
            default -> EnumSet.of(type);
        };
    }

    private static EnumSet<PortfolioTransaction.Type> equivalentTypesOf(PortfolioTransaction.Type type)
    {
        return switch (type)
        {
            case BUY -> EnumSet.of(PortfolioTransaction.Type.BUY, PortfolioTransaction.Type.DELIVERY_INBOUND);
            case SELL -> EnumSet.of(PortfolioTransaction.Type.SELL, PortfolioTransaction.Type.DELIVERY_OUTBOUND);
            case TRANSFER_IN -> EnumSet.of(PortfolioTransaction.Type.TRANSFER_IN,
                            PortfolioTransaction.Type.DELIVERY_INBOUND);
            case TRANSFER_OUT -> EnumSet.of(PortfolioTransaction.Type.TRANSFER_OUT,
                            PortfolioTransaction.Type.DELIVERY_OUTBOUND);
            case DELIVERY_INBOUND -> EnumSet.of(PortfolioTransaction.Type.DELIVERY_INBOUND,
                            PortfolioTransaction.Type.BUY, PortfolioTransaction.Type.TRANSFER_IN);
            case DELIVERY_OUTBOUND -> EnumSet.of(PortfolioTransaction.Type.DELIVERY_OUTBOUND,
                            PortfolioTransaction.Type.SELL, PortfolioTransaction.Type.TRANSFER_OUT);
        };
    }

    private static boolean isPotentialDuplicate(Transaction subject, Transaction other)
    {
        // existing transactions can lack a date, see
        // MissingTransactionDateCheck
        if (subject.getDateTime() == null || other.getDateTime() == null)
            return false;

        if (!other.getDateTime().toLocalDate().equals(subject.getDateTime().toLocalDate()))
            return false;

        if (!isSameTime(subject.getDateTime(), other.getDateTime()))
            return false;

        if (!other.getCurrencyCode().equals(subject.getCurrencyCode()))
            return false;

        if (other.getAmount() != subject.getAmount() && !hasEquivalentInterestAmount(subject, other))
            return false;

        if (other.getShares() != subject.getShares() && !hasMissingDividendShares(subject, other))
            return false;

        if (!Objects.equals(other.getSecurity(), subject.getSecurity())) // NOSONAR
            return false;

        return true;
    }

    private static boolean isSameTime(LocalDateTime a, LocalDateTime b)
    {
        // some documents state seconds, others do not
        return !hasTime(a) || !hasTime(b)
                        || a.truncatedTo(ChronoUnit.MINUTES).equals(b.truncatedTo(ChronoUnit.MINUTES));
    }

    private static boolean hasTime(LocalDateTime dateTime)
    {
        // midnight: the document does not state a time
        return !dateTime.toLocalTime().equals(LocalTime.MIDNIGHT);
    }

    private static boolean hasEquivalentInterestAmount(Transaction subject, Transaction other)
    {
        if (!(subject instanceof AccountTransaction accountTransaction)
                        || accountTransaction.getType() != AccountTransaction.Type.INTEREST)
            return false;

        long subjectTax = subject.getUnitSum(Unit.Type.TAX).getAmount();
        long otherTax = other.getUnitSum(Unit.Type.TAX).getAmount();
        return (subjectTax > 0 && otherTax == 0 && subject.getGrossValue().getAmount() == other.getAmount())
                        || (otherTax > 0 && subjectTax == 0 && other.getGrossValue().getAmount() == subject.getAmount());
    }

    private static boolean hasMissingDividendShares(Transaction subject, Transaction other)
    {
        return subject instanceof AccountTransaction accountTransaction
                        && accountTransaction.getType() == AccountTransaction.Type.DIVIDENDS
                        && (subject.getShares() == 0 || other.getShares() == 0);
    }

    /*
     * The other transaction is one generated by an investment plan, stored in
     * the client
     */
    private boolean isInvestmentPlanDuplicate(Transaction subject, Transaction other)
    {
        if (!other.getCurrencyCode().equals(subject.getCurrencyCode()))
            return false;

        if (!Objects.equals(other.getSecurity(), subject.getSecurity())) // NOSONAR
            return false;

        // amount might differ due to rounding - accept a difference of 1%
        long amount = subject.getAmount();
        if (amount * 1.01 < other.getAmount() || amount * 0.99 > other.getAmount())
            return false;

        LocalDateTime date = subject.getDateTime();
        // date can be up to five days after other's date (due to shifted
        // executions on weekends and holidays)
        if (date.isBefore(other.getDateTime()) || date.minusDays(5).isAfter(other.getDateTime()))
            return false;

        // number of shares might differ due to differing prices per share used
        // by investment plan
        // accept a difference of 10%
        long shares = subject.getShares();
        if (shares * 1.1 < other.getShares() || shares * 0.9 > other.getShares())
            return false;

        return true;
    }
}
