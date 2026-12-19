package name.abuchen.portfolio.snapshot;

import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.CashflowCategory;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.TransactionPair;
import name.abuchen.portfolio.money.CurrencyConverter;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.MutableMoney;
import name.abuchen.portfolio.util.Interval;

public class CashflowCollector
{
    public record CategoryTotal(CashflowCategory category, Money total, int count)
    {
    }

    public record Snapshot(List<CategoryTotal> expenses, List<CategoryTotal> income, Money totalExpenses,
                    Money totalIncome, Money net, List<TransactionPair<AccountTransaction>> transactions)
    {
    }

    public enum LineKind
    {
        EXPENSE_CATEGORY, INCOME_CATEGORY, TOTAL_EXPENSES, TOTAL_INCOME, NET
    }

    public static final class MonthlyLine
    {
        private final LineKind kind;
        private final CashflowCategory category;
        private final long[] values;
        private long sum;

        public MonthlyLine(LineKind kind, CashflowCategory category, int noOfMonths)
        {
            this.kind = kind;
            this.category = category;
            this.values = new long[noOfMonths];
        }

        public LineKind getKind()
        {
            return kind;
        }

        public CashflowCategory getCategory()
        {
            return category;
        }

        public long getValue(int index)
        {
            return values[index];
        }

        public long getSum()
        {
            return sum;
        }

        public int getNoOfMonths()
        {
            return values.length;
        }

        public boolean isTotal()
        {
            return kind == LineKind.TOTAL_EXPENSES || kind == LineKind.TOTAL_INCOME || kind == LineKind.NET;
        }

        private void add(int index, long amount)
        {
            values[index] += amount;
            sum += amount;
        }
    }

    public record MonthlyReport(int startYear, int noOfMonths, List<MonthlyLine> lines, MonthlyLine totalExpenses,
                    MonthlyLine totalIncome, MonthlyLine net, List<TransactionPair<AccountTransaction>> transactions)
    {
        public MonthlyLine lineFor(CashflowCategory category)
        {
            return lines.stream().filter(line -> line.getCategory() == category).findFirst().orElse(null);
        }
    }

    private CashflowCollector()
    {
    }

    public static Snapshot collect(Client client, CurrencyConverter converter)
    {
        var expenseTotals = new EnumMap<CashflowCategory, MutableMoney>(CashflowCategory.class);
        var incomeTotals = new EnumMap<CashflowCategory, MutableMoney>(CashflowCategory.class);
        var expenseCounts = new EnumMap<CashflowCategory, Integer>(CashflowCategory.class);
        var incomeCounts = new EnumMap<CashflowCategory, Integer>(CashflowCategory.class);
        var transactions = new ArrayList<TransactionPair<AccountTransaction>>();

        var termCurrency = converter.getTermCurrency();
        var totalExpenses = MutableMoney.of(termCurrency);
        var totalIncome = MutableMoney.of(termCurrency);

        for (Account account : client.getAccounts())
        {
            for (AccountTransaction transaction : account.getTransactions())
            {
                var category = categoryOf(transaction);
                if (category == null)
                    continue;

                var amount = transaction.getMonetaryAmount().with(converter.at(transaction.getDateTime()));
                transactions.add(new TransactionPair<>(account, transaction));

                if (category.isExpense())
                {
                    expenseTotals.computeIfAbsent(category, key -> MutableMoney.of(termCurrency)).add(amount);
                    expenseCounts.merge(category, 1, Integer::sum);
                    totalExpenses.add(amount);
                }
                else
                {
                    incomeTotals.computeIfAbsent(category, key -> MutableMoney.of(termCurrency)).add(amount);
                    incomeCounts.merge(category, 1, Integer::sum);
                    totalIncome.add(amount);
                }
            }
        }

        transactions.sort(TransactionPair.BY_DATE);

        return new Snapshot(toTotals(expenseTotals, expenseCounts), toTotals(incomeTotals, incomeCounts),
                        totalExpenses.toMoney(), totalIncome.toMoney(),
                        totalIncome.toMoney().subtract(totalExpenses.toMoney()), transactions);
    }

    public static MonthlyReport collectMonthly(Client client, CurrencyConverter converter, int startYear)
    {
        var now = LocalDate.now();
        if (startYear > now.getYear())
            throw new IllegalArgumentException("start year " + startYear + " is after " + now.getYear()); //$NON-NLS-1$ //$NON-NLS-2$

        var noOfMonths = (now.getYear() - startYear) * 12 + now.getMonthValue();
        var interval = Interval.of(LocalDate.of(startYear - 1, Month.DECEMBER, 31), now);

        var expenseLines = new EnumMap<CashflowCategory, MonthlyLine>(CashflowCategory.class);
        var incomeLines = new EnumMap<CashflowCategory, MonthlyLine>(CashflowCategory.class);
        var totalExpenses = new MonthlyLine(LineKind.TOTAL_EXPENSES, null, noOfMonths);
        var totalIncome = new MonthlyLine(LineKind.TOTAL_INCOME, null, noOfMonths);
        var net = new MonthlyLine(LineKind.NET, null, noOfMonths);
        var transactions = new ArrayList<TransactionPair<AccountTransaction>>();

        for (Account account : client.getAccounts())
        {
            for (AccountTransaction transaction : account.getTransactions())
            {
                var category = categoryOf(transaction);
                if (category == null)
                    continue;

                if (!interval.contains(transaction.getDateTime()))
                    continue;

                var amount = transaction.getMonetaryAmount().with(converter.at(transaction.getDateTime())).getAmount();
                var index = (transaction.getDateTime().getYear() - startYear) * 12
                                + transaction.getDateTime().getMonthValue() - 1;
                if (index < 0 || index >= noOfMonths)
                    continue;

                transactions.add(new TransactionPair<>(account, transaction));

                if (category.isExpense())
                {
                    expenseLines.computeIfAbsent(category,
                                    key -> new MonthlyLine(LineKind.EXPENSE_CATEGORY, key, noOfMonths)).add(index,
                                                    amount);
                    totalExpenses.add(index, amount);
                    net.add(index, -amount);
                }
                else
                {
                    incomeLines.computeIfAbsent(category,
                                    key -> new MonthlyLine(LineKind.INCOME_CATEGORY, key, noOfMonths)).add(index,
                                                    amount);
                    totalIncome.add(index, amount);
                    net.add(index, amount);
                }
            }
        }

        transactions.sort(TransactionPair.BY_DATE);

        var lines = new ArrayList<MonthlyLine>();
        expenseLines.values().stream().sorted(Comparator.comparing(MonthlyLine::getSum).reversed()).forEach(lines::add);
        lines.add(totalExpenses);
        incomeLines.values().stream().sorted(Comparator.comparing(MonthlyLine::getSum).reversed()).forEach(lines::add);
        lines.add(totalIncome);
        lines.add(net);

        return new MonthlyReport(startYear, noOfMonths, lines, totalExpenses, totalIncome, net, transactions);
    }

    public static CashflowCategory categoryOf(AccountTransaction transaction)
    {
        return switch (transaction.getType())
        {
            case EXPENSE, INCOME -> {
                var category = transaction.getCashflowCategory();
                if (category == null)
                    yield transaction.getType() == AccountTransaction.Type.EXPENSE ? CashflowCategory.OTHER_EXPENSE
                                    : CashflowCategory.OTHER_INCOME;
                if (transaction.getType() == AccountTransaction.Type.EXPENSE && category.isIncome())
                    yield CashflowCategory.OTHER_EXPENSE;
                if (transaction.getType() == AccountTransaction.Type.INCOME && category.isExpense())
                    yield CashflowCategory.OTHER_INCOME;
                yield category;
            }
            case REMOVAL -> {
                var category = CashflowCategory.parse(transaction.getCategory());
                yield category != null && category.isExpense() ? category : null;
            }
            case DEPOSIT -> {
                var category = CashflowCategory.parse(transaction.getCategory());
                yield category != null && category.isIncome() ? category : null;
            }
            case RENT -> CashflowCategory.RENT_RECEIVED;
            case INTEREST -> CashflowCategory.INTEREST;
            case DIVIDENDS -> CashflowCategory.DIVIDENDS;
            case TAX_REFUND, FEES_REFUND -> CashflowCategory.REFUNDS;
            default -> null;
        };
    }

    private static List<CategoryTotal> toTotals(Map<CashflowCategory, MutableMoney> totals,
                    Map<CashflowCategory, Integer> counts)
    {
        return totals.entrySet().stream()
                        .map(entry -> new CategoryTotal(entry.getKey(), entry.getValue().toMoney(),
                                        counts.getOrDefault(entry.getKey(), 0)))
                        .sorted(Comparator.comparing((CategoryTotal total) -> total.total().getAmount()).reversed())
                        .toList();
    }
}
