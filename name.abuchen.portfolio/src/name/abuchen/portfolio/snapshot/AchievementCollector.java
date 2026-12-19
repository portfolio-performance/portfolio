package name.abuchen.portfolio.snapshot;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.snapshot.Achievement.Id;

public final class AchievementCollector
{
    private AchievementCollector()
    {
    }

    public static List<Achievement> collect(Client client)
    {
        var deposits = countAccountType(client, AccountTransaction.Type.DEPOSIT);
        var dividends = countAccountType(client, AccountTransaction.Type.DIVIDENDS);
        var interest = countAccountType(client, AccountTransaction.Type.INTEREST);
        var rent = countAccountType(client, AccountTransaction.Type.RENT);
        var taxes = countAccountType(client, AccountTransaction.Type.TAXES);
        var purchases = countPortfolioType(client, PortfolioTransaction.Type.BUY);
        var holdings = countHoldings(client);
        var accounts = client.getAccounts().size();
        var watchlists = client.getWatchlists().size();
        var trackingDays = trackingDays(client);
        var incomeTypes = (dividends > 0 ? 1 : 0) + (interest > 0 ? 1 : 0) + (rent > 0 ? 1 : 0);

        var achievements = new ArrayList<Achievement>();
        achievements.add(progress(Id.FIRST_DEPOSIT, deposits, 1));
        achievements.add(progress(Id.FIRST_PURCHASE, purchases, 1));
        achievements.add(progress(Id.FIRST_DIVIDEND, dividends, 1));
        achievements.add(progress(Id.FIRST_INTEREST, interest, 1));
        achievements.add(progress(Id.FIRST_RENT, rent, 1));
        achievements.add(progress(Id.INCOME_STREAM, incomeTypes, 2));
        achievements.add(progress(Id.FIVE_HOLDINGS, holdings, 5));
        achievements.add(progress(Id.TEN_HOLDINGS, holdings, 10));
        achievements.add(progress(Id.TAX_AWARE, taxes, 1));
        achievements.add(progress(Id.WATCHLIST_STARTED, watchlists, 1));
        achievements.add(progress(Id.TWO_ACCOUNTS, accounts, 2));
        achievements.add(progress(Id.ONE_YEAR_TRACKING, trackingDays, 365));
        return achievements;
    }

    private static Achievement progress(Id id, int current, int target)
    {
        return new Achievement(id, current >= target, Math.min(current, target), target);
    }

    private static int countAccountType(Client client, AccountTransaction.Type type)
    {
        var count = 0;
        for (Account account : client.getAccounts())
        {
            for (AccountTransaction tx : account.getTransactions())
            {
                if (tx.getType() == type)
                    count++;
            }
        }
        return count;
    }

    private static int countPortfolioType(Client client, PortfolioTransaction.Type type)
    {
        var count = 0;
        for (Portfolio portfolio : client.getPortfolios())
        {
            for (PortfolioTransaction tx : portfolio.getTransactions())
            {
                if (tx.getType() == type)
                    count++;
            }
        }
        return count;
    }

    private static int countHoldings(Client client)
    {
        Set<Security> securities = new HashSet<>();
        var buyTypes = EnumSet.of(PortfolioTransaction.Type.BUY, PortfolioTransaction.Type.DELIVERY_INBOUND,
                        PortfolioTransaction.Type.TRANSFER_IN);
        for (Portfolio portfolio : client.getPortfolios())
        {
            for (PortfolioTransaction tx : portfolio.getTransactions())
            {
                if (buyTypes.contains(tx.getType()) && tx.getSecurity() != null)
                    securities.add(tx.getSecurity());
            }
        }
        return securities.size();
    }

    private static int trackingDays(Client client)
    {
        LocalDate first = null;
        LocalDate last = null;

        for (Account account : client.getAccounts())
        {
            for (AccountTransaction tx : account.getTransactions())
            {
                var date = tx.getDateTime().toLocalDate();
                first = first == null || date.isBefore(first) ? date : first;
                last = last == null || date.isAfter(last) ? date : last;
            }
        }

        for (Portfolio portfolio : client.getPortfolios())
        {
            for (PortfolioTransaction tx : portfolio.getTransactions())
            {
                var date = tx.getDateTime().toLocalDate();
                first = first == null || date.isBefore(first) ? date : first;
                last = last == null || date.isAfter(last) ? date : last;
            }
        }

        if (first == null || last == null)
            return 0;

        return (int) ChronoUnit.DAYS.between(first, last);
    }
}
