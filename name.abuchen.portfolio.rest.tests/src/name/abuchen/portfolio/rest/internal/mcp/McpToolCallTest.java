package name.abuchen.portfolio.rest.internal.mcp;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.rest.ApiRoutes;
import name.abuchen.portfolio.rest.ClientStore;
import name.abuchen.portfolio.rest.FileAccessRegistry;
import name.abuchen.portfolio.rest.PairingService;
import name.abuchen.portfolio.rest.internal.Request;
import name.abuchen.portfolio.rest.internal.Router;
import name.abuchen.portfolio.rest.testsupport.FakeHost;

/**
 * What a tool call does short of the wire: the arguments it insists on, the
 * route it reaches, and what it says when the API's own answer would mislead.
 */
@SuppressWarnings("nls")
public class McpToolCallTest
{
    private static final String FILE = "/tmp/mcp-call.portfolio";

    private IEclipsePreferences node;
    private Router router;
    private Client client;
    private Security security;
    private String fileId;

    @Before
    public void setUp()
    {
        client = new Client();
        security = new SecurityBuilder().addTo(client);
        security.setName("ACME");

        node = InstanceScope.INSTANCE.getNode("rest-test-" + UUID.randomUUID());
        var registry = new FileAccessRegistry(node);
        registry.setEnabled(FILE, true);
        registry.setAlias(FILE, "sample");
        fileId = registry.byPath(FILE).orElseThrow().uuid();

        var host = new FakeHost(List.of(new FakeHost.FakeOpenFile(FILE, "mcp", client)));
        router = ApiRoutes.create(registry, host,
                        new PairingService(new ClientStore(Path.of("target", "unused-client-store")), host));
    }

    @After
    public void tearDown() throws Exception
    {
        node.removeNode();
    }

    @Test
    public void testAFileIsAddressableByAliasAsWellAsById()
    {
        assertThat(text(call("pp_list_instruments", "{\"file\":\"sample\"}")), containsString("ACME"));
        assertThat(text(call("pp_list_instruments", "{\"file\":\"" + fileId + "\"}")), containsString("ACME"));
    }

    /** handed back inline, so the model recovers in this call rather than spending a turn */
    @Test
    public void testAMissingFileAnswersWithTheFilesThemselves()
    {
        var result = call("pp_list_instruments", "{}");

        assertThat(isError(result), is(true));
        assertThat(text(result), containsString("no default file"));
        assertThat(text(result), containsString("sample"));
    }

    @Test
    public void testAnUnknownToolIsATooErrorNotAProtocolError()
    {
        var result = call("pp_list_kittens", "{}");

        assertThat(isError(result), is(true));
        assertThat(text(result), containsString("tools/list"));
    }

    /** ignoring a misspelled argument would answer a question nobody asked */
    @Test
    public void testAnUnknownArgumentIsRefusedWithTheAcceptedNames()
    {
        var result = call("pp_list_holdings", "{\"file\":\"sample\",\"Date\":\"2026-01-01\"}");

        assertThat(isError(result), is(true));
        assertThat(text(result), containsString("`Date`"));
        assertThat(text(result), containsString("did you mean `date`"));
    }

    /** every 404 is byte-identical, so the file list is what tells the two apart */
    @Test
    public void testAnUnknownFileAndAnUnknownEntityAreToldApart()
    {
        var unknownFile = text(call("pp_get_instrument", "{\"file\":\"nope\",\"uuid\":\"" + security.getUUID() + "\"}"));
        assertThat(unknownFile, containsString("not sharing a file called `nope`"));
        assertThat(unknownFile, containsString("These files are available"));

        var unknownEntity = text(call("pp_get_instrument", "{\"file\":\"sample\",\"uuid\":\"no-such-uuid\"}"));
        assertThat(unknownEntity, containsString("The file is shared"));
        assertThat(unknownEntity, containsString("will not start working"));
    }

    @Test
    public void testAWriteSaysItIsNotSavedToDisk()
    {
        var result = call("pp_update_instrument",
                        "{\"file\":\"sample\",\"uuid\":\"" + security.getUUID() + "\",\"note\":\"seen\"}");

        assertThat(isError(result), is(false));
        assertThat(security.getNote(), is("seen"));
        assertThat(text(result), containsString("not saved to disk"));
    }

    /** a merge patch clears a field when given null, which absent must not do */
    @Test
    public void testAnExplicitNullClearsAndAnAbsentArgumentDoesNot()
    {
        security.setIsin("DE0001234567");
        security.setWkn("123456");

        call("pp_update_instrument", "{\"file\":\"sample\",\"uuid\":\"" + security.getUUID() + "\",\"isin\":null}");

        assertThat(security.getIsin(), is((String) null));
        assertThat(security.getWkn(), is("123456"));
    }

    @Test
    public void testADeleteHasNoPayloadButStillSaysItIsNotSaved()
    {
        var result = call("pp_delete_instrument",
                        "{\"file\":\"sample\",\"uuid\":\"" + security.getUUID() + "\"}");

        assertThat(isError(result), is(false));
        assertThat(text(result), containsString("returned nothing to show"));
        assertThat(text(result), containsString("not saved to disk"));
        assertThat(client.getSecurities().size(), is(0));
    }

    /** an array query argument is comma-joined, which is how the API spells it */
    @Test
    public void testAnArrayArgumentReachesTheRouteAsOneCommaJoinedParameter()
    {
        var result = call("pp_list_trades", "{\"file\":\"sample\",\"status\":[\"open\",\"closed\"]}");

        assertThat(isError(result), is(false));
        assertThat(text(result), containsString("items"));
    }

    /** the model must not be able to reach the operations that are not tools */
    @Test
    public void testThePairingAndSpecificationOperationsAreUnreachable()
    {
        for (String name : List.of("pp_get_openapi_document", "pp_create_pairing_request", "pp_poll_pairing_request"))
            assertThat(name, isError(call(name, "{}")), is(true));
    }

    /** an unmarked truncation is read as a complete answer */
    @Test
    public void testAnOversizedResultIsTruncatedWithAMarker()
    {
        for (int ii = 0; ii < 200; ii++)
            new SecurityBuilder().addTo(client).setName("ACME " + ii + " " + "x".repeat(600));

        var result = call("pp_list_instruments", "{\"file\":\"sample\"}");

        assertThat(text(result).length(), is(McpEndpoint.MAX_RESULT_CHARS));
        assertThat(text(result), containsString("TRUNCATED"));
        assertThat(text(result), containsString("ask for a narrower question"));
    }

    /** and an ordinary portfolio stays well below the cap */
    @Test
    public void testAnOrdinaryResultIsNotTruncated()
    {
        assertThat(text(call("pp_list_instruments", "{\"file\":\"sample\"}")), not(containsString("TRUNCATED")));
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    private JsonObject booking(String type, String day)
    {
        if (client.getAccounts().isEmpty())
            new AccountBuilder("EUR").addTo(client);
        var body = new JsonObject();
        body.addProperty("uuid", UUID.randomUUID().toString());
        body.addProperty("type", type);
        body.addProperty("account", client.getAccounts().getFirst().getUUID());
        body.addProperty("date", day);
        body.addProperty("source", "synthetic.pdf");
        body.add("amount", JsonParser.parseString("{\"value\":42.05,\"currency\":\"EUR\"}"));
        return body;
    }

    private JsonObject invoke(String tool, JsonObject body)
    {
        var input = body.deepCopy();
        input.addProperty("file", "sample");
        return call(tool, input.toString());
    }

    private String previewId;

    private JsonObject batch(boolean preview, JsonObject... items)
    {
        var body = new JsonObject();
        var rows = new JsonArray();
        for (var item : items)
            rows.add(item);
        body.add("transactions", rows);
        body.addProperty("dryRun", preview);
        if (!preview && previewId != null)
            body.addProperty("previewId", previewId);
        var result = invoke("pp_apply_transactions", body);
        if (preview && !isError(result))
            previewId = JsonParser.parseString(text(result).split("\n", 2)[0]).getAsJsonObject().get("previewId").getAsString();
        return result;
    }

    @Test
    public void testBatchReceiptAndRetryAfterLostResponse()
    {
        var deposit = booking("deposit", "2026-03-01");
        var fee = booking("fees", "2026-03-02");
        var preview = batch(true, deposit, fee);
        assertThat(text(preview), containsString("Preview only"));
        assertThat(text(preview), not(containsString("not saved to disk")));
        assertThat(client.getAllTransactions().isEmpty(), is(true));

        var receipt = batch(false, deposit, fee);
        assertThat(text(receipt), containsString("\"created\":2"));
        assertThat(text(receipt), containsString("not saved to disk"));
        assertThat(text(receipt), containsString(fee.get("uuid").getAsString()));
        assertThat(isError(batch(false, deposit, fee)), is(true));
        assertThat(client.getAllTransactions().size(), is(2));
    }

    @Test
    public void testDuplicateOrInvalidMemberLeavesNoPartialBatch()
    {
        var deposit = booking("deposit", "2026-01-15");
        var fee = booking("fees", "2026-01-16");
        assertThat(isError(batch(false, deposit, fee, deposit)), is(true));
        fee.getAsJsonObject("amount").addProperty("value", -5);
        assertThat(isError(batch(false, deposit, fee)), is(true));
        assertThat(isError(call("pp_apply_transactions", "{\"file\":\"sample\",\"transactions\":[" + deposit + "]}")), is(true));
        assertThat(isError(call("pp_apply_transactions",
                        "{\"file\":\"sample\",\"dryRun\":\"false\",\"transactions\":[" + deposit + "]}")), is(true));
        assertThat(client.getAllTransactions().isEmpty(), is(true));
    }

    @Test
    public void testPreviewBindsAllValuesAndCurrentState()
    {
        var deposit = booking("deposit", "2026-03-01");
        assertThat(isError(batch(false, deposit)), is(true));
        assertThat(isError(batch(true, deposit)), is(false));
        var amended = deposit.deepCopy();
        amended.addProperty("date", "2026-03-02");
        assertThat(isError(batch(false, amended)), is(true));
        assertThat(client.getAllTransactions().isEmpty(), is(true));
        assertThat(isError(batch(true, deposit)), is(false));
        assertThat(isError(invoke("pp_create_transaction", booking("fees", "2026-03-05"))), is(false));
        assertThat(isError(batch(false, deposit)), is(true));
        assertThat(client.getAllTransactions().size(), is(1));
    }

    @Test
    public void testStoredTransactionLifecycle()
    {
        var deposit = booking("deposit", "2026-03-01");
        var ref = new JsonObject();
        ref.add("uuid", deposit.get("uuid"));
        assertThat(isError(invoke("pp_create_transaction", deposit)), is(false));
        assertThat(isError(invoke("pp_create_transaction", deposit)), is(true));
        assertThat(text(invoke("pp_get_transaction", ref)), containsString("synthetic.pdf"));

        deposit.addProperty("note", "corrected");
        assertThat(isError(invoke("pp_replace_transaction", deposit)), is(false));
        assertThat(text(invoke("pp_get_transaction", ref)), containsString("corrected"));
        assertThat(client.getAccounts().getFirst().getTransactions().getFirst().getAmount(), is(4205L));
        assertThat(isError(invoke("pp_delete_transaction", ref)), is(false));
        assertThat(client.getAllTransactions().isEmpty(), is(true));
        assertThat(isError(invoke("pp_get_transaction", ref)), is(true));
    }

    @Test
    public void testPageFiltersIncludeBothDays()
    {
        var first = booking("interest", "2026-03-01");
        var last = booking("deposit", "2026-03-31T23:59");
        var excluded = booking("removal", "2026-04-01");
        assertThat(isError(batch(true, first, last, excluded)), is(false));
        assertThat(isError(batch(false, first, last, excluded)), is(false));

        var filter = new JsonObject();
        filter.addProperty("from", "2026-03-01");
        filter.addProperty("to", "2026-03-31");
        filter.addProperty("limit", 1);
        filter.add("account", first.get("account"));
        var result = text(invoke("pp_list_transactions", filter));
        assertThat(result, containsString("\"total\":2"));
        assertThat(result, containsString("\"nextOffset\":1"));
        assertThat(result, containsString(last.get("uuid").getAsString()));
        filter.addProperty("offset", 1);
        result = text(invoke("pp_list_transactions", filter));
        assertThat(result, not(containsString("nextOffset")));
        assertThat(result, containsString(first.get("uuid").getAsString()));
        filter.addProperty("limit", 0);
        assertThat(isError(invoke("pp_list_transactions", filter)), is(true));
    }

    @Test
    public void testCrossDayShortfallAndPairedTransactions()
    {
        var buy = booking("buy", "2026-02-04");
        var cash = client.getAccounts().getFirst();
        var portfolio = new PortfolioBuilder(cash).addTo(client);
        security.setCurrencyCode("EUR");
        buy.addProperty("security", security.getUUID());
        buy.addProperty("portfolio", portfolio.getUUID());
        buy.addProperty("shares", 1);
        var sale = buy.deepCopy();
        sale.addProperty("uuid", UUID.randomUUID().toString());
        sale.addProperty("type", "sell");
        sale.addProperty("date", "2026-02-03");
        assertThat(isError(batch(false, buy, sale)), is(true));
        assertThat(client.getAllTransactions().isEmpty(), is(true));
        sale.addProperty("date", "2026-02-05");
        assertThat(isError(batch(true, sale, buy)), is(false));
        assertThat(isError(batch(false, sale, buy)), is(false));
        assertThat(portfolio.getTransactions().size(), is(2));
        assertThat(cash.getTransactions().size(), is(2));
        assertThat(isError(call("pp_delete_transaction", "{\"file\":\"sample\",\"uuid\":" + buy.get("uuid") + "}")), is(true));
        assertThat(cash.getTransactions().size(), is(2));
    }

    @Test
    public void testInstrumentCreationDoesNotDuplicateIdentifiers()
    {
        var input = new JsonObject();
        input.addProperty("name", "Synthetic");
        input.addProperty("currencyCode", "EUR");
        input.addProperty("isin", "NotAnIsin");
        assertThat(isError(invoke("pp_create_instrument", input)), is(true));
        input.remove("isin");
        input.addProperty("tickerSymbol", "EXAMPLE");
        assertThat(isError(invoke("pp_create_instrument", input)), is(false));
        input.addProperty("name", "Same ticker");
        assertThat(isError(invoke("pp_create_instrument", input)), is(true));
        assertThat(client.getSecurities().size(), is(2));
    }

    private JsonObject call(String tool, String arguments)
    {
        return resultOf("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool
                        + "\",\"arguments\":" + arguments + "}}");
    }

    private JsonObject resultOf(String body)
    {
        var request = new Request("POST", "/mcp", Map.of(), Map.of(), body.getBytes(StandardCharsets.UTF_8),
                        Request.Authorization.VALID, null);
        var response = McpEndpoint.handle(router, request);
        return JsonParser.parseString(new String(response.body(), StandardCharsets.UTF_8)).getAsJsonObject()
                        .getAsJsonObject("result");
    }

    private static boolean isError(JsonObject result)
    {
        return result.has("isError") && result.get("isError").getAsBoolean();
    }

    private static String text(JsonObject result)
    {
        return result.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString();
    }
}
