package name.abuchen.portfolio.snapshot.security;

import static name.abuchen.portfolio.junit.PortfolioBuilder.amountOf;
import static name.abuchen.portfolio.junit.PortfolioBuilder.sharesOf;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.number.IsCloseTo.closeTo;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.MonetaryException;
import name.abuchen.portfolio.money.Money;

public class GainOnCostTest
{
    private static GainOnCost eur(double gain, double cost)
    {
        return new GainOnCost(Money.of(CurrencyUnit.EUR, amountOf(gain)), Money.of(CurrencyUnit.EUR, amountOf(cost)));
    }

    @Test
    public void testPercentOfSumIsNotTheAverage()
    {
        // +50% and -10%
        assertThat(eur(500, 1000).add(eur(-300, 3000)).percent(), closeTo(0.05, 1e-10));
    }

    @Test
    public void testPercentWithoutCost()
    {
        assertThat(eur(0, 0).percent(), is(0d));
        assertThat(eur(10, 0).percent(), is(Double.POSITIVE_INFINITY));
    }

    @Test
    public void testFraction()
    {
        assertThat(eur(-300, 3000).fraction(sharesOf(10), sharesOf(40)), is(eur(-75, 750)));
        assertThat(eur(-300, 3000).fraction(sharesOf(40), sharesOf(40)), is(eur(-300, 3000)));
    }

    @Test
    public void testFractionOfManyShares()
    {
        // amount * shares does not fit into a long
        assertThat(eur(40000, 20000).fraction(sharesOf(150000), sharesOf(200000)), is(eur(30000, 15000)));
    }

    @Test
    public void testDifferentCurrenciesAreRefused()
    {
        var usd = new GainOnCost(Money.of(CurrencyUnit.USD, 1), Money.of(CurrencyUnit.USD, 1));

        assertThrows(MonetaryException.class, () -> eur(1, 1).add(usd));
    }
}
