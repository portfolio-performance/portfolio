package name.abuchen.portfolio.rest.internal;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import name.abuchen.portfolio.model.Client;

/** One short-lived preview per open client. A reopened file has a new client. */
@SuppressWarnings("nls")
record TransactionPreview(String id, Instant expires, String input, List<Stamp> revision)
{
    private static final Map<Client, TransactionPreview> PREVIEWS = Collections.synchronizedMap(new WeakHashMap<>());

    record Stamp(String owner, String id, Instant updatedAt)
    {}

    private static List<Stamp> revision(Client client)
    {
        var stamps = new ArrayList<Stamp>();
        for (var account : client.getAccounts())
        {
            stamps.add(new Stamp("cash", account.getUUID(), account.getUpdatedAt()));
            for (var tx : account.getTransactions())
                stamps.add(new Stamp(account.getUUID(), tx.getUUID(), tx.getUpdatedAt()));
        }
        for (var portfolio : client.getPortfolios())
        {
            stamps.add(new Stamp("portfolio", portfolio.getUUID(), portfolio.getUpdatedAt()));
            for (var tx : portfolio.getTransactions())
                stamps.add(new Stamp(portfolio.getUUID(), tx.getUUID(), tx.getUpdatedAt()));
        }
        for (var instrument : client.getSecurities())
            stamps.add(new Stamp("instrument", instrument.getUUID(), instrument.getUpdatedAt()));
        return stamps;
    }

    // JSON object order is immaterial, but double-based numeric equality loses precision.
    private static JsonElement ordered(JsonElement input)
    {
        if (input.isJsonArray())
        {
            var out = new JsonArray();
            input.getAsJsonArray().forEach(item -> out.add(ordered(item)));
            return out;
        }
        if (input.isJsonObject())
        {
            var out = new JsonObject();
            var fields = input.getAsJsonObject();
            fields.keySet().stream().sorted().forEach(key -> out.add(key, ordered(fields.get(key))));
            return out;
        }
        return input;
    }

    static String remember(Client client, JsonElement entries)
    {
        var id = UUID.randomUUID().toString();
        PREVIEWS.put(client, new TransactionPreview(id, Instant.now().plus(Duration.ofMinutes(15)),
                        ordered(entries).toString(), revision(client)));
        return id;
    }

    static void consume(Client client, JsonElement entries, JsonElement id)
    {
        var preview = PREVIEWS.get(client);
        if (preview == null || id == null || !id.isJsonPrimitive() || !id.getAsJsonPrimitive().isString()
                        || !preview.id.equals(id.getAsString()) || !Instant.now().isBefore(preview.expires)
                        || !preview.input.equals(ordered(entries).toString()) || !preview.revision.equals(revision(client))
                        || !PREVIEWS.remove(client, preview))
            throw ApiException.conflict("stale-preview", "Run a fresh preview for this file and these transactions",
                            null, List.of());
    }
}
