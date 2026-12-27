package name.abuchen.portfolio.rest.internal;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.TransactionPair;
import name.abuchen.portfolio.rest.internal.ApiException.FieldError;
import name.abuchen.portfolio.rest.internal.TransactionsHandler.Prepared;

@SuppressWarnings("nls")
public final class TransactionService
{
    private TransactionService()
    {
    }

    public static JsonElement get(Client client, String uuid)
    {
        var pair = TransactionsHandler.findAnyLeg(client, uuid);
        if (pair == null)
            throw ApiException.notFound();
        return TransactionJson.toJson(pair);
    }

    public static JsonElement list(Client client, Request request)
    {
        var from = date(request.queryParam("from"));
        var to = date(request.queryParam("to"));
        if (from != null && to != null && to.isBefore(from))
            throw ApiException.badRequest("to must be on or after from");
        int offset = number(request.queryParam("offset"), 0, 0, Integer.MAX_VALUE);
        int limit = number(request.queryParam("limit"), 50, 1, 500);
        var pairs = TransactionsHandler.pairs(client, request.queryParam("account"));
        var items = new JsonArray();
        int total = 0;
        for (var pair : pairs)
        {
            var day = pair.getTransaction().getDateTime().toLocalDate();
            if ((from != null && day.isBefore(from)) || (to != null && day.isAfter(to)))
                continue;
            if (total++ >= offset && items.size() < limit)
                items.add(TransactionJson.toJson(pair));
        }
        var result = new JsonObject();
        result.addProperty("total", total);
        result.addProperty("offset", offset);
        if ((long) offset + items.size() < total)
            result.addProperty("nextOffset", offset + items.size());
        result.add("items", items);
        return result;
    }

    private static LocalDate date(String value)
    {
        try
        {
            return value == null ? null : LocalDate.parse(value);
        }
        catch (DateTimeParseException e)
        {
            throw ApiException.badRequest("Expected an ISO date (YYYY-MM-DD)");
        }
    }

    private static int number(String value, int fallback, int min, int max)
    {
        if (value == null)
            return fallback;
        try
        {
            int parsed = Integer.parseInt(value);
            if (parsed >= min && parsed <= max)
                return parsed;
        }
        catch (NumberFormatException e)
        {
            // same response for syntax and range errors
        }
        throw ApiException.badRequest("Expected an integer between " + min + " and " + max);
    }

    public static JsonElement create(Client client, JsonObject body)
    {
        var prepared = prepare(client, body);
        TransactionChecks.checkHoldings(List.of(), List.of(prepared.pair()));
        var entity = prepared.result().entity();
        prepared.insert();
        client.markDirty();
        return entity;
    }

    private static Prepared prepare(Client client, JsonObject body)
    {
        var id = body.get("uuid");
        if (id == null || !id.isJsonPrimitive() || !id.getAsJsonPrimitive().isString())
            throw ApiException.validation(List.of(new FieldError("uuid", "required", "Supply a stable UUID for retries")));
        var value = id.getAsString();
        try
        {
            if (!UUID.fromString(value).toString().equals(value))
                throw new IllegalArgumentException();
        }
        catch (IllegalArgumentException e)
        {
            throw ApiException.validation(List.of(new FieldError("uuid", "invalid-value", "Expected a lowercase UUID")));
        }
        var prepared = TransactionsHandler.prepare(client, body);
        TransactionChecks.validate(prepared.pair());
        return prepared;
    }

    public static JsonElement batch(Client client, JsonObject body)
    {
        var dryRun = body.get("dryRun");
        var entries = body.get("transactions");
        if (!Set.of("transactions", "dryRun", "previewId").containsAll(body.keySet()))
            throw ApiException.badRequest("Only transactions, dryRun and previewId are allowed");
        if (dryRun == null || !dryRun.isJsonPrimitive() || !dryRun.getAsJsonPrimitive().isBoolean())
            throw ApiException.badRequest("dryRun must be true or false");
        if (entries == null || !entries.isJsonArray() || entries.getAsJsonArray().isEmpty()
                        || entries.getAsJsonArray().size() > 200)
            throw ApiException.badRequest("Expected between 1 and 200 transactions");

        if (dryRun.getAsBoolean() && body.has("previewId"))
            throw ApiException.badRequest("Omit previewId when requesting a preview");
        var changes = new ArrayList<Prepared>();
        var pairs = new ArrayList<TransactionPair<?>>();
        var ids = new HashSet<String>();
        var errors = new ArrayList<FieldError>();
        var items = new JsonArray();
        int index = 0;
        for (var item : entries.getAsJsonArray())
        {
            String prefix = "transactions/" + index++ + "/";
            if (!item.isJsonObject())
            {
                errors.add(new FieldError(prefix, "invalid-type", "Expected a transaction object"));
                continue;
            }
            try
            {
                var change = prepare(client, item.getAsJsonObject());
                var uuid = change.result().uuid();
                if (!ids.add(uuid))
                    errors.add(new FieldError(prefix + "uuid", "duplicate", "Duplicate UUID in batch"));
                changes.add(change);
                pairs.add(change.pair());
                items.add(uuid);
            }
            catch (ApiException e)
            {
                if (e.getErrors().isEmpty())
                    errors.add(new FieldError(prefix, "invalid-value", e.getMessage()));
                for (var error : e.getErrors())
                    errors.add(new FieldError(prefix + error.field(), error.code(), error.message()));
            }
        }
        if (!errors.isEmpty())
            throw ApiException.validation(errors);

        TransactionChecks.checkHoldings(List.of(), pairs);
        var result = new JsonObject();
        if (dryRun.getAsBoolean())
        {
            result.addProperty("previewId", TransactionPreview.remember(client, entries));
            var preview = new JsonArray();
            for (var change : changes)
                preview.add(change.result().entity());
            result.add("items", preview);
        }
        else
        {
            TransactionPreview.consume(client, entries, body.get("previewId"));
            int applied = 0;
            try
            {
                for (var change : changes)
                {
                    change.insert();
                    applied++;
                }
            }
            catch (RuntimeException e)
            {
                for (int i = applied - 1; i >= 0; i--)
                    changes.get(i).undo();
                throw e;
            }
            client.markDirty();
        }

        result.addProperty("dryRun", dryRun.getAsBoolean());
        result.addProperty("created", dryRun.getAsBoolean() ? 0 : changes.size());
        result.add("uuids", items);
        return result;
    }
}
