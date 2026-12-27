package name.abuchen.portfolio.rest.internal;

import com.google.gson.JsonObject;

import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.model.TransactionPair;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
final class TransactionJson
{
    private TransactionJson()
    {
    }

    /** The net value is signed from the perspective of the requested owner. */
    static JsonObject toJson(TransactionPair<?> pair)
    {
        var transaction = pair.getTransaction();

        var json = new JsonObject();
        json.addProperty("uuid", transaction.getUUID());
        json.addProperty("date", transaction.getDateTime().toString());
        json.addProperty("type", wireType(transaction));
        json.add("value", EntityJson.toJson(Money.of(transaction.getCurrencyCode(), signedAmount(transaction))));
        json.add("grossValue", EntityJson.toJson(transaction.getGrossValue()));
        json.add("fees", EntityJson.toJson(transaction.getUnitSum(Transaction.Unit.Type.FEE)));
        json.add("taxes", EntityJson.toJson(transaction.getUnitSum(Transaction.Unit.Type.TAX)));

        var security = transaction.getSecurity();
        if (security != null)
        {
            json.add("shares", EntityJson.decimal(transaction.getShares(), Values.Share.precision()));

            var securityJson = new JsonObject();
            securityJson.addProperty("uuid", security.getUUID());
            securityJson.addProperty("name", security.getName());
            json.add("security", securityJson);
        }

        json.add("owner", toJsonOwner(pair));

        var crossEntry = transaction.getCrossEntry();
        if (crossEntry != null)
        {
            var counter = crossEntry.getCrossTransaction(transaction);
            json.addProperty("counterUuid", counter.getUUID());
            json.add("counterValue", EntityJson.toJson(Money.of(counter.getCurrencyCode(), signedAmount(counter))));
            var crossOwner = crossEntry.getCrossOwner(transaction);
            if (crossOwner instanceof Account account)
                json.add("counterOwner", toJsonOwner(account));
            else if (crossOwner instanceof Portfolio portfolio)
                json.add("counterOwner", toJsonOwner(portfolio));
        }

        if (transaction instanceof AccountTransaction cash && cash.getExDate() != null)
            json.addProperty("exDate", cash.getExDate().toString());

        transaction.getUnit(Transaction.Unit.Type.GROSS_VALUE).ifPresent(unit -> {
            json.addProperty("exchangeRate", unit.getExchangeRate());
            json.add("forexGrossAmount", EntityJson.toJson(unit.getForex()));
        });

        if (transaction.getSource() != null)
            json.addProperty("source", transaction.getSource());
        if (transaction.getNote() != null)
            json.addProperty("note", transaction.getNote());

        return json;
    }

    private static JsonObject toJsonOwner(TransactionPair<?> pair)
    {
        if (pair.isAccountTransaction())
            return toJsonOwner((Account) pair.getOwner());
        return toJsonOwner((Portfolio) pair.getOwner());
    }

    private static JsonObject toJsonOwner(Account account)
    {
        var json = new JsonObject();
        json.addProperty("uuid", account.getUUID());
        json.addProperty("name", account.getName());
        json.addProperty("type", "cash-account");
        return json;
    }

    private static JsonObject toJsonOwner(Portfolio portfolio)
    {
        var json = new JsonObject();
        json.addProperty("uuid", portfolio.getUUID());
        json.addProperty("name", portfolio.getName());
        json.addProperty("type", "investment-account");
        return json;
    }

    static String wireType(Transaction transaction)
    {
        if (transaction instanceof AccountTransaction t)
        {
            return switch (t.getType())
            {
                case DEPOSIT -> "deposit";
                case REMOVAL -> "removal";
                case INTEREST -> "interest";
                case INTEREST_CHARGE -> "interest-charge";
                case DIVIDENDS -> "dividends";
                case FEES -> "fees";
                case FEES_REFUND -> "fees-refund";
                case TAXES -> "taxes";
                case TAX_REFUND -> "tax-refund";
                case BUY -> "buy";
                case SELL -> "sell";
                case TRANSFER_IN -> "transfer-in";
                case TRANSFER_OUT -> "transfer-out";
            };
        }
        else if (transaction instanceof PortfolioTransaction t)
        {
            return switch (t.getType())
            {
                case BUY -> "buy";
                case SELL -> "sell";
                case TRANSFER_IN -> "transfer-in";
                case TRANSFER_OUT -> "transfer-out";
                case DELIVERY_INBOUND -> "delivery-inbound";
                case DELIVERY_OUTBOUND -> "delivery-outbound";
            };
        }
        throw new IllegalArgumentException("unsupported transaction type: " + transaction.getClass());
    }

    private static long signedAmount(Transaction transaction)
    {
        if (transaction instanceof AccountTransaction t)
            return t.getType().isDebit() ? -t.getAmount() : t.getAmount();
        else if (transaction instanceof PortfolioTransaction t)
            return t.getType().isLiquidation() ? -t.getAmount() : t.getAmount();
        throw new IllegalArgumentException("unsupported transaction type: " + transaction.getClass());
    }
}
