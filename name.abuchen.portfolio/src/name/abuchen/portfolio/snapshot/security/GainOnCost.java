package name.abuchen.portfolio.snapshot.security;

import name.abuchen.portfolio.money.Money;

/**
 * A gain (or loss) together with the cost it relates to. In contrast to the
 * percentage itself, the two amounts can be split and added up, which is needed
 * to calculate the percentage of a group of securities.
 */
public record GainOnCost(Money gain, Money cost)
{
    /**
     * @throws name.abuchen.portfolio.money.MonetaryException
     *             if the currencies differ
     */
    public GainOnCost add(GainOnCost other)
    {
        return new GainOnCost(gain.add(other.gain), cost.add(other.cost));
    }

    /**
     * Returns the part that belongs to the given number of shares.
     */
    public GainOnCost fraction(long shares, long totalShares)
    {
        if (shares == totalShares)
            return this;

        // multiply as double because amount * shares can exceed the long range
        return new GainOnCost(
                        Money.of(gain.getCurrencyCode(),
                                        Math.round((double) gain.getAmount() * shares / totalShares)),
                        Money.of(cost.getCurrencyCode(),
                                        Math.round((double) cost.getAmount() * shares / totalShares)));
    }

    /**
     * Returns the gain relative to the cost, e.g. 0.1 for 10%. The result is
     * infinite if there is a gain without any cost.
     */
    public double percent()
    {
        if (gain.isZero() && cost.isZero())
            return 0d;

        return gain.getAmount() / (double) cost.getAmount();
    }
}
