package name.abuchen.portfolio.ui.util.viewers;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertThrows;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction.Type;
import name.abuchen.portfolio.model.TransactionPair;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class TransactionTypeEditingSupportTest
{
    private static final long SHARES = Values.Share.factorize(10);
    private static final long AMOUNT = Values.Amount.factorize(100);
    private static final long FEES = Values.Amount.factorize(50);

    private final Client client = new Client();

    @Test
    public void inboundDeliveryIsConvertedToSale() throws Exception
    {
        var portfolio = inbound(AMOUNT, 0);

        changeType(portfolio, Type.SELL);

        assertThat(portfolio.getTransactions().get(0).getType(), is(Type.SELL));
        assertThat(portfolio.getTransactions().get(0).getAmount(), is(AMOUNT));
    }

    @Test
    public void inboundDeliveryWithoutAmountIsKept()
    {
        assertUnchangedAfter(inbound(0, 0), Type.SELL);
    }

    @Test
    public void inboundDeliveryWithoutProceedsIsKept()
    {
        // the gross value of 50 equals the fees
        assertUnchangedAfter(inbound(AMOUNT, FEES), Type.SELL);
    }

    @Test
    public void inboundDeliveryWithNegativeProceedsIsKept()
    {
        // the gross value of 40 is less than the fees
        assertUnchangedAfter(inbound(AMOUNT, Values.Amount.factorize(60)), Type.DELIVERY_OUTBOUND);
        assertUnchangedAfter(inbound(AMOUNT, Values.Amount.factorize(60)), Type.SELL);
    }

    @Test
    public void purchaseWithoutProceedsCannotBecomeSale() throws Exception
    {
        var portfolio = purchase(FEES);
        assertUnchangedAfter(portfolio, Type.SELL);

        // the type can also be changed in the list of account transactions
        var account = portfolio.getReferenceAccount();
        var pair = new TransactionPair<>(account, account.getTransactions().get(0));
        assertThrows(IllegalArgumentException.class, () -> new TransactionTypeEditingSupport(client).changeType(pair,
                        AccountTransaction.Type.BUY, AccountTransaction.Type.SELL));
        assertThat(portfolio.getTransactions().get(0).getType(), is(Type.BUY));

        changeType(portfolio, Type.DELIVERY_OUTBOUND);
        assertThat(portfolio.getTransactions().get(0).getType(), is(Type.DELIVERY_OUTBOUND));
        assertThat(portfolio.getTransactions().get(0).getAmount(), is(0L));
    }

    @Test
    public void purchaseWithNegativeProceedsIsKept()
    {
        assertUnchangedAfter(purchase(Values.Amount.factorize(60)), Type.SELL);
        assertUnchangedAfter(purchase(Values.Amount.factorize(60)), Type.DELIVERY_OUTBOUND);
    }

    @Test
    public void purchaseIsConvertedToSale() throws Exception
    {
        var portfolio = purchase(Values.Amount.factorize(10));

        changeType(portfolio, Type.SELL);

        assertThat(portfolio.getTransactions().get(0).getType(), is(Type.SELL));
        assertThat(portfolio.getTransactions().get(0).getAmount(), is(Values.Amount.factorize(80)));
    }

    @Test
    public void outboundDeliveryWithoutAmountIsKept()
    {
        assertUnchangedAfter(outbound(0), Type.DELIVERY_INBOUND);
        assertUnchangedAfter(outbound(0), Type.BUY);
    }

    @Test
    public void deliveryInOtherCurrencyIsKept()
    {
        var inbound = inbound(AMOUNT, 0);
        inbound.getTransactions().get(0).setMonetaryAmount(Money.of(CurrencyUnit.USD, AMOUNT));
        assertUnchangedAfter(inbound, Type.SELL);

        var outbound = outbound(AMOUNT);
        outbound.getTransactions().get(0).setMonetaryAmount(Money.of(CurrencyUnit.USD, AMOUNT));
        assertUnchangedAfter(outbound, Type.BUY);
    }

    private Portfolio inbound(long amount, long fees)
    {
        return new PortfolioBuilder(new AccountBuilder().addTo(client)) //
                        .inbound_delivery(new SecurityBuilder().addTo(client), "2024-01-02", SHARES, amount, fees, 0) //
                        .addTo(client);
    }

    private Portfolio purchase(long fees)
    {
        return new PortfolioBuilder(new AccountBuilder().addTo(client)) //
                        .buy(new SecurityBuilder().addTo(client), "2024-01-02", SHARES, AMOUNT, fees, 0) //
                        .addTo(client);
    }

    private Portfolio outbound(long amount)
    {
        return new PortfolioBuilder(new AccountBuilder().addTo(client)) //
                        .outbound_delivery(new SecurityBuilder().addTo(client), "2024-01-02", SHARES, amount, 0, 0) //
                        .addTo(client);
    }

    private void changeType(Portfolio portfolio, Type newType) throws ReflectiveOperationException
    {
        var tx = portfolio.getTransactions().get(0);
        new TransactionTypeEditingSupport(client).changeType(new TransactionPair<>(portfolio, tx), tx.getType(),
                        newType);
    }

    private void assertUnchangedAfter(Portfolio portfolio, Type newType)
    {
        var tx = portfolio.getTransactions().get(0);
        var type = tx.getType();
        var amount = tx.getMonetaryAmount();
        var updatedAt = Instant.parse("2024-01-02T10:00:00Z");
        tx.setUpdatedAt(updatedAt);

        var isDirty = new AtomicBoolean();
        client.addPropertyChangeListener(e -> isDirty.set(true));

        assertThrows(IllegalArgumentException.class, () -> changeType(portfolio, newType));

        assertThat(portfolio.getTransactions().size(), is(1));
        assertThat(tx.getType(), is(type));
        assertThat(tx.getMonetaryAmount(), is(amount));
        assertThat(tx.getUpdatedAt(), is(updatedAt));
        assertThat(isDirty.get(), is(false));
    }
}
