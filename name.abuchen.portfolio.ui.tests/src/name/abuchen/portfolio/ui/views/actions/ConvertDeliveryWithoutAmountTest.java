package name.abuchen.portfolio.ui.views.actions;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertThrows;

import java.util.List;

import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.PortfolioTransaction.Type;
import name.abuchen.portfolio.model.TransactionPair;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class ConvertDeliveryWithoutAmountTest
{
    private static final long SHARES = Values.Share.factorize(10);
    private static final long AMOUNT = Values.Amount.factorize(100);

    private Client client;
    private Portfolio portfolio;

    @Before
    public void setup()
    {
        client = new Client();
        var security = new SecurityBuilder().addTo(client);
        portfolio = new PortfolioBuilder(new AccountBuilder().addTo(client)) //
                        .outbound_delivery(security, "2024-01-02", SHARES, AMOUNT, 0, 0) //
                        .outbound_delivery(security, "2024-01-03", SHARES, 0, 0, 0) //
                        .addTo(client);
    }

    @Test
    public void writeOffCannotBecomeInboundDelivery()
    {
        var action = new RevertDeliveryAction(client, pair(1));

        assertThrows(IllegalArgumentException.class, action::run);
        assertThat(pair(1).getTransaction().getType(), is(Type.DELIVERY_OUTBOUND));

        new RevertDeliveryAction(client, pair(0)).run();
        assertThat(pair(0).getTransaction().getType(), is(Type.DELIVERY_INBOUND));
        assertThat(pair(0).getTransaction().getAmount(), is(AMOUNT));
    }

    @Test
    public void writeOffCannotBecomeSale()
    {
        // no transaction is converted if one of them is not valid
        var action = new ConvertDeliveryToBuySellAction(client, List.of(pair(0), pair(1)));

        assertThrows(IllegalArgumentException.class, action::run);
        assertThat(portfolio.getTransactions().stream().map(PortfolioTransaction::getType).toList(),
                        is(List.of(Type.DELIVERY_OUTBOUND, Type.DELIVERY_OUTBOUND)));
    }

    @Test
    public void noDeliveryIsConvertedIfOneCurrencyDoesNotMatch()
    {
        portfolio.getTransactions().get(1).setMonetaryAmount(Money.of(CurrencyUnit.USD, AMOUNT));
        var action = new ConvertDeliveryToBuySellAction(client, List.of(pair(0), pair(1)));

        assertThrows(IllegalArgumentException.class, action::run);
        assertThat(portfolio.getTransactions().stream().map(PortfolioTransaction::getType).toList(),
                        is(List.of(Type.DELIVERY_OUTBOUND, Type.DELIVERY_OUTBOUND)));
    }

    private TransactionPair<PortfolioTransaction> pair(int index)
    {
        return new TransactionPair<>(portfolio, portfolio.getTransactions().get(index));
    }
}
