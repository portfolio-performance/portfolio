package name.abuchen.portfolio.model;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Locale;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.junit.TestCurrencyConverter;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class LimitPriceRelativeResolverTest
{
    private static final LimitPriceRelative SMALLER_50_PERCENT = new LimitPriceRelative(
                    LimitPrice.RelationalOperator.SMALLER, 5000);

    private static Locale defaultLocale = Locale.getDefault();

    @Before
    public void setupLocale()
    {
        defaultLocale = Locale.getDefault();
        Locale.setDefault(Locale.GERMANY);
    }

    @After
    public void resetLocale()
    {
        Locale.setDefault(defaultLocale);
    }

    @Test
    public void testAbsoluteLimitPriceResolvesToItself()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);

        var limit = new LimitPrice(LimitPrice.RelationalOperator.SMALLER, Values.Quote.factorize(123.45));
        var resolver = new LimitPriceRelativeResolver(client, new TestCurrencyConverter());

        assertThat(resolver.resolve(limit, security).orElseThrow(), is(limit));
    }

    @Test
    public void testRelativeLimitPriceResolvesAgainstFifoCostAndPreservesLabel()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);

        new PortfolioBuilder()
                        .buy(security, "2015-01-01", Values.Share.factorize(1), Values.Amount.factorize(100))
                        .addTo(client);

        var resolver = new LimitPriceRelativeResolver(client, new TestCurrencyConverter());
        var resolved = resolver.resolve(SMALLER_50_PERCENT, security).orElseThrow();

        // one share bought for 100 EUR; 50% of the FIFO cost per share is 50 EUR
        assertThat(resolved.getValue(), is(Values.Quote.factorize(50)));
        assertThat(resolved.getRelationalOperator(), is(LimitPrice.RelationalOperator.SMALLER));
        assertThat(resolved.toString(), is("< 50%"));

        var belowLimit = new SecurityPrice(LocalDate.of(2020, 1, 1), Values.Quote.factorize(40));
        var aboveLimit = new SecurityPrice(LocalDate.of(2020, 1, 1), Values.Quote.factorize(60));
        assertThat(resolved.isExceeded(belowLimit), is(true));
        assertThat(resolved.isExceeded(aboveLimit), is(false));

        var settings = new LimitPriceSettings(new TypedMap());
        settings.setShowAbsoluteDiff(true);
        settings.setShowRelativeDiff(true);
        assertThat(settings.getFullLabel(resolved, aboveLimit), is("< 50% (-10 / -16,7%)"));
    }

    @Test
    public void testRelativeLimitPriceUsesFifoNotMovingAverage()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);

        new PortfolioBuilder()
                        .buy(security, "2015-01-01", Values.Share.factorize(1), Values.Amount.factorize(100))
                        .buy(security, "2015-01-02", Values.Share.factorize(1), Values.Amount.factorize(120))
                        .sell(security, "2015-01-03", Values.Share.factorize(1), Values.Amount.factorize(130))
                        .addTo(client);

        var resolver = new LimitPriceRelativeResolver(client, new TestCurrencyConverter());

        // FIFO sells the 100 share first, leaving 120 (moving average would be 110)
        assertThat(resolver.resolve(SMALLER_50_PERCENT, security).orElseThrow().getValue(),
                        is(Values.Quote.factorize(60)));
    }

    @Test
    public void testRelativeLimitPriceResolvesInSecurityCurrency()
    {
        var client = new Client();
        var security = new SecurityBuilder(CurrencyUnit.USD).addTo(client);
        var portfolio = new PortfolioBuilder(new Account()).addTo(client);

        var tx = new PortfolioTransaction();
        tx.setType(PortfolioTransaction.Type.BUY);
        tx.setSecurity(security);
        tx.setDateTime(LocalDateTime.parse("2015-01-01T00:00"));
        tx.setMonetaryAmount(Money.of(CurrencyUnit.USD, Values.Amount.factorize(100)));
        tx.setShares(Values.Share.factorize(1));
        portfolio.addTransaction(tx);

        var resolver = new LimitPriceRelativeResolver(client, new TestCurrencyConverter());

        assertThat(resolver.resolve(SMALLER_50_PERCENT, security).orElseThrow().getValue(),
                        is(Values.Quote.factorize(50)));
    }

    @Test
    public void testIndexWithoutCurrencyResolvesToEmpty()
    {
        var client = new Client();
        var index = new Security("Some Index", null);

        var resolver = new LimitPriceRelativeResolver(client, new TestCurrencyConverter());

        assertThat(resolver.resolve(SMALLER_50_PERCENT, index).isPresent(), is(false));
    }

    @Test
    public void testSecurityNotHeldResolvesToEmpty()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);

        new PortfolioBuilder()
                        .buy(security, "2015-01-01", Values.Share.factorize(1), Values.Amount.factorize(100))
                        .sell(security, "2015-01-02", Values.Share.factorize(1), Values.Amount.factorize(130))
                        .addTo(client);

        var resolver = new LimitPriceRelativeResolver(client, new TestCurrencyConverter());

        assertThat(resolver.resolve(SMALLER_50_PERCENT, security).isPresent(), is(false));
    }

    @Test
    public void testOverflowResolvesToEmpty()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);

        // 1e-8 shares bought for 10,000,000 EUR => cost per share ~ 10^23 in quote scale
        new PortfolioBuilder()
                        .buy(security, "2015-01-01", 1L, Values.Amount.factorize(10_000_000))
                        .addTo(client);

        var hugePercent = new LimitPriceRelative(LimitPrice.RelationalOperator.GREATER, Long.MAX_VALUE);
        var resolver = new LimitPriceRelativeResolver(client, new TestCurrencyConverter());

        assertThat(resolver.resolve(hugePercent, security).isPresent(), is(false));
    }
}
