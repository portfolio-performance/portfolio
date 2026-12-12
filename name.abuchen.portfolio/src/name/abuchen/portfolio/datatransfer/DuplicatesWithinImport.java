package name.abuchen.portfolio.datatransfer;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.AccountTransferEntry;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.PortfolioTransferEntry;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.model.Transaction.Unit;

/**
 * Detects transactions contained in more than one input file of an import. As
 * many copies are kept as the file with the most occurrences contains, because
 * a single document can legitimately list identical transactions. Transactions
 * with different times are different transactions. The result does not depend on
 * the order of the items.
 */
public final class DuplicatesWithinImport
{
    /**
     * {@link Extractor.Item#getData(String) Item data} with the absolute path
     * of the input file. The source of a transaction is only the file name.
     */
    public static final String SOURCE_KEY = "sourceKey"; //$NON-NLS-1$

    private record DuplicateKey(Set<?> types, LocalDate date, String currencyCode, long amount, long shares,
                    Security security)
    {
    }

    private record Candidate(Extractor.Item item, String sourceKey, int position, LocalDateTime dateTime,
                    boolean hasErrors)
    {
        // midnight: the document does not state a time
        boolean hasTime()
        {
            return !dateTime.toLocalTime().equals(LocalTime.MIDNIGHT);
        }

        // some documents state seconds, others do not
        LocalDateTime minute()
        {
            return dateTime.truncatedTo(ChronoUnit.MINUTES);
        }
    }

    private static final Comparator<Candidate> FILE_ORDER = Comparator.comparing(Candidate::sourceKey)
                    .thenComparingInt(Candidate::position);

    // prefer the purchase document with fees and taxes to the account statement
    private static final Comparator<Candidate> KEEP_ORDER = Comparator //
                    .comparing(Candidate::hasErrors) //
                    .thenComparing(Comparator.comparingLong(DuplicatesWithinImport::countFeeAndTaxUnits).reversed()) //
                    .thenComparing(c -> !hasGrossValueUnit(c)) //
                    .thenComparing(FILE_ORDER);

    private final Map<Extractor.Item, Extractor.Item> duplicate2kept;

    private DuplicatesWithinImport(Map<Extractor.Item, Extractor.Item> duplicate2kept)
    {
        this.duplicate2kept = duplicate2kept;
    }

    /**
     * @param hasErrors
     *            true if the item cannot be imported; a copy without errors is
     *            kept rather than a copy with errors
     */
    public static DuplicatesWithinImport of(List<Extractor.Item> items, Predicate<Extractor.Item> hasErrors)
    {
        Map<DuplicateKey, List<Candidate>> groups = new HashMap<>();
        Map<String, Integer> positions = new HashMap<>();

        for (var item : items)
        {
            // a missing date is reported by CheckTransactionDateAction
            var transaction = transactionOf(item);
            if (transaction == null || transaction.getDateTime() == null)
                continue;

            var sourceKey = sourceKeyOf(item);
            if (sourceKey == null)
                continue;

            var position = positions.merge(sourceKey, 1, Integer::sum);

            groups.computeIfAbsent(duplicateKeyOf(transaction), k -> new ArrayList<>())
                            .add(new Candidate(item, sourceKey, position, transaction.getDateTime(),
                                             hasErrors.test(item)));
        }

        Map<Extractor.Item, Extractor.Item> duplicate2kept = new IdentityHashMap<>();

        for (var group : groups.values())
            collectDuplicates(group, duplicate2kept);

        return new DuplicatesWithinImport(duplicate2kept);
    }

    private static void collectDuplicates(List<Candidate> group, Map<Extractor.Item, Extractor.Item> duplicate2kept)
    {
        var withoutTime = group.stream().filter(c -> !c.hasTime()).toList();
        var byMinute = group.stream().filter(Candidate::hasTime)
                        .collect(Collectors.groupingBy(Candidate::minute, TreeMap::new, Collectors.toList())).values();

        if (byMinute.isEmpty())
            keepCopies(group, duplicate2kept);
        else if (withoutTime.isEmpty())
            byMinute.forEach(sameMinute -> keepCopies(sameMinute, duplicate2kept));
        else
            keepOneCopyPerExecution(executionsOf(byMinute, withoutTime), duplicate2kept);
    }

    private static void keepCopies(List<Candidate> copies, Map<Extractor.Item, Extractor.Item> duplicate2kept)
    {
        var numberToKeep = maxOccurrencesPerFile(copies);

        var sorted = copies.stream().sorted(KEEP_ORDER).toList();
        var kept = sorted.subList(0, numberToKeep);

        var index = 0;
        for (var duplicate : sorted.subList(numberToKeep, sorted.size()))
        {
            // never empty: no file has more occurrences than are kept
            var others = kept.stream().filter(c -> !c.sourceKey().equals(duplicate.sourceKey())).toList();

            duplicate2kept.put(duplicate.item(), others.get(index++ % others.size()).item());
        }
    }

    /**
     * Groups the copies by execution if only some of them state a time, e.g.
     * an account statement without and purchase documents with times. The n-th
     * occurrence of a minute within a file is its n-th execution. A copy
     * without time belongs to the first execution without a copy from the same
     * file.
     */
    private static List<List<Candidate>> executionsOf(Collection<List<Candidate>> byMinute,
                    List<Candidate> withoutTime)
    {
        List<List<Candidate>> executions = new ArrayList<>();

        for (var sameMinute : byMinute)
        {
            List<List<Candidate>> executionsOfMinute = new ArrayList<>();
            sameMinute.stream().sorted(FILE_ORDER).forEach(c -> addToExecution(c, executionsOfMinute));
            executions.addAll(executionsOfMinute);
        }

        withoutTime.stream().sorted(FILE_ORDER).forEach(c -> addToExecution(c, executions));

        return executions;
    }

    private static void addToExecution(Candidate candidate, List<List<Candidate>> executions)
    {
        for (var execution : executions)
        {
            if (execution.stream().noneMatch(c -> c.sourceKey().equals(candidate.sourceKey())))
            {
                execution.add(candidate);
                return;
            }
        }

        executions.add(new ArrayList<>(List.of(candidate)));
    }

    private static void keepOneCopyPerExecution(List<List<Candidate>> executions,
                    Map<Extractor.Item, Extractor.Item> duplicate2kept)
    {
        for (var execution : executions)
        {
            var sorted = execution.stream().sorted(KEEP_ORDER).toList();
            sorted.stream().skip(1).forEach(c -> duplicate2kept.put(c.item(), sorted.get(0).item()));
        }
    }

    private static int maxOccurrencesPerFile(List<Candidate> candidates)
    {
        Map<String, Integer> occurrences = new HashMap<>();
        candidates.forEach(c -> occurrences.merge(c.sourceKey(), 1, Integer::sum));
        return Collections.max(occurrences.values());
    }

    /**
     * Returns the kept copy from another input file, empty if the item is not a
     * duplicate.
     */
    public Optional<Extractor.Item> keptCopyOf(Extractor.Item item)
    {
        return Optional.ofNullable(duplicate2kept.get(item));
    }

    private static Transaction transactionOf(Extractor.Item item)
    {
        var subject = item.getSubject();

        if (subject instanceof Transaction transaction)
            return transaction;
        else if (subject instanceof BuySellEntry entry)
            return entry.getPortfolioTransaction();
        else if (subject instanceof AccountTransferEntry entry)
            return entry.getSourceTransaction();
        else if (subject instanceof PortfolioTransferEntry entry)
            return entry.getTargetTransaction();
        else
            return null;
    }

    private static String sourceKeyOf(Extractor.Item item)
    {
        return item.getData(SOURCE_KEY) instanceof String sourceKey ? sourceKey : item.getSource();
    }

    private static DuplicateKey duplicateKeyOf(Transaction transaction)
    {
        Set<?> types;
        if (transaction instanceof AccountTransaction t)
            types = equivalentTypesOf(t.getType());
        else if (transaction instanceof PortfolioTransaction t)
            types = equivalentTypesOf(t.getType());
        else
            throw new IllegalArgumentException(transaction.getClass().getName());

        return new DuplicateKey(types, transaction.getDateTime().toLocalDate(), transaction.getCurrencyCode(),
                        transaction.getAmount(), transaction.getShares(), transaction.getSecurity());
    }

    private static long countFeeAndTaxUnits(Candidate candidate)
    {
        return transactionOf(candidate.item()).getUnits() //
                        .filter(u -> u.getType() == Unit.Type.FEE || u.getType() == Unit.Type.TAX) //
                        .count();
    }

    private static boolean hasGrossValueUnit(Candidate candidate)
    {
        return transactionOf(candidate.item()).getUnit(Unit.Type.GROSS_VALUE).isPresent();
    }

    // equivalent types as in DetectDuplicatesAction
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
            case BUY, DELIVERY_INBOUND -> EnumSet.of(PortfolioTransaction.Type.BUY,
                            PortfolioTransaction.Type.DELIVERY_INBOUND);
            case SELL, DELIVERY_OUTBOUND -> EnumSet.of(PortfolioTransaction.Type.SELL,
                            PortfolioTransaction.Type.DELIVERY_OUTBOUND);
            default -> EnumSet.of(type);
        };
    }
}
