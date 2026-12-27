package name.abuchen.portfolio.rest.internal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.AccountTransferEntry;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.PortfolioTransferEntry;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.model.TransactionFactory;
import name.abuchen.portfolio.model.TransactionOwner;
import name.abuchen.portfolio.model.TransactionPair;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public final class TransactionsHandler
{
    private enum Family
    {
        CASH, BUY_SELL, DELIVERY, CASH_TRANSFER, SECURITY_TRANSFER
    }

    private record TypeSpec(Family family, AccountTransaction.Type accountType, PortfolioTransaction.Type portfolioType)
    {
        static TypeSpec cash(AccountTransaction.Type type)
        {
            return new TypeSpec(Family.CASH, type, null);
        }
    }

    private static final Map<String, TypeSpec> CREATABLE_TYPES = Map.ofEntries( //
                    Map.entry("deposit", TypeSpec.cash(AccountTransaction.Type.DEPOSIT)),
                    Map.entry("removal", TypeSpec.cash(AccountTransaction.Type.REMOVAL)),
                    Map.entry("interest", TypeSpec.cash(AccountTransaction.Type.INTEREST)),
                    Map.entry("interest-charge", TypeSpec.cash(AccountTransaction.Type.INTEREST_CHARGE)),
                    Map.entry("dividends", TypeSpec.cash(AccountTransaction.Type.DIVIDENDS)),
                    Map.entry("fees", TypeSpec.cash(AccountTransaction.Type.FEES)),
                    Map.entry("fees-refund", TypeSpec.cash(AccountTransaction.Type.FEES_REFUND)),
                    Map.entry("taxes", TypeSpec.cash(AccountTransaction.Type.TAXES)),
                    Map.entry("tax-refund", TypeSpec.cash(AccountTransaction.Type.TAX_REFUND)),
                    Map.entry("buy", new TypeSpec(Family.BUY_SELL, null, PortfolioTransaction.Type.BUY)),
                    Map.entry("sell", new TypeSpec(Family.BUY_SELL, null, PortfolioTransaction.Type.SELL)),
                    Map.entry("delivery-inbound",
                                    new TypeSpec(Family.DELIVERY, null, PortfolioTransaction.Type.DELIVERY_INBOUND)),
                    Map.entry("delivery-outbound",
                                    new TypeSpec(Family.DELIVERY, null, PortfolioTransaction.Type.DELIVERY_OUTBOUND)),
                    Map.entry("transfer", new TypeSpec(Family.CASH_TRANSFER, null, null)),
                    Map.entry("security-transfer", new TypeSpec(Family.SECURITY_TRANSFER, null, null)));

    private static final Set<String> COMMON_FIELDS = Set.of("type", "date", "amount", "note", "source", "uuid");

    private static final Map<Family, Set<String>> FAMILY_FIELDS = Map.of( //
                    Family.CASH, Set.of("account", "security", "shares", "fees", "taxes", "exDate", "grossAmount",
                                    "exchangeRate", "forexGrossAmount"),
                    Family.BUY_SELL, Set.of("portfolio", "account", "security", "shares", "fees", "taxes",
                                    "grossAmount", "exchangeRate", "forexGrossAmount"),
                    Family.DELIVERY, Set.of("portfolio", "security", "shares", "fees", "taxes", "grossAmount",
                                    "exchangeRate", "forexGrossAmount"),
                    Family.CASH_TRANSFER, Set.of("fromAccount", "toAccount", "toAmount"),
                    Family.SECURITY_TRANSFER, Set.of("fromPortfolio", "toPortfolio", "security", "shares"));

    private static final Set<String> ALL_FIELDS = allFields();

    private static Set<String> allFields()
    {
        var fields = new java.util.HashSet<>(COMMON_FIELDS);
        FAMILY_FIELDS.values().forEach(fields::addAll);
        return Set.copyOf(fields);
    }

    public record CreateResult(JsonElement entity, String uuid, String typeName, String ownerName)
    {
    }

    public record DeleteResult(String uuid, String typeName, String ownerName)
    {
    }

    /** A validated, detached booking. Its caller marks the client dirty once the whole batch succeeds. */
    record Prepared(Client client, TransactionPair<?> pair)
    {
        CreateResult result()
        {
            var transaction = pair.getTransaction();
            return new CreateResult(TransactionJson.toJson(pair), transaction.getUUID(),
                            TransactionJson.wireType(transaction), ownerName(pair.getOwner()));
        }

        void insert()
        {
            try
            {
                var cross = pair.getTransaction().getCrossEntry();
                if (cross != null)
                    cross.insert();
                else
                    insertSingle(pair);
            }
            catch (RuntimeException e)
            {
                // A failed second leg is not yet counted among successfully inserted batch items.
                undo();
                throw e;
            }
        }

        private static <T extends Transaction> void insertSingle(TransactionPair<T> pair)
        {
            pair.getOwner().addTransaction(pair.getTransaction());
        }

        void undo()
        {
            pair.deleteTransaction(client);
        }
    }

    private TransactionsHandler()
    {
    }

    public static JsonElement list(Client client)
    {
        return list(client, null);
    }

    /** Without a filter only the primary leg is returned. A filtered list shows the owner's own leg. */
    public static JsonElement list(Client client, String accountParam)
    {
        return EntityJson.envelope(pairs(client, accountParam), TransactionJson::toJson);
    }

    static List<TransactionPair<?>> pairs(Client client, String accountParam)
    {
        var transactions = new ArrayList<TransactionPair<?>>();

        if (accountParam == null)
        {
            transactions.addAll(client.getAllTransactions());
        }
        else
        {
            var cash = client.getAccounts().stream().filter(a -> accountParam.equals(a.getUUID())).findFirst();
            var investment = client.getPortfolios().stream().filter(p -> accountParam.equals(p.getUUID()))
                            .findFirst();

            if (cash.isPresent())
                cash.get().getTransactions().forEach(t -> transactions.add(new TransactionPair<>(cash.get(), t)));
            else if (investment.isPresent())
                investment.get().getTransactions()
                                .forEach(t -> transactions.add(new TransactionPair<>(investment.get(), t)));
            else
                throw ApiException.badRequest(List.of(new ApiException.FieldError("account", "invalid-value",
                                accountParam + " is not a known cash account or investment account")));
        }

        transactions.sort(Comparator.comparing((TransactionPair<?> p) -> p.getTransaction().getDateTime()).reversed()
                        .thenComparing(p -> p.getTransaction().getUUID()));
        return transactions;
    }

    public static CreateResult create(Client client, JsonObject body)
    {
        var prepared = prepare(client, body);
        TransactionChecks.validate(prepared.pair());
        TransactionChecks.checkHoldings(List.of(), List.of(prepared.pair()));
        var result = prepared.result();
        prepared.insert();
        client.markDirty();
        return result;
    }

    static Prepared prepare(Client client, JsonObject body)
    {
        var errors = new ArrayList<ApiException.FieldError>();

        var spec = readType(body, errors);
        checkFieldNames(body, spec, errors);

        var date = readDateTime(body, "date", errors, true);
        var note = readString(body, "note", errors, false);
        var source = readString(body, "source", errors, false);
        var uuid = readSuppliedUuid(client, body, errors);

        if (spec == null)
            throw ApiException.validation(errors);

        TransactionPair<?> pair = switch (spec.family())
        {
            case CASH -> createCash(client, body, spec, date, note, uuid, errors);
            case BUY_SELL -> createBuySell(client, body, spec, date, note, uuid, errors);
            case DELIVERY -> createDelivery(client, body, spec, date, note, uuid, errors);
            case CASH_TRANSFER -> createCashTransfer(client, body, date, note, uuid, errors);
            case SECURITY_TRANSFER -> createSecurityTransfer(client, body, date, note, uuid, errors);
        };

        var transaction = pair.getTransaction();
        if (transaction.getCrossEntry() != null)
            transaction.getCrossEntry().setSource(source);
        else
            transaction.setSource(source);

        return new Prepared(client, pair);
    }

    /** Either leg can identify a booking. The replacement always uses the same shape as creation. */
    public static JsonElement replace(Client client, String uuid, JsonObject body)
    {
        var requested = findAnyLeg(client, uuid);
        if (requested == null)
            throw ApiException.notFound();

        var current = primary(requested);
        if (body.has("uuid"))
        {
            if (!isString(body.get("uuid")) || !uuid.equalsIgnoreCase(body.get("uuid").getAsString()))
                throw ApiException.validation(List.of(new ApiException.FieldError("uuid", "immutable",
                                "the uuid must match the transaction being replaced")));

            body = body.deepCopy();
            body.remove("uuid");
        }

        var replacement = prepare(client, body).pair();
        var original = current.getTransaction();
        var candidate = replacement.getTransaction();

        // Both kinds of transfer use the same wire name for the outbound leg.
        if (original.getClass() != candidate.getClass()
                        || !TransactionJson.wireType(original).equals(TransactionJson.wireType(candidate))
                        || (original.getCrossEntry() == null) != (candidate.getCrossEntry() == null))
            throw ApiException.validation(List.of(new ApiException.FieldError("type", "immutable",
                            "a replacement must keep the original transaction type")));

        TransactionChecks.validate(replacement);
        TransactionChecks.checkHoldings(List.of(current), List.of(replacement));

        // Investment plans refer to the transaction objects themselves. Keep both objects and their UUIDs.
        var cross = original.getCrossEntry();
        var next = candidate.getCrossEntry();
        var changes = new ArrayList<Leg>();
        if (cross != null)
            changes.add(new Leg(cross.getCrossTransaction(original), cross.getCrossOwner(original),
                            next.getCrossTransaction(candidate), next.getCrossOwner(candidate)));
        changes.add(new Leg(original, current.getOwner(), candidate, replacement.getOwner()));

        // Destination owners may reject a move. Stage both before detaching either original.
        try
        {
            changes.forEach(Leg::stage);
        }
        catch (RuntimeException e)
        {
            changes.forEach(Leg::discard);
            throw e;
        }

        changes.forEach(Leg::apply);
        if (cross != null)
        {
            if (cross instanceof BuySellEntry trade && next instanceof BuySellEntry target)
            {
                trade.setPortfolio(target.getPortfolio());
                trade.setAccount(target.getAccount());
            }
            else if (cross instanceof AccountTransferEntry transfer && next instanceof AccountTransferEntry target)
            {
                transfer.setSourceAccount(target.getSourceAccount());
                transfer.setTargetAccount(target.getTargetAccount());
            }
            else if (cross instanceof PortfolioTransferEntry transfer && next instanceof PortfolioTransferEntry target)
            {
                transfer.setSourcePortfolio(target.getSourcePortfolio());
                transfer.setTargetPortfolio(target.getTargetPortfolio());
            }
        }
        client.markDirty();
        return TransactionJson.toJson(findAnyLeg(client, uuid));
    }

    private static TransactionPair<?> primary(TransactionPair<?> pair)
    {
        return switch (pair.getTransaction().getCrossEntry())
        {
            case BuySellEntry entry -> new TransactionPair<>(entry.getPortfolio(), entry.getPortfolioTransaction());
            case AccountTransferEntry entry -> new TransactionPair<>(entry.getSourceAccount(), entry.getSourceTransaction());
            case PortfolioTransferEntry entry -> new TransactionPair<>(entry.getSourcePortfolio(), entry.getSourceTransaction());
            case null -> pair;
            default -> throw ApiException.conflict("unsupported-entry", "Unsupported cross entry", null, List.of());
        };
    }

    private record Leg(Transaction original, TransactionOwner<?> owner, Transaction candidate,
                    TransactionOwner<?> destination)
    {
        void stage()
        {
            if (owner == destination)
                return;
            var currency = original.getCurrencyCode();
            var updatedAt = original.getUpdatedAt();
            try
            {
                original.setCurrencyCode(candidate.getCurrencyCode());
                if (destination instanceof Account account)
                    account.addTransaction((AccountTransaction) original);
                else
                    ((Portfolio) destination).addTransaction((PortfolioTransaction) original);
            }
            finally
            {
                original.setCurrencyCode(currency);
                original.setUpdatedAt(updatedAt);
            }
        }

        void discard()
        {
            if (owner != destination)
                destination.getTransactions().remove(original);
        }

        void apply()
        {
            if (owner != destination)
                owner.getTransactions().remove(original);
            original.setDateTime(candidate.getDateTime());
            original.setMonetaryAmount(candidate.getMonetaryAmount());
            original.setSecurity(candidate.getSecurity());
            original.setShares(candidate.getShares());
            original.setNote(candidate.getNote());
            original.setSource(candidate.getSource());
            original.clearUnits();
            original.addUnits(candidate.getUnits());
            if (original instanceof AccountTransaction cash && candidate instanceof AccountTransaction updated)
                cash.setExDate(updated.getExDate());
        }
    }

    public static DeleteResult delete(Client client, String uuid)
    {
        var pair = findAnyLeg(client, uuid);
        if (pair == null)
            throw ApiException.notFound();

        var transaction = pair.getTransaction();
        var typeName = TransactionJson.wireType(transaction);
        var ownerName = ownerName(pair.getOwner());

        TransactionChecks.checkHoldings(List.of(pair), List.of());
        pair.deleteTransaction(client);
        client.markDirty();

        return new DeleteResult(uuid, typeName, ownerName);
    }

    private static TransactionPair<?> createCash(Client client, JsonObject body, TypeSpec spec, LocalDateTime date,
                    String note, UUID uuid, List<ApiException.FieldError> errors)
    {
        var type = spec.accountType();
        var account = readOwner(client.getAccounts(), Account::getUUID, body, "account", "no such cash account",
                        errors, true);
        var currency = account == null ? null : account.getCurrencyCode();

        var amount = readMoney(body, "amount", currency, errors, true);
        var fees = readMoney(body, "fees", currency, errors, false);
        var taxes = readMoney(body, "taxes", currency, errors, false);
        var grossAmount = readMoney(body, "grossAmount", currency, errors, false);
        var security = readSecurity(client, body, "security", errors);
        var shares = readShares(body, errors);
        var exDate = readDateTime(body, "exDate", errors, false);

        checkCashApplicability(type, body, shares, fees, taxes, errors);
        var gross = checkCashAmounts(type, amount, fees, taxes, grossAmount, errors);
        var forex = readForex(body, security, currency, gross, errors);
        checkExDate(type, date, exDate, errors);
        validate(errors);

        var transaction = TransactionFactory.cash(uuid);
        transaction.setType(type);
        transaction.setCurrencyCode(currency);
        transaction.setDateTime(date);
        transaction.setAmount(amount);
        transaction.setSecurity(security);
        transaction.setShares(shares == null ? 0 : shares);
        transaction.setExDate(exDate);
        transaction.setNote(note);
        addFeeAndTax(transaction, currency, fees, taxes);
        if (forex != null)
            transaction.addUnit(forex);

        return new TransactionPair<>(account, transaction);
    }

    private static TransactionPair<?> createBuySell(Client client, JsonObject body, TypeSpec spec, LocalDateTime date,
                    String note, UUID uuid, List<ApiException.FieldError> errors)
    {
        var type = spec.portfolioType();
        var portfolio = readOwner(client.getPortfolios(), Portfolio::getUUID, body, "portfolio",
                        "no such investment account", errors, true);
        var account = readOwner(client.getAccounts(), Account::getUUID, body, "account", "no such cash account",
                        errors, true);
        var security = readSecurity(client, body, "security", errors);
        if (security == null && (!body.has("security") || body.get("security").isJsonNull()))
            errors.add(new ApiException.FieldError("security", "required", "an instrument is required"));

        var currency = account == null ? null : account.getCurrencyCode();
        var amount = readMoney(body, "amount", currency, errors, true);
        var fees = readMoney(body, "fees", currency, errors, false);
        var taxes = readMoney(body, "taxes", currency, errors, false);
        var grossAmount = readMoney(body, "grossAmount", currency, errors, false);
        var shares = requireShares(body, errors);

        var gross = checkTradeAmounts(type, amount, fees, taxes, grossAmount, errors);
        var forex = readForex(body, security, currency, gross, errors);
        validate(errors);

        var entry = TransactionFactory.buySell(uuid, portfolio, account);
        entry.setType(type);
        entry.setCurrencyCode(currency);
        entry.setDate(date);
        entry.setSecurity(security);
        entry.setShares(shares);
        entry.setAmount(amount);
        entry.setNote(note);
        addFeeAndTax(entry.getPortfolioTransaction(), currency, fees, taxes);
        if (forex != null)
            entry.getPortfolioTransaction().addUnit(forex);

        return new TransactionPair<>(portfolio, entry.getPortfolioTransaction());
    }

    private static TransactionPair<?> createDelivery(Client client, JsonObject body, TypeSpec spec, LocalDateTime date,
                    String note, UUID uuid, List<ApiException.FieldError> errors)
    {
        var type = spec.portfolioType();
        var portfolio = readOwner(client.getPortfolios(), Portfolio::getUUID, body, "portfolio",
                        "no such investment account", errors, true);
        var security = readSecurity(client, body, "security", errors);
        if (security == null && (!body.has("security") || body.get("security").isJsonNull()))
            errors.add(new ApiException.FieldError("security", "required", "an instrument is required"));

        var currency = readCurrencyOf(body, "amount", errors);
        var amount = readMoney(body, "amount", currency, errors, true);
        var fees = readMoney(body, "fees", currency, errors, false);
        var taxes = readMoney(body, "taxes", currency, errors, false);
        var grossAmount = readMoney(body, "grossAmount", currency, errors, false);
        var shares = requireShares(body, errors);

        var gross = checkTradeAmounts(type, amount, fees, taxes, grossAmount, errors);
        var forex = readForex(body, security, currency, gross, errors);
        validate(errors);

        var transaction = TransactionFactory.delivery(uuid);
        transaction.setType(type);
        transaction.setCurrencyCode(currency);
        transaction.setDateTime(date);
        transaction.setSecurity(security);
        transaction.setShares(shares);
        transaction.setAmount(amount);
        transaction.setNote(note);
        addFeeAndTax(transaction, currency, fees, taxes);
        if (forex != null)
            transaction.addUnit(forex);

        return new TransactionPair<>(portfolio, transaction);
    }

    private static TransactionPair<?> createCashTransfer(Client client, JsonObject body, LocalDateTime date, String note,
                    UUID uuid, List<ApiException.FieldError> errors)
    {
        var from = readOwner(client.getAccounts(), Account::getUUID, body, "fromAccount", "no such cash account",
                        errors, true);
        var to = readOwner(client.getAccounts(), Account::getUUID, body, "toAccount", "no such cash account", errors,
                        true);
        if (from != null && from == to)
            errors.add(new ApiException.FieldError("toAccount", "invalid-value",
                            "a transfer needs two different accounts"));

        var amount = readMoney(body, "amount", from == null ? null : from.getCurrencyCode(), errors, true);
        var crossCurrency = from != null && to != null && !from.getCurrencyCode().equals(to.getCurrencyCode());
        var toAmount = readMoney(body, "toAmount", to == null ? null : to.getCurrencyCode(), errors, crossCurrency);

        if (!crossCurrency && toAmount != null)
            errors.add(new ApiException.FieldError("toAmount", "not-applicable",
                            "both accounts hold the same currency, so the amount received is the amount sent"));
        if (amount != null && amount <= 0)
            errors.add(new ApiException.FieldError("amount.value", "invalid-range",
                            "amount must be greater than zero"));
        if (toAmount != null && toAmount <= 0)
            errors.add(new ApiException.FieldError("toAmount.value", "invalid-range",
                            "toAmount must be greater than zero"));
        validate(errors);

        var entry = TransactionFactory.transfer(uuid, from, to);
        entry.getSourceTransaction().setCurrencyCode(from.getCurrencyCode());
        entry.getTargetTransaction().setCurrencyCode(to.getCurrencyCode());
        entry.setDate(date);
        entry.setNote(note);

        entry.getSourceTransaction().setAmount(amount);
        entry.getTargetTransaction().setAmount(crossCurrency ? toAmount : amount);

        if (crossCurrency)
        {
            var rate = BigDecimal.valueOf(amount).divide(BigDecimal.valueOf(toAmount), 10, RoundingMode.HALF_UP);
            if (rate.signum() == 0)
                throw ApiException.validation(List.of(new ApiException.FieldError("toAmount.value", "invalid-range",
                                "the exchange rate is too small to represent")));
            entry.getSourceTransaction().addUnit(new Transaction.Unit(Transaction.Unit.Type.GROSS_VALUE,
                            Money.of(from.getCurrencyCode(), amount), Money.of(to.getCurrencyCode(), toAmount), rate));
        }

        return new TransactionPair<>(from, entry.getSourceTransaction());
    }

    private static TransactionPair<?> createSecurityTransfer(Client client, JsonObject body, LocalDateTime date, String note,
                    UUID uuid, List<ApiException.FieldError> errors)
    {
        var from = readOwner(client.getPortfolios(), Portfolio::getUUID, body, "fromPortfolio",
                        "no such investment account", errors, true);
        var to = readOwner(client.getPortfolios(), Portfolio::getUUID, body, "toPortfolio",
                        "no such investment account", errors, true);
        if (from != null && from == to)
            errors.add(new ApiException.FieldError("toPortfolio", "invalid-value",
                            "a transfer needs two different investment accounts"));

        var security = readSecurity(client, body, "security", errors);
        if (security == null && (!body.has("security") || body.get("security").isJsonNull()))
            errors.add(new ApiException.FieldError("security", "required", "an instrument is required"));

        var currency = security == null ? null : security.getCurrencyCode();
        var amount = readMoney(body, "amount", currency, errors, true);
        var shares = requireShares(body, errors);

        if (amount != null && amount <= 0)
            errors.add(new ApiException.FieldError("amount.value", "invalid-range",
                            "amount must be greater than zero"));
        validate(errors);

        var entry = TransactionFactory.transfer(uuid, from, to);
        entry.setSecurity(security);
        entry.setDate(date);
        entry.setShares(shares);
        entry.setAmount(amount);
        entry.setCurrencyCode(currency);
        entry.setNote(note);

        return new TransactionPair<>(from, entry.getSourceTransaction());
    }

    private static void validate(List<ApiException.FieldError> errors)
    {
        if (!errors.isEmpty())
            throw ApiException.validation(errors);
    }

    private static void checkFieldNames(JsonObject body, TypeSpec spec, List<ApiException.FieldError> errors)
    {
        for (var field : body.keySet())
        {
            if (!ALL_FIELDS.contains(field))
                errors.add(new ApiException.FieldError(field, "unknown-field", "field is not writable"));
            else if (spec != null && !COMMON_FIELDS.contains(field)
                            && !FAMILY_FIELDS.get(spec.family()).contains(field))
                errors.add(new ApiException.FieldError(field, "not-applicable",
                            "field does not apply to this transaction type"));
        }
    }

    private static void checkCashApplicability(AccountTransaction.Type type, JsonObject body, Long shares, Long fees,
                    Long taxes, List<ApiException.FieldError> errors)
    {
        var hasSecurity = body.has("security") && !body.get("security").isJsonNull();

        if (type == AccountTransaction.Type.DIVIDENDS && !hasSecurity)
            errors.add(new ApiException.FieldError("security", "required",
                            "a dividends transaction needs an instrument"));
        if (hasSecurity && !allowsSecurity(type))
            errors.add(new ApiException.FieldError("security", "not-applicable",
                            "a " + wireName(type) + " transaction has no instrument"));
        if (shares != null && type != AccountTransaction.Type.DIVIDENDS)
            errors.add(new ApiException.FieldError("shares", "not-applicable",
                            "a " + wireName(type) + " transaction has no shares"));
        if (fees != null && type != AccountTransaction.Type.DIVIDENDS)
            errors.add(new ApiException.FieldError("fees", "not-applicable",
                            "a " + wireName(type) + " transaction cannot carry fees"));
        if (taxes != null && type != AccountTransaction.Type.DIVIDENDS
                        && type != AccountTransaction.Type.INTEREST)
            errors.add(new ApiException.FieldError("taxes", "not-applicable",
                            "a " + wireName(type) + " transaction cannot carry taxes"));
    }

    private static boolean allowsSecurity(AccountTransaction.Type type)
    {
        return type == AccountTransaction.Type.DIVIDENDS //
                        || type == AccountTransaction.Type.TAXES //
                        || type == AccountTransaction.Type.TAX_REFUND //
                        || type == AccountTransaction.Type.FEES //
                        || type == AccountTransaction.Type.FEES_REFUND;
    }

    private static long checkCashAmounts(AccountTransaction.Type type, Long amount, Long fees, Long taxes,
                    Long grossAmount, List<ApiException.FieldError> errors)
    {
        checkNonNegative(amount, fees, taxes, errors);
        if (type == null || amount == null || amount < 0)
            return 0;

        var gross = grossValue(amount, fees, taxes, type.isCredit(), errors);

        if (gross <= 0)
        {
            errors.add(new ApiException.FieldError("amount.value", "invalid-range",
                            "the gross value must be greater than zero"));
            return 0;
        }

        checkGrossEcho(grossAmount, gross, errors);
        return gross;
    }

    private static long checkTradeAmounts(PortfolioTransaction.Type type, Long amount, Long fees, Long taxes,
                    Long grossAmount, List<ApiException.FieldError> errors)
    {
        checkNonNegative(amount, fees, taxes, errors);
        if (type == null || amount == null || amount < 0)
            return 0;

        var gross = grossValue(amount, fees, taxes, !type.isPurchase(), errors);

        if (gross <= 0 && type != PortfolioTransaction.Type.DELIVERY_OUTBOUND)
        {
            errors.add(new ApiException.FieldError("amount.value", "invalid-range",
                            type == PortfolioTransaction.Type.SELL
                                            ? "a sale with nothing left after fees and taxes is an outbound delivery"
                                            : "the gross value must be greater than zero"));
            return 0;
        }

        checkGrossEcho(grossAmount, gross, errors);
        return gross;
    }

    private static long grossValue(long amount, Long fees, Long taxes, boolean credit,
                    List<ApiException.FieldError> errors)
    {
        try
        {
            var units = Math.addExact(orZero(fees), orZero(taxes));
            return credit ? Math.addExact(amount, units) : Math.subtractExact(amount, units);
        }
        catch (ArithmeticException e)
        {
            errors.add(new ApiException.FieldError("grossAmount.value", "invalid-range", "gross value is out of range"));
            return 0;
        }
    }

    private static void checkNonNegative(Long amount, Long fees, Long taxes, List<ApiException.FieldError> errors)
    {
        if (amount != null && amount < 0)
            errors.add(new ApiException.FieldError("amount.value", "invalid-range",
                            "amount must not be negative; the transaction type carries the direction"));
        if (fees != null && fees < 0)
            errors.add(new ApiException.FieldError("fees.value", "invalid-range", "fees must not be negative"));
        if (taxes != null && taxes < 0)
            errors.add(new ApiException.FieldError("taxes.value", "invalid-range", "taxes must not be negative"));
    }

    private static void checkGrossEcho(Long grossAmount, long gross, List<ApiException.FieldError> errors)
    {
        if (grossAmount != null && grossAmount.longValue() != gross)
            errors.add(new ApiException.FieldError("grossAmount.value", "inconsistent-total",
                            "gross value does not reconcile with the amount, fees and taxes"));
    }

    private static void checkExDate(AccountTransaction.Type type, LocalDateTime date, LocalDateTime exDate,
                    List<ApiException.FieldError> errors)
    {
        if (exDate == null)
            return;

        if (date != null && exDate.toLocalDate().isAfter(date.toLocalDate()))
            errors.add(new ApiException.FieldError("exDate", "invalid-range", "ex-date must not be after the date"));
        if (type != AccountTransaction.Type.DIVIDENDS)
            errors.add(new ApiException.FieldError("exDate", "not-applicable", "Only dividends support an ex-date"));
    }

    private static Transaction.Unit readForex(JsonObject body, Security security, String currency, long gross,
                    List<ApiException.FieldError> errors)
    {
        var hasRate = body.has("exchangeRate") && !body.get("exchangeRate").isJsonNull();
        var hasForex = body.has("forexGrossAmount") && !body.get("forexGrossAmount").isJsonNull();

        if (!hasRate && !hasForex)
            return null;
        if (hasRate != hasForex)
        {
            errors.add(new ApiException.FieldError(hasRate ? "forexGrossAmount" : "exchangeRate", "required",
                            "exchangeRate and forexGrossAmount are recorded together or not at all"));
            return null;
        }

        if (security == null)
        {
            errors.add(new ApiException.FieldError("security", "required", "a forex value requires an instrument"));
            return null;
        }
        if (currency == null)
            return null;
        if (currency.equals(security.getCurrencyCode()))
        {
            errors.add(new ApiException.FieldError("exchangeRate", "not-applicable",
                            "the instrument is already denominated in the account's currency"));
            return null;
        }

        var forexGross = readMoney(body, "forexGrossAmount", security.getCurrencyCode(), errors, true);
        var rate = readDecimal(body, "exchangeRate", errors);
        if (forexGross == null || rate == null || gross <= 0)
            return null;

        if (forexGross <= 0)
        {
            errors.add(new ApiException.FieldError("forexGrossAmount.value", "invalid-range",
                            "the foreign amount must be greater than zero"));
            return null;
        }
        if (rate.signum() <= 0)
        {
            errors.add(new ApiException.FieldError("exchangeRate", "invalid-range",
                            "exchange rate must be greater than zero"));
            return null;
        }

        try
        {
            return new Transaction.Unit(Transaction.Unit.Type.GROSS_VALUE, Money.of(currency, gross),
                            Money.of(security.getCurrencyCode(), forexGross), rate);
        }
        catch (IllegalArgumentException e)
        {
            errors.add(new ApiException.FieldError("exchangeRate", "inconsistent-total",
                            "the gross value, the forex gross value and the exchange rate do not agree"));
            return null;
        }
    }

    private static TypeSpec readType(JsonObject body, List<ApiException.FieldError> errors)
    {
        var element = body.get("type");
        if (element == null || element.isJsonNull())
        {
            errors.add(new ApiException.FieldError("type", "required", "type is required"));
            return null;
        }
        if (!isString(element))
        {
            errors.add(new ApiException.FieldError("type", "invalid-type", "type must be a string"));
            return null;
        }

        var spec = CREATABLE_TYPES.get(element.getAsString());
        if (spec == null)
            errors.add(new ApiException.FieldError("type", "invalid-value",
                            element.getAsString() + " is not a transaction type this API can create"));
        return spec;
    }

    private static UUID readSuppliedUuid(Client client, JsonObject body, List<ApiException.FieldError> errors)
    {
        var value = readString(body, "uuid", errors, false);
        if (value == null)
            return UUID.randomUUID();

        UUID uuid;
        try
        {
            uuid = UUID.fromString(value);
            if (!uuid.toString().equalsIgnoreCase(value))
                throw new IllegalArgumentException();
        }
        catch (IllegalArgumentException e)
        {
            errors.add(new ApiException.FieldError("uuid", "invalid-value", "uuid must be a UUID"));
            return null;
        }

        if (findAnyLeg(client, uuid.toString()) != null)
            throw ApiException.conflict("duplicate-uuid", "A transaction with this uuid already exists", null,
                            List.of(new ApiException.FieldError("uuid", "duplicate",
                                            "a transaction with this uuid already exists")));

        return uuid;
    }

    static TransactionPair<?> findAnyLeg(Client client, String uuid)
    {
        for (var account : client.getAccounts())
            for (var transaction : account.getTransactions())
                if (uuid.equalsIgnoreCase(transaction.getUUID()))
                    return new TransactionPair<>(account, transaction);

        for (var portfolio : client.getPortfolios())
            for (var transaction : portfolio.getTransactions())
                if (uuid.equalsIgnoreCase(transaction.getUUID()))
                    return new TransactionPair<>(portfolio, transaction);

        return null;
    }

    private static <T> T readOwner(List<T> candidates, java.util.function.Function<T, String> uuidOf, JsonObject body,
                    String field, String message, List<ApiException.FieldError> errors, boolean required)
    {
        var uuid = readString(body, field, errors, required);
        if (uuid == null)
            return null;

        var owner = candidates.stream().filter(candidate -> uuid.equals(uuidOf.apply(candidate))).findAny()
                        .orElse(null);
        if (owner == null)
            errors.add(new ApiException.FieldError(field, "unknown-reference", message));
        return owner;
    }

    private static Security readSecurity(Client client, JsonObject body, String field,
                    List<ApiException.FieldError> errors)
    {
        var security = readOwner(client.getSecurities(), Security::getUUID, body, field, "no such instrument", errors,
                        false);
        if (security != null && security.getCurrencyCode() == null)
        {
            errors.add(new ApiException.FieldError(field, "invalid-value", "the instrument has no currency"));
            return null;
        }
        return security;
    }

    private static String ownerName(Object owner)
    {
        if (owner instanceof Account account)
            return account.getName();
        if (owner instanceof Portfolio portfolio)
            return portfolio.getName();
        return String.valueOf(owner);
    }

    private static String readString(JsonObject body, String field, List<ApiException.FieldError> errors,
                    boolean required)
    {
        var element = body.get(field);
        if (element == null || element.isJsonNull())
        {
            if (required)
                errors.add(new ApiException.FieldError(field, "required", field + " is required"));
            return null;
        }
        if (!isString(element))
        {
            errors.add(new ApiException.FieldError(field, "invalid-type", field + " must be a string"));
            return null;
        }
        return element.getAsString();
    }

    private static LocalDateTime readDateTime(JsonObject body, String field, List<ApiException.FieldError> errors,
                    boolean required)
    {
        var element = body.get(field);
        if (element == null || element.isJsonNull())
        {
            if (required)
                errors.add(new ApiException.FieldError(field, "required", field + " is required"));
            return null;
        }
        if (!isString(element))
        {
            errors.add(new ApiException.FieldError(field, "invalid-type", field + " must be a string"));
            return null;
        }

        var text = element.getAsString();
        try
        {
            return text.indexOf('T') >= 0 ? LocalDateTime.parse(text) : LocalDate.parse(text).atStartOfDay();
        }
        catch (DateTimeException e)
        {
            errors.add(new ApiException.FieldError(field, "invalid-value",
                            field + " must be an ISO date or date-time"));
            return null;
        }
    }

    private static String readCurrencyOf(JsonObject body, String field, List<ApiException.FieldError> errors)
    {
        var element = body.get(field);
        if (element == null || !element.isJsonObject())
            return null;

        var currency = element.getAsJsonObject().get("currency");
        if (currency == null || !isString(currency))
            return null;

        var code = currency.getAsString();
        if (CurrencyUnit.getInstance(code) == null)
        {
            errors.add(new ApiException.FieldError(field + ".currency", "unknown-currency",
                            code + " is not a known currency"));
            return null;
        }
        return code;
    }

    private static Long readMoney(JsonObject body, String field, String expectedCurrency,
                    List<ApiException.FieldError> errors, boolean required)
    {
        var element = body.get(field);
        if (element == null || element.isJsonNull())
        {
            if (required)
                errors.add(new ApiException.FieldError(field, "required", field + " is required"));
            return null;
        }
        if (!element.isJsonObject())
        {
            errors.add(new ApiException.FieldError(field, "invalid-type",
                            field + " must be an object with value and currency"));
            return null;
        }

        var money = element.getAsJsonObject();
        for (var key : money.keySet())
            if (!"currency".equals(key) && !"value".equals(key))
                errors.add(new ApiException.FieldError(field + "." + key, "unknown-field", "unknown money field"));
        var currency = money.get("currency");
        if (currency == null || !isString(currency))
            errors.add(new ApiException.FieldError(field + ".currency", "required", "currency is required"));
        else if (expectedCurrency != null && !expectedCurrency.equals(currency.getAsString()))
            errors.add(new ApiException.FieldError(field + ".currency", "currency-mismatch",
                            "must be " + expectedCurrency));

        var value = money.get("value");
        if (value == null || !isNumber(value))
        {
            errors.add(new ApiException.FieldError(field + ".value", "required", "value must be a number"));
            return null;
        }

        return scaled(field + ".value", value, Values.Money.precision(), errors);
    }

    private static BigDecimal readDecimal(JsonObject body, String field, List<ApiException.FieldError> errors)
    {
        var element = body.get(field);
        if (element == null || element.isJsonNull())
            return null;
        if (!isNumber(element))
        {
            errors.add(new ApiException.FieldError(field, "invalid-type", field + " must be a number"));
            return null;
        }
        try
        {
            var number = element.getAsBigDecimal();
            if (number.scale() < -18 || number.scale() > 36 || number.precision() > 54)
                throw new NumberFormatException();
            return number;
        }
        catch (NumberFormatException e)
        {
            errors.add(new ApiException.FieldError(field, "invalid-value", "exchange rate is out of range"));
            return null;
        }
    }

    private static Long readShares(JsonObject body, List<ApiException.FieldError> errors)
    {
        var element = body.get("shares");
        if (element == null || element.isJsonNull())
            return null;
        if (!isNumber(element))
        {
            errors.add(new ApiException.FieldError("shares", "invalid-type", "shares must be a number"));
            return null;
        }

        var shares = scaled("shares", element, Values.Share.precision(), errors);
        if (shares != null && shares < 0)
        {
            errors.add(new ApiException.FieldError("shares", "invalid-range", "shares must not be negative"));
            return null;
        }
        return shares;
    }

    private static long requireShares(JsonObject body, List<ApiException.FieldError> errors)
    {
        var shares = readShares(body, errors);
        if (shares == null && (!body.has("shares") || body.get("shares").isJsonNull()))
            errors.add(new ApiException.FieldError("shares", "required", "shares are required"));
        else if (shares != null && shares == 0)
            errors.add(new ApiException.FieldError("shares", "invalid-range", "shares must be greater than zero"));
        return shares == null ? 0 : shares;
    }

    private static Long scaled(String field, JsonElement element, int precision, List<ApiException.FieldError> errors)
    {
        try
        {
            var value = element.getAsBigDecimal().stripTrailingZeros();
            if (value.scale() > precision || value.scale() < precision - 19)
                throw new ArithmeticException();
            return value.setScale(precision).unscaledValue().longValueExact();
        }
        catch (ArithmeticException | NumberFormatException e)
        {
            errors.add(new ApiException.FieldError(field, "invalid-value",
                            "value has more than " + precision + " decimal places, or is out of range"));
            return null;
        }
    }

    private static void addFeeAndTax(Transaction transaction, String currency, Long fees, Long taxes)
    {
        if (fees != null && fees != 0)
            transaction.addUnit(new Transaction.Unit(Transaction.Unit.Type.FEE, Money.of(currency, fees)));
        if (taxes != null && taxes != 0)
            transaction.addUnit(new Transaction.Unit(Transaction.Unit.Type.TAX, Money.of(currency, taxes)));
    }

    private static long orZero(Long value)
    {
        return value == null ? 0 : value;
    }

    static String wireName(AccountTransaction.Type type)
    {
        return CREATABLE_TYPES.entrySet().stream()
                        .filter(entry -> entry.getValue().accountType() == type)
                        .map(Map.Entry::getKey).findAny().orElseThrow();
    }

    private static boolean isString(JsonElement value)
    {
        return value.isJsonPrimitive() && value.getAsJsonPrimitive().isString();
    }

    private static boolean isNumber(JsonElement value)
    {
        return value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber();
    }
}
