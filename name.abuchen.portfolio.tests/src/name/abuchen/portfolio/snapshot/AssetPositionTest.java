package name.abuchen.portfolio.snapshot;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.time.LocalDate;

import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.junit.TestCurrencyConverter;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class AssetPositionTest
{
    private static final LocalDate DATE = LocalDate.of(2025, 1, 10);

    @Test
    public void testValuationPerShare()
    {
        assertThat(getValuationPerShare(3, 12.34), is(Money.of(CurrencyUnit.EUR, Values.Amount.factorize(12.34))));
    }

    @Test
    public void testValuationPerShareOfLargePosition()
    {
        // common for currencies such as VND or IDR
        assertThat(getValuationPerShare(100, 9_500_000),
                        is(Money.of(CurrencyUnit.EUR, Values.Amount.factorize(9_500_000))));
    }

    @Test
    public void testValuationPerShareIsRoundedOnce()
    {
        // 1,358,024,684 / 11 = 123,456,789.45...
        assertThat(getValuationPerShare(11, 1_234_567.89454545), is(Money.of(CurrencyUnit.EUR, 1_234_567_89L)));
    }

    @Test
    public void testValuationPerShareOfAccountIsBalance()
    {
        var client = new Client();
        var account = new AccountBuilder() //
                        .deposit_("2025-01-02", Values.Amount.factorize(1234.56)) //
                        .addTo(client);

        var position = ClientSnapshot.create(client, new TestCurrencyConverter(), DATE).getPositionsByVehicle()
                        .get(account);

        assertThat(position.getValuationPerShare(),
                        is(Money.of(CurrencyUnit.EUR, Values.Amount.factorize(1234.56))));
    }

    private Money getValuationPerShare(long shares, double price)
    {
        var client = new Client();
        var security = new SecurityBuilder() //
                        .addPrice("2025-01-02", Values.Quote.factorize(price)) //
                        .addTo(client);
        new PortfolioBuilder() //
                        .inbound_delivery(security, "2025-01-02", Values.Share.factorize(shares),
                                        Values.Amount.factorize(100)) //
                        .addTo(client);

        return ClientSnapshot.create(client, new TestCurrencyConverter(), DATE).getPositionsByVehicle().get(security)
                        .getValuationPerShare();
    }
}
