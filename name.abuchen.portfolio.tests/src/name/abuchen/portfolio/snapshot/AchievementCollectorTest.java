package name.abuchen.portfolio.snapshot;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

import java.time.LocalDateTime;
import java.time.Month;

import org.junit.Test;

import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.snapshot.Achievement.Id;

@SuppressWarnings("nls")
public class AchievementCollectorTest
{
    @Test
    public void testEmptyClientHasNoUnlockedAchievements()
    {
        var achievements = AchievementCollector.collect(new Client());
        assertThat(achievements.stream().anyMatch(Achievement::unlocked), is(false));
    }

    @Test
    public void testRentAndDepositUnlockIncomeAchievements()
    {
        Client client = new Client();
        Account account = new Account();
        client.addAccount(account);

        account.addTransaction(new AccountTransaction(LocalDateTime.of(2024, Month.JANUARY, 2, 0, 0), CurrencyUnit.EUR,
                        100_00, null, AccountTransaction.Type.DEPOSIT));
        account.addTransaction(new AccountTransaction(LocalDateTime.of(2024, Month.FEBRUARY, 1, 0, 0), CurrencyUnit.EUR,
                        50_00, null, AccountTransaction.Type.RENT));

        var achievements = AchievementCollector.collect(client);

        assertThat(unlocked(achievements, Id.FIRST_DEPOSIT), is(true));
        assertThat(unlocked(achievements, Id.FIRST_RENT), is(true));
        assertThat(unlocked(achievements, Id.FIRST_DIVIDEND), is(false));
        assertThat(unlocked(achievements, Id.INCOME_STREAM), is(false));
    }

    @Test
    public void testFivePurchasesUnlockHoldingsAchievement()
    {
        Client client = new Client();
        Portfolio portfolio = new Portfolio();
        client.addPortfolio(portfolio);

        for (int i = 0; i < 5; i++)
        {
            Security security = new Security("Security " + i, CurrencyUnit.EUR);
            client.addSecurity(security);
            portfolio.addTransaction(new PortfolioTransaction(LocalDateTime.of(2024, Month.MARCH, 1 + i, 0, 0),
                            CurrencyUnit.EUR, 10_00, security, 1_00000000L, PortfolioTransaction.Type.BUY, 0, 0));
        }

        var achievements = AchievementCollector.collect(client);
        assertThat(unlocked(achievements, Id.FIRST_PURCHASE), is(true));
        assertThat(unlocked(achievements, Id.FIVE_HOLDINGS), is(true));
        assertThat(unlocked(achievements, Id.TEN_HOLDINGS), is(false));
    }

    private static boolean unlocked(java.util.List<Achievement> achievements, Id id)
    {
        return achievements.stream().filter(a -> a.id() == id).findFirst().orElseThrow().unlocked();
    }
}
