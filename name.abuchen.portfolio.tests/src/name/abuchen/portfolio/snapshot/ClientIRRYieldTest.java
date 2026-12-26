package name.abuchen.portfolio.snapshot;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.time.LocalDate;

import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.TestCurrencyConverter;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class ClientIRRYieldTest
{
    @Test
    public void testTotalLoss()
    {
        assertThat(getIRR(new AccountBuilder() //
                        .deposit_("2024-02-01", Values.Amount.factorize(500))
                        .fees____("2024-03-01", Values.Amount.factorize(500))), is(-1d));
    }

    @Test
    public void testNoTotalLossIfAssetsAreNegativeAtTheEnd()
    {
        // nothing was invested
        assertThat(Double.isFinite(getIRR(new AccountBuilder() //
                        .fees____("2024-03-01", Values.Amount.factorize(600)))), is(false));

        // more than the deposit is lost
        assertThat(Double.isFinite(getIRR(new AccountBuilder() //
                        .deposit_("2024-02-01", Values.Amount.factorize(500))
                        .fees____("2024-03-01", Values.Amount.factorize(600)))), is(false));
    }

    private double getIRR(AccountBuilder account)
    {
        var client = new Client();
        account.addTo(client);

        var converter = new TestCurrencyConverter();
        return ClientIRRYield.create(client, ClientSnapshot.create(client, converter, LocalDate.parse("2024-01-01")),
                        ClientSnapshot.create(client, converter, LocalDate.parse("2024-12-31"))).getIrr();
    }
}
