package name.abuchen.portfolio.datatransfer.actions;

import java.text.MessageFormat;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Stream;

import name.abuchen.portfolio.Messages;
import name.abuchen.portfolio.datatransfer.DuplicatesWithinImport;
import name.abuchen.portfolio.datatransfer.Extractor;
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
    /**
     * An existing transaction, or the cross entry if both of its sides are
     * matched together.
     */
    private record Existing(Object identity, String uuid, boolean bothSides, boolean sameFile, boolean sameTime)
    {
        static Existing of(Transaction subject, Transaction other)
        {
            var sameFile = other.getSource() != null && other.getSource().equals(subject.getSource());
            var sameTime = hasTime(subject.getDateTime()) && hasTime(other.getDateTime());

            // the sides of an existing transfer can be imported one by one, e.g.
            // as removal and deposit: both of them are duplicates
            var crossEntry = other.getCrossEntry();
            if (crossEntry == null || !(crossEntry instanceof BuySellEntry) && subject.getCrossEntry() == null)
                return new Existing(other, other.getUUID(), false, sameFile, sameTime);

            var crossUUID = crossEntry.getCrossTransaction(other).getUUID();
            var uuid = other.getUUID().compareTo(crossUUID) <= 0 ? other.getUUID() : crossUUID;
            return new Existing(crossEntry, uuid, false, sameFile, sameTime);
        }

        Existing withOtherSide(Existing side)
        {
            return new Existing(identity, uuid, true, sameFile || side.sameFile, sameTime || side.sameTime);
        }
    }

    private record Imported(Object subject, String sourceKey, int position)
    {
    }

    private record Pair(Imported imported, Existing existing)
    {
    }

    // both sides first: a transfer from A to C also matches one side of an
    // existing transfer from A to B
    private static final Comparator<Existing> BEST_MATCH = Comparator.comparing(Existing::bothSides)
                    .thenComparing(Existing::sameFile).thenComparing(Existing::sameTime).reversed();

    // independent of the order in which the files are read
    private static final Comparator<Imported> FILE_ORDER = Comparator.comparing(Imported::sourceKey)
                    .thenComparingInt(Imported::position);

    private static final Comparator<Pair> PAIR_ORDER = Comparator.comparing(Pair::existing, BEST_MATCH)
                    .thenComparing(Pair::imported, FILE_ORDER) //
                    .thenComparing(pair -> pair.existing().uuid());

    /**
     * Collects the existing transactions matching an item, using the same
     * accounts and portfolios as the check itself.
     */
    private static class MatchCollector implements ImportAction
    {
        private Object subject;
        private final Map<Object, Existing> matches = new IdentityHashMap<>();

        @Override
        public Status process(AccountTransaction transaction, Account account)
        {
            subject = transaction;
            return collect(transaction, account.getTransactions());
        }

        @Override
        public Status process(PortfolioTransaction transaction, Portfolio portfolio)
        {
            subject = transaction;
            return collect(transaction, portfolio.getTransactions());
        }

        @Override
        public Status process(BuySellEntry entry, Account account, Portfolio portfolio)
        {
            subject = entry;
            collect(entry.getAccountTransaction(), account.getTransactions());
            return collect(entry.getPortfolioTransaction(), portfolio.getTransactions());
        }

        @Override
        public Status process(AccountTransferEntry entry, Account source, Account target)
        {
            subject = entry;
            collect(entry.getSourceTransaction(), source.getTransactions());
            return collect(entry.getTargetTransaction(), target.getTransactions());
        }

        @Override
        public Status process(PortfolioTransferEntry entry, Portfolio source, Portfolio target)
        {
            subject = entry;
            collect(entry.getSourceTransaction(), source.getTransactions());
            return collect(entry.getTargetTransaction(), target.getTransactions());
        }

        private <T extends Transaction> Status collect(T transaction, List<T> transactions)
        {
            findDuplicates(transaction, transactions).map(other -> Existing.of(transaction, other))
                            .forEach(existing -> matches.merge(existing.identity(), existing,
                                            Existing::withOtherSide));
            return Status.OK_STATUS;
        }
    }

    private final Client client;

    /**
     * Imported transactions and entries which match existing transactions, but
     * only those which are already assigned to other imported ones.
     */
    private final Set<Object> unassigned;

    /**
     * Marks every imported transaction matching an existing one.
     */
    public DetectDuplicatesAction(Client client)
    {
        this.client = client;
        this.unassigned = Set.of();
    }

    /**
     * Marks at most one of the items per existing transaction.
     *
     * @param excluded
     *            items which do not use up an existing transaction, e.g. because
     *            they cannot be imported. They are marked if they match any
     *            existing transaction.
     */
    public DetectDuplicatesAction(Client client, List<Extractor.Item> items, Context context,
                    Predicate<Extractor.Item> excluded)
    {
        this.client = client;
        this.unassigned = findUnassigned(items.stream().filter(excluded.negate()).toList(), context);
    }

    private static Set<Object> findUnassigned(List<Extractor.Item> items, Context context)
    {
        var pairs = collectPairs(items, context);

        Map<Imported, List<Object>> candidates = new HashMap<>();
        pairs.forEach(p -> candidates.computeIfAbsent(p.imported(), k -> new ArrayList<>())
                        .add(p.existing().identity()));

        // the best matches first
        Map<Object, Imported> assignments = new IdentityHashMap<>();
        Set<Imported> open = new TreeSet<>(FILE_ORDER);
        open.addAll(candidates.keySet());
        for (var pair : pairs)
        {
            if (open.contains(pair.imported()) && !assignments.containsKey(pair.existing().identity()))
            {
                assignments.put(pair.existing().identity(), pair.imported());
                open.remove(pair.imported());
            }
        }

        // then as many of the others as possible
        open.removeIf(imported -> assign(imported, candidates, assignments, newIdentitySet()));

        var answer = newIdentitySet();
        open.forEach(imported -> answer.add(imported.subject()));
        return answer;
    }

    private static List<Pair> collectPairs(List<Extractor.Item> items, Context context)
    {
        List<Pair> pairs = new ArrayList<>();
        Map<String, Integer> positions = new HashMap<>();

        for (var item : items)
        {
            var collector = new MatchCollector();
            try
            {
                item.apply(collector, context);
            }
            catch (RuntimeException e)
            {
                // reported when the item itself is checked
                continue;
            }

            var sourceKey = item.getData(DuplicatesWithinImport.SOURCE_KEY) instanceof String key ? key
                            : Objects.toString(item.getSource(), ""); //$NON-NLS-1$
            var imported = new Imported(collector.subject, sourceKey, positions.merge(sourceKey, 1, Integer::sum));

            collector.matches.values().forEach(existing -> pairs.add(new Pair(imported, existing)));
        }

        pairs.sort(PAIR_ORDER);
        return pairs;
    }

    /**
     * Assigns one of the candidates. If all of them are taken, tries to move
     * the other imported transactions to another existing one.
     */
    private static boolean assign(Imported imported, Map<Imported, List<Object>> candidates,
                    Map<Object, Imported> assignments, Set<Object> visited)
    {
        for (var existing : candidates.get(imported))
        {
            if (!visited.add(existing))
                continue;

            var other = assignments.get(existing);
            if (other == null || assign(other, candidates, assignments, visited))
            {
                assignments.put(existing, imported);
                return true;
            }
        }

        return false;
    }

    private static Set<Object> newIdentitySet()
    {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }

    @Override
    public Status process(AccountTransaction transaction, Account account)
    {
        if (unassigned.contains(transaction))
            return Status.OK_STATUS;

        return toStatus(findDuplicate(transaction, account.getTransactions()));
    }

    @Override
    public Status process(PortfolioTransaction transaction, Portfolio portfolio)
    {
        if (unassigned.contains(transaction))
            return Status.OK_STATUS;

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

        if (unassigned.contains(entry))
            return Status.OK_STATUS;

        var status = toStatus(findDuplicate(entry.getAccountTransaction(), account.getTransactions()));
        if (status.getCode() != Status.Code.OK)
            return status;
        return toStatus(findDuplicate(entry.getPortfolioTransaction(), portfolio.getTransactions()));
    }

    @Override
    public Status process(AccountTransferEntry entry, Account source, Account target)
    {
        if (unassigned.contains(entry))
            return Status.OK_STATUS;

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
        if (unassigned.contains(entry))
            return Status.OK_STATUS;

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
