package name.abuchen.portfolio.snapshot;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.MatcherAssert.assertThat;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.Month;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.Test;

import name.abuchen.portfolio.junit.TestCurrencyConverter;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.CashflowCategory;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ClientFactory;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;

@SuppressWarnings("nls")
public class CashflowCollectorTest
{
    @Test
    public void testCategoryTotalsIncludeExpensesIncomeAndRent()
    {
        var client = sampleClient();
        var snapshot = CashflowCollector.collect(client, new TestCurrencyConverter());

        assertThat(snapshot.totalExpenses(), is(Money.of(CurrencyUnit.EUR, 230_00)));
        assertThat(snapshot.totalIncome(), is(Money.of(CurrencyUnit.EUR, 2_190_00)));
        assertThat(snapshot.net(), is(Money.of(CurrencyUnit.EUR, 1_960_00)));

        assertThat(totalFor(snapshot.expenses(), CashflowCategory.GROCERIES), is(Money.of(CurrencyUnit.EUR, 130_00)));
        assertThat(totalFor(snapshot.expenses(), CashflowCategory.FUEL), is(Money.of(CurrencyUnit.EUR, 60_00)));
        assertThat(totalFor(snapshot.expenses(), CashflowCategory.GYM), is(Money.of(CurrencyUnit.EUR, 40_00)));
        assertThat(totalFor(snapshot.income(), CashflowCategory.SALARY), is(Money.of(CurrencyUnit.EUR, 2_000_00)));
        assertThat(totalFor(snapshot.income(), CashflowCategory.RENT_RECEIVED), is(Money.of(CurrencyUnit.EUR, 150_00)));
        assertThat(totalFor(snapshot.income(), CashflowCategory.DIVIDENDS), is(Money.of(CurrencyUnit.EUR, 40_00)));
    }

    @Test
    public void testMonthlyTotalsSubtractExpensesFromIncome()
    {
        var client = sampleClient();
        var report = CashflowCollector.collectMonthly(client, new TestCurrencyConverter(), 2026);

        var january = 0;
        var february = 1;

        assertThat(report.totalExpenses().getValue(january), is(180_00L));
        assertThat(report.totalIncome().getValue(january), is(2_190_00L));
        assertThat(report.net().getValue(january), is(2_010_00L));

        assertThat(report.lineFor(CashflowCategory.GROCERIES).getValue(january), is(80_00L));
        assertThat(report.lineFor(CashflowCategory.FUEL).getValue(january), is(60_00L));
        assertThat(report.lineFor(CashflowCategory.GYM).getValue(january), is(40_00L));
        assertThat(report.lineFor(CashflowCategory.SALARY).getValue(january), is(2_000_00L));
        assertThat(report.lineFor(CashflowCategory.RENT_RECEIVED).getValue(january), is(150_00L));
        assertThat(report.lineFor(CashflowCategory.DIVIDENDS).getValue(january), is(40_00L));

        assertThat(report.totalExpenses().getValue(february), is(50_00L));
        assertThat(report.totalIncome().getValue(february), is(0L));
        assertThat(report.net().getValue(february), is(-50_00L));
        assertThat(report.lineFor(CashflowCategory.GROCERIES).getValue(february), is(50_00L));

        assertThat(report.net().getSum(), is(report.totalIncome().getSum() - report.totalExpenses().getSum()));
        assertThat(report.net().getValue(january),
                        is(report.totalIncome().getValue(january) - report.totalExpenses().getValue(january)));
    }

    @Test
    public void testCategorizedRemovalCountsAsExpenseAndUncategorizedRemovalDoesNot()
    {
        var client = new Client();
        var account = new Account();
        account.setCurrencyCode(CurrencyUnit.EUR);
        client.addAccount(account);

        account.addTransaction(removal(CashflowCategory.GROCERIES, 45_00, 2026, Month.MARCH, 4));
        account.addTransaction(new AccountTransaction(LocalDateTime.of(2026, Month.MARCH, 5, 9, 0), CurrencyUnit.EUR,
                        20_00, null, AccountTransaction.Type.REMOVAL));
        account.addTransaction(new AccountTransaction(LocalDateTime.of(2026, Month.MARCH, 6, 9, 0), CurrencyUnit.EUR,
                        70_00, null, AccountTransaction.Type.DIVIDENDS));

        var snapshot = CashflowCollector.collect(client, new TestCurrencyConverter());
        assertThat(snapshot.totalExpenses(), is(Money.of(CurrencyUnit.EUR, 45_00)));
        assertThat(snapshot.totalIncome(), is(Money.of(CurrencyUnit.EUR, 70_00)));
        assertThat(snapshot.net(), is(Money.of(CurrencyUnit.EUR, 25_00)));
        assertThat(CashflowCollector.categoryOf(account.getTransactions().get(1)), is(nullValue()));

        var report = CashflowCollector.collectMonthly(client, new TestCurrencyConverter(), 2026);
        var march = 2;
        assertThat(report.totalExpenses().getValue(march), is(45_00L));
        assertThat(report.totalIncome().getValue(march), is(70_00L));
        assertThat(report.net().getValue(march), is(25_00L));
    }

    @Test
    public void testSamplePortfolioHasCategorizedCashflow() throws IOException
    {
        var sample = new java.io.File("../docs/Sample-Portfolio.xml");
        if (!sample.exists())
            sample = new java.io.File("docs/Sample-Portfolio.xml");

        var client = ClientFactory.load(sample, null, new NullProgressMonitor());
        var snapshot = CashflowCollector.collect(client, new TestCurrencyConverter());

        assertThat(totalFor(snapshot.expenses(), CashflowCategory.GROCERIES).getAmount() > 0, is(true));
        assertThat(totalFor(snapshot.expenses(), CashflowCategory.FUEL).getAmount() > 0, is(true));
        assertThat(totalFor(snapshot.expenses(), CashflowCategory.GYM).getAmount() > 0, is(true));
        assertThat(totalFor(snapshot.income(), CashflowCategory.SALARY).getAmount() > 0, is(true));
        assertThat(totalFor(snapshot.income(), CashflowCategory.RENT_RECEIVED).getAmount() > 0, is(true));
        assertThat(totalFor(snapshot.income(), CashflowCategory.DIVIDENDS).getAmount() > 0, is(true));
        assertThat(client.getAccounts().stream().flatMap(account -> account.getTransactions().stream())
                        .anyMatch(tx -> tx.getType() == AccountTransaction.Type.REMOVAL
                                        && CashflowCategory.GROCERIES.name().equals(tx.getCategory())),
                        is(true));
        assertThat(snapshot.net(), is(snapshot.totalIncome().subtract(snapshot.totalExpenses())));

        var report = CashflowCollector.collectMonthly(client, new TestCurrencyConverter(), 2025);
        var december2026 = (2026 - 2025) * 12 + Month.DECEMBER.getValue() - 1;
        if (december2026 < report.noOfMonths())
        {
            assertThat(report.totalExpenses().getValue(december2026) > 0, is(true));
            assertThat(report.totalIncome().getValue(december2026) > 0, is(true));
            assertThat(report.net().getValue(december2026), is(report.totalIncome().getValue(december2026)
                            - report.totalExpenses().getValue(december2026)));
        }
    }

    @Test
    public void testCategorySurvivesXmlSaveAndLoad() throws IOException
    {
        var client = sampleClient();
        var file = java.io.File.createTempFile("cashflow", ".xml");
        file.deleteOnExit();

        ClientFactory.save(client, file);
        var reloaded = ClientFactory.load(file, null, new NullProgressMonitor());

        var snapshot = CashflowCollector.collect(reloaded, new TestCurrencyConverter());
        assertThat(snapshot.totalExpenses(), is(Money.of(CurrencyUnit.EUR, 230_00)));
        assertThat(totalFor(snapshot.expenses(), CashflowCategory.GROCERIES), is(Money.of(CurrencyUnit.EUR, 130_00)));
        assertThat(reloaded.getAccounts().get(0).getTransactions().stream()
                        .filter(t -> t.getType() == AccountTransaction.Type.REMOVAL)
                        .anyMatch(t -> CashflowCategory.GROCERIES.name().equals(t.getCategory())), is(true));
    }

    private static Client sampleClient()
    {
        var client = new Client();
        var account = new Account();
        account.setCurrencyCode(CurrencyUnit.EUR);
        client.addAccount(account);

        account.addTransaction(expense(CashflowCategory.GROCERIES, 50_00, 2));
        account.addTransaction(expense(CashflowCategory.GROCERIES, 30_00, 3));
        account.addTransaction(expense(CashflowCategory.FUEL, 60_00, 4));
        account.addTransaction(expense(CashflowCategory.GYM, 40_00, 5));

        var salary = new AccountTransaction(LocalDateTime.of(2026, Month.JANUARY, 1, 9, 0), CurrencyUnit.EUR, 2_000_00,
                        null, AccountTransaction.Type.INCOME);
        salary.setCashflowCategory(CashflowCategory.SALARY);
        account.addTransaction(salary);

        account.addTransaction(new AccountTransaction(LocalDateTime.of(2026, Month.JANUARY, 6, 9, 0), CurrencyUnit.EUR,
                        150_00, null, AccountTransaction.Type.RENT));
        account.addTransaction(new AccountTransaction(LocalDateTime.of(2026, Month.JANUARY, 9, 9, 0), CurrencyUnit.EUR,
                        40_00, null, AccountTransaction.Type.DIVIDENDS));

        account.addTransaction(new AccountTransaction(LocalDateTime.of(2026, Month.JANUARY, 7, 9, 0), CurrencyUnit.EUR,
                        500_00, null, AccountTransaction.Type.DEPOSIT));
        account.addTransaction(new AccountTransaction(LocalDateTime.of(2026, Month.JANUARY, 8, 9, 0), CurrencyUnit.EUR,
                        20_00, null, AccountTransaction.Type.REMOVAL));

        account.addTransaction(removal(CashflowCategory.GROCERIES, 50_00, 2026, Month.FEBRUARY, 4));

        return client;
    }

    private static AccountTransaction expense(CashflowCategory category, long amount, int day)
    {
        var transaction = new AccountTransaction(LocalDateTime.of(2026, Month.JANUARY, day, 9, 0), CurrencyUnit.EUR,
                        amount, null, AccountTransaction.Type.EXPENSE);
        transaction.setCashflowCategory(category);
        return transaction;
    }

    private static AccountTransaction removal(CashflowCategory category, long amount, int year, Month month, int day)
    {
        var transaction = new AccountTransaction(LocalDateTime.of(year, month, day, 9, 0), CurrencyUnit.EUR, amount, null,
                        AccountTransaction.Type.REMOVAL);
        transaction.setCashflowCategory(category);
        return transaction;
    }

    private static Money totalFor(java.util.List<CashflowCollector.CategoryTotal> totals, CashflowCategory category)
    {
        return totals.stream().filter(total -> total.category() == category).findFirst().orElseThrow().total();
    }
}
