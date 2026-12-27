package name.abuchen.portfolio.rest.internal;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.sameInstance;
import static org.junit.Assert.assertThrows;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.InvestmentPlan;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class TransactionsHandlerTest
{
    private final Client client = new Client();
    private final Account cash = new AccountBuilder("EUR").addTo(client);
    private final Portfolio portfolio = new PortfolioBuilder(cash).addTo(client);
    private final Security security = new SecurityBuilder("EUR").addTo(client);

    private static JsonObject money(Number value, String currency)
    {
        var money = new JsonObject();
        money.addProperty("value", value);
        money.addProperty("currency", currency);
        return money;
    }

    private static JsonObject body(String type)
    {
        var body = new JsonObject();
        body.addProperty("type", type);
        body.addProperty("date", "2026-03-16");
        body.add("amount", money(100, "EUR"));
        return body;
    }

    private JsonObject buy()
    {
        var body = body("buy");
        body.addProperty("account", cash.getUUID());
        body.addProperty("portfolio", portfolio.getUUID());
        body.addProperty("security", security.getUUID());
        body.addProperty("shares", 2);
        return body;
    }

    private JsonObject transfer(Account target)
    {
        var body = body("transfer");
        body.addProperty("fromAccount", cash.getUUID());
        body.addProperty("toAccount", target.getUUID());
        return body;
    }

    @Test
    public void testAllCashTypesAndSignedValues()
    {
        for (var type : List.of("deposit", "removal", "interest", "interest-charge", "fees", "fees-refund",
                        "taxes", "tax-refund", "dividends"))
        {
            var body = body(type);
            body.addProperty("account", cash.getUUID());
            if ("dividends".equals(type))
                body.addProperty("security", security.getUUID());

            var result = TransactionsHandler.create(client, body);
            var expected = List.of("removal", "interest-charge", "fees", "taxes").contains(type) ? -100 : 100;
            assertThat(result.typeName(), is(type));
            assertThat(result.entity().getAsJsonObject().getAsJsonObject("value").get("value").getAsInt(), is(expected));
        }
        assertThat(cash.getTransactions().size(), is(9));
    }

    @Test
    public void testDividendWithExDateAndForeignGross()
    {
        var body = body("dividends");
        body.addProperty("account", cash.getUUID());
        body.addProperty("security", new SecurityBuilder("USD").addTo(client).getUUID());
        body.addProperty("exDate", "2026-03-12");
        body.addProperty("shares", new BigDecimal("1.125"));
        body.add("taxes", money(8, "EUR"));
        body.add("grossAmount", money(108, "EUR"));
        body.addProperty("exchangeRate", new BigDecimal("0.9"));
        body.add("forexGrossAmount", money(120, "USD"));

        var result = TransactionsHandler.create(client, body).entity().getAsJsonObject();
        assertThat(result.get("exDate").getAsString(), is("2026-03-12T00:00"));
        assertThat(result.getAsJsonObject("forexGrossAmount").get("value").getAsInt(), is(120));
        assertThat(cash.getTransactions().getFirst().getGrossValueAmount(), is(10800L));
        assertThat(cash.getTransactions().getFirst().getShares(), is(Values.Share.factorize(1.125)));
    }

    @Test
    public void testPreparedTradeIsDetachedAndCanBeUndone()
    {
        var body = buy();
        body.addProperty("source", "test.pdf");
        body.add("fees", money(2, "EUR"));
        body.add("grossAmount", money(98, "EUR"));
        var prepared = TransactionsHandler.prepare(client, body);
        assertThat(client.getAllTransactions().isEmpty(), is(true));
        prepared.insert();
        assertThat(TransactionsHandler.pairs(client, null).size(), is(1));
        assertThat(TransactionsHandler.pairs(client, portfolio.getUUID()).size(), is(1));

        var accountLeg = TransactionsHandler.list(client, cash.getUUID()).getAsJsonObject().getAsJsonArray("items")
                        .get(0).getAsJsonObject();
        assertThat(accountLeg.get("counterUuid").getAsString(), is(prepared.result().uuid()));
        assertThat(accountLeg.get("source").getAsString(), is("test.pdf"));
        assertThat(accountLeg.getAsJsonObject("value").get("value").getAsInt(), is(-100));
        assertThat(portfolio.getTransactions().getFirst().getGrossValueAmount(), is(9800L));

        prepared.undo();
        assertThat(cash.getTransactions().isEmpty(), is(true));
        assertThat(portfolio.getTransactions().isEmpty(), is(true));
    }

    @Test
    public void testFailedSecondLegRollsBackCashMovement()
    {
        var failing = new Portfolio()
        {
            @Override
            public void addTransaction(PortfolioTransaction transaction)
            {
                throw new IllegalStateException("Insertion failed");
            }
        };
        failing.setReferenceAccount(cash);
        client.addPortfolio(failing);
        var body = buy();
        body.addProperty("portfolio", failing.getUUID());
        assertThrows(IllegalStateException.class, () -> TransactionsHandler.create(client, body));
        assertThat(cash.getTransactions().isEmpty(), is(true));
        assertThat(failing.getTransactions().isEmpty(), is(true));
    }

    @Test
    public void testDuplicatePrimaryAndHiddenUuid()
    {
        var body = buy();
        var id = UUID.randomUUID().toString();
        body.addProperty("uuid", id);
        assertThat(TransactionsHandler.create(client, body).uuid(), is(id));
        for (var uuid : List.of(id, cash.getTransactions().getFirst().getUUID()))
        {
            body.addProperty("uuid", uuid.toUpperCase(java.util.Locale.ROOT));
            var error = assertThrows(ApiException.class, () -> TransactionsHandler.create(client, body));
            assertThat(error.getStatus(), is(409));
            assertThat(error.getType(), is("duplicate-uuid"));
        }
        assertThat(cash.getTransactions().size(), is(1));
        assertThat(portfolio.getTransactions().size(), is(1));
    }

    @Test
    public void testCorrectionViaCashLegRetainsBothIdentitiesAndPlan()
    {
        var body = buy();
        body.addProperty("source", "old.pdf");
        body.add("fees", money(1, "EUR"));
        var id = TransactionsHandler.create(client, body).uuid();
        var original = portfolio.getTransactions().getFirst();
        var counter = cash.getTransactions().getFirst();
        var plan = new InvestmentPlan("Test");
        plan.getTransactions().add(original);
        client.addPlan(plan);

        var destination = new AccountBuilder("EUR").addTo(client);
        var replacement = buy();
        replacement.addProperty("uuid", counter.getUUID());
        replacement.addProperty("account", destination.getUUID());
        replacement.add("amount", money(160, "EUR"));
        replacement.addProperty("note", "corrected");
        var result = TransactionsHandler.replace(client, counter.getUUID(), replacement).getAsJsonObject();

        assertThat(result.get("uuid").getAsString(), is(counter.getUUID()));
        assertThat(result.get("counterUuid").getAsString(), is(id));
        assertThat(result.has("source"), is(false));
        assertThat(cash.getTransactions().isEmpty(), is(true));
        assertThat(destination.getTransactions().getFirst(), sameInstance(counter));
        assertThat(original.getCrossEntry().getCrossOwner(original), is(destination));
        assertThat(portfolio.getTransactions().getFirst(), sameInstance(original));
        assertThat(plan.getTransactions().getFirst(), sameInstance(original));
        assertThat(original.getGrossValueAmount(), is(16000L));
        assertThat(counter.getAmount(), is(16000L));
        assertThat(original.getNote(), is("corrected"));

        TransactionsHandler.delete(client, counter.getUUID());
        assertThat(destination.getTransactions().isEmpty(), is(true));
        assertThat(portfolio.getTransactions().isEmpty(), is(true));
        assertThat(plan.getTransactions().isEmpty(), is(true));
    }

    @Test
    public void testInvalidChangesDoNotTouchEitherLeg()
    {
        var id = TransactionsHandler.create(client, buy()).uuid();
        var before = TransactionsHandler.list(client);
        var dirty = new AtomicInteger();
        client.addPropertyChangeListener("dirty", event -> dirty.incrementAndGet());
        var changedType = buy();
        changedType.addProperty("type", "sell");
        var changedId = buy();
        changedId.addProperty("uuid", UUID.randomUUID().toString());
        var invalidGross = buy();
        invalidGross.add("grossAmount", money(12, "EUR"));
        var invalidAccount = buy();
        invalidAccount.addProperty("account", "missing");
        for (var body : List.of(changedType, changedId, invalidGross, invalidAccount))
        {
            var error = assertThrows(ApiException.class, () -> TransactionsHandler.replace(client, id, body));
            assertThat(error.getStatus(), is(422));
            assertThat(TransactionsHandler.list(client), is(before));
        }
        assertThat(dirty.get(), is(0));
    }

    @Test
    public void testSalePreventsRemovingTheOriginalPosition()
    {
        var id = TransactionsHandler.create(client, buy()).uuid();
        var sale = buy();
        sale.addProperty("date", "2026-03-17");
        sale.addProperty("type", "sell");
        TransactionsHandler.create(client, sale);
        var replacement = buy();
        replacement.addProperty("shares", 1);

        assertThrows(ApiException.class, () -> TransactionsHandler.replace(client, id, replacement));
        assertThrows(ApiException.class, () -> TransactionsHandler.delete(client, id));
        assertThat(portfolio.getTransactions().getFirst().getShares(), is(Values.Share.factorize(2)));
        assertThat(cash.getTransactions().size(), is(2));
    }

    @Test
    public void testTransferReconcilesBothCurrenciesAndSupportsReversalOfDirection()
    {
        var usd = new AccountBuilder("USD").addTo(client);
        var body = transfer(usd);
        assertThrows(ApiException.class, () -> TransactionsHandler.create(client, body));
        body.add("toAmount", money(125, "USD"));
        var id = TransactionsHandler.create(client, body).uuid();
        var outgoing = cash.getTransactions().getFirst();
        var incoming = usd.getTransactions().getFirst();
        var unit = outgoing.getUnit(Transaction.Unit.Type.GROSS_VALUE).orElseThrow();
        assertThat(unit.getForex().getAmount(), is(12500L));
        assertThat(unit.getExchangeRate().doubleValue(), is(0.8));

        body.addProperty("fromAccount", usd.getUUID());
        body.addProperty("toAccount", cash.getUUID());
        body.add("amount", money(125, "USD"));
        body.add("toAmount", money(100, "EUR"));
        TransactionsHandler.replace(client, id, body);
        assertThat(usd.getTransactions().getFirst(), sameInstance(outgoing));
        assertThat(cash.getTransactions().getFirst(), sameInstance(incoming));
        assertThat(incoming.getCurrencyCode(), is("EUR"));
        assertThat(incoming.getAmount(), is(10000L));
        assertThat(outgoing.getCrossEntry().getCrossOwner(outgoing), is(cash));
    }

    @Test
    public void testDeliveryAndSecurityTransfer()
    {
        var target = new PortfolioBuilder(cash).addTo(client);
        var in = body("delivery-inbound");
        in.addProperty("security", security.getUUID());
        in.addProperty("portfolio", portfolio.getUUID());
        in.addProperty("shares", 5);
        TransactionsHandler.create(client, in);

        var transfer = body("security-transfer");
        transfer.addProperty("security", security.getUUID());
        transfer.addProperty("fromPortfolio", portfolio.getUUID());
        transfer.addProperty("toPortfolio", target.getUUID());
        transfer.addProperty("shares", 2);
        var id = TransactionsHandler.create(client, transfer).uuid();

        var out = in.deepCopy();
        out.addProperty("type", "delivery-outbound");
        out.addProperty("portfolio", target.getUUID());
        out.addProperty("shares", 2);
        out.add("amount", money(0, "EUR"));
        TransactionsHandler.create(client, out);

        assertThrows(ApiException.class, () -> TransactionsHandler.delete(client, id));
        assertThat(TransactionsHandler.pairs(client, null).size(), is(3));
        assertThat(TransactionsHandler.pairs(client, target.getUUID()).size(), is(2));
        assertThat(cash.getTransactions().isEmpty(), is(true));
    }

    @Test
    public void testExplicitNullUnknownFieldsAndInvalidMoneyAreRejected()
    {
        for (var field : List.of("security", "shares", "date", "portfolio", "account", "amount"))
        {
            var body = buy();
            body.add(field, JsonNull.INSTANCE);
            assertThrows(ApiException.class, () -> TransactionsHandler.create(client, body));
        }
        for (var amount : List.of("-10", "0.001", "1E+100000", "92233720368547758.08"))
        {
            var body = buy();
            body.add("amount", money(new BigDecimal(amount), "EUR"));
            assertThrows(ApiException.class, () -> TransactionsHandler.create(client, body));
        }
        var invalid = buy();
        invalid.addProperty("source", true);
        invalid.addProperty("other", "x");
        invalid.addProperty("date", "2026-02-29");
        invalid.getAsJsonObject("amount").addProperty("curreny", "EUR");
        var error = assertThrows(ApiException.class, () -> TransactionsHandler.create(client, invalid));
        assertThat(error.getErrors().size(), is(4));
        assertThat(cash.getTransactions().isEmpty(), is(true));
        assertThat(portfolio.getTransactions().isEmpty(), is(true));
    }

    @Test
    public void testRefusedMoveRestoresBothOwners()
    {
        var before = TransactionsHandler.create(client, buy());
        var destination = new AccountBuilder("EUR").addTo(client);
        var failing = new Portfolio()
        {
            @Override
            public void addTransaction(PortfolioTransaction transaction)
            {
                super.addTransaction(transaction);
                throw new IllegalStateException("Insertion failed");
            }
        };
        failing.setReferenceAccount(destination);
        client.addPortfolio(failing);
        var replacement = buy();
        replacement.addProperty("account", destination.getUUID());
        replacement.addProperty("portfolio", failing.getUUID());
        replacement.add("amount", money(124, "EUR"));
        assertThrows(IllegalStateException.class, () -> TransactionsHandler.replace(client, before.uuid(), replacement));
        assertThat(TransactionService.get(client, before.uuid()), is(before.entity()));
        assertThat(cash.getTransactions().size(), is(1));
        assertThat(portfolio.getTransactions().size(), is(1));
        assertThat(destination.getTransactions().isEmpty(), is(true));
        assertThat(failing.getTransactions().isEmpty(), is(true));
    }

    @Test
    public void testOnlyDividendExDatesCanBeStored()
    {
        var fee = body("fees");
        fee.addProperty("account", cash.getUUID());
        fee.addProperty("security", security.getUUID());
        fee.addProperty("exDate", "2026-03-10");
        var problem = assertThrows(ApiException.class, () -> TransactionsHandler.create(client, fee));
        assertThat(problem.getStatus(), is(422));
        assertThat(cash.getTransactions().isEmpty(), is(true));
    }
}
