package name.abuchen.portfolio.snapshot;

public record Achievement(Id id, boolean unlocked, int current, int target)
{
    public enum Id
    {
        FIRST_DEPOSIT, //
        FIRST_PURCHASE, //
        FIRST_DIVIDEND, //
        FIRST_INTEREST, //
        FIRST_RENT, //
        INCOME_STREAM, //
        FIVE_HOLDINGS, //
        TEN_HOLDINGS, //
        TAX_AWARE, //
        WATCHLIST_STARTED, //
        TWO_ACCOUNTS, //
        ONE_YEAR_TRACKING
    }

    public int progressPercent()
    {
        if (target <= 0)
            return unlocked ? 100 : 0;
        return Math.min(100, (int) Math.round(current * 100.0 / target));
    }
}
