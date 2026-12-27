package name.abuchen.portfolio.rest;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ClientFactory;
import name.abuchen.portfolio.model.SaveFlag;
import name.abuchen.portfolio.rest.spi.OpenFile;
import name.abuchen.portfolio.rest.testsupport.FakeHost;
import name.abuchen.portfolio.rest.testsupport.FakeHost.FakeOpenFile;
import name.abuchen.portfolio.rest.testsupport.MemoryPreferences;

@SuppressWarnings("nls")
public class TransactionHttpTest
{
    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private static final String TOKEN = "test-token";
    private static final String TRANSACTIONS = "/v1/files/sample/transactions";

    private final FileAccessRegistry registry = new FileAccessRegistry(new MemoryPreferences());
    private final List<OpenFile> files = new CopyOnWriteArrayList<>();
    private final FakeHost host = new FakeHost(files);
    private final Client client = new Client();
    private final String eur = new AccountBuilder("EUR").addTo(client).getUUID();
    private final String usd = new AccountBuilder("USD").addTo(client).getUUID();
    private final String feeId = UUID.randomUUID().toString();
    private final HttpClient http = HttpClient.newHttpClient();
    private RestApiServer server;

    @Before
    public void setUp() throws Exception
    {
        open("sample", client);
        var store = new ClientStore(tempFolder.getRoot().toPath().resolve("clients"));
        var router = ApiRoutes.create(registry, host, new PairingService(store, host));
        server = new RestApiServer(0, TOKEN::equals, router);
        server.start();
    }

    @After
    public void tearDown()
    {
        if (server != null)
            server.stop();
        http.close();
    }

    private void open(String alias, Client data)
    {
        var path = tempFolder.getRoot().toPath().resolve(alias + ".portfolio").toString();
        files.add(new FakeOpenFile(path, alias, data));
        registry.setAlias(path, alias);
        registry.setEnabled(path, true);
    }

    private JsonObject send(String path, String body, boolean authenticated, int status) throws Exception
    {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.getPort() + path));
        if (authenticated)
            request.header("Authorization", "Bearer " + TOKEN);
        if (body != null)
            request.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));

        var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.body(), response.statusCode(), is(status));
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    private String call(String tool, String file, String arguments, boolean authenticated, boolean error) throws Exception
    {
        var params = JsonParser.parseString(arguments).getAsJsonObject();
        params.addProperty("file", file);
        var body = """
                        {"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"%s","arguments":%s}}
                        """.formatted(tool, params);
        var result = send("/mcp", body, authenticated, 200).getAsJsonObject("result");
        var text = result.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString();
        assertThat(text, result.has("isError") && result.get("isError").getAsBoolean(), is(error));
        return text;
    }

    private String fee()
    {
        return """
                        {"uuid":"%s","type":"fees","date":"2025-03-05","account":"%s",
                         "amount":{"value":2.25,"currency":"USD"},"source":"fee.pdf"}
                        """.formatted(feeId, usd);
    }

    @Test
    public void testRefusedWritesLeaveBothFilesUnchanged() throws Exception
    {
        var other = new Client();
        new AccountBuilder("USD").addTo(other);
        open("other", other);

        assertRefused("sample", false, 401, "access token");
        assertRefused("other", true, 422, "account");
        registry.setEnabled(files.get(1).getPath(), false);
        assertRefused("other", true, 404, "not sharing a file");
        host.setUserEditing(true);
        assertRefused("sample", true, 423, "dialog open");

        assertThat(client.getAllTransactions().isEmpty(), is(true));
        assertThat(other.getAllTransactions().isEmpty(), is(true));
        assertThat(host.hasAccessedOutsideUIThread(), is(false));
    }

    private void assertRefused(String file, boolean authenticated, int status, String reason) throws Exception
    {
        var problem = send("/v1/files/" + file + "/transactions", fee(), authenticated, status);
        assertThat(problem.get("status").getAsInt(), is(status));
        assertThat(call("pp_create_transaction", file, fee(), authenticated, true), containsString(reason));
    }

    @Test
    public void testLinkedTransactionsSurviveXmlAndBinaryReopen() throws Exception
    {
        var portfolio = new PortfolioBuilder(client.getAccounts().get(1)).addTo(client);
        var security = new SecurityBuilder("USD").addTo(client);
        var fxId = UUID.randomUUID().toString();
        var buyId = UUID.randomUUID().toString();
        var batch = """
                        {"dryRun":false,"transactions":[
                          {"uuid":"%s","type":"transfer","date":"2025-03-03","fromAccount":"%s","toAccount":"%s",
                           "amount":{"value":100,"currency":"EUR"},"toAmount":{"value":125,"currency":"USD"}},
                          {"uuid":"%s","type":"buy","date":"2025-03-04T15:20","account":"%s","portfolio":"%s",
                           "security":"%s","shares":2.5,"amount":{"value":101.5,"currency":"USD"},
                           "fees":{"value":1.5,"currency":"USD"},"grossAmount":{"value":100,"currency":"USD"}}
                        ]}
                        """.formatted(fxId, eur, usd, buyId, usd, portfolio.getUUID(), security.getUUID());
        var request = JsonParser.parseString(batch).getAsJsonObject();
        request.addProperty("dryRun", true);
        var preview = send("/v1/files/sample/transaction-batches", request.toString(), true, 200);
        assertThat(client.getAllTransactions().isEmpty(), is(true));
        request.addProperty("dryRun", false);
        request.add("previewId", preview.get("previewId"));
        var receipt = send("/v1/files/sample/transaction-batches", request.toString(), true, 200);
        assertThat(receipt.get("created").getAsInt(), is(2));
        assertThat(call("pp_create_transaction", "sample", fee(), true, false), containsString(feeId));

        var fx = get(fxId);
        var incoming = get(fx.get("counterUuid").getAsString());
        assertThat(incoming.get("counterUuid").getAsString(), is(fxId));
        assertThat(fx.get("exchangeRate").getAsDouble(), is(0.8));
        assertThat(fx.getAsJsonObject("value").get("value").getAsInt(), is(-100));
        assertThat(incoming.getAsJsonObject("value").get("value").getAsInt(), is(125));
        assertThat(fx.get("forexGrossAmount"), is(incoming.get("value")));

        var buy = get(buyId);
        var debit = get(buy.get("counterUuid").getAsString());
        assertThat(debit.get("counterUuid").getAsString(), is(buyId));
        assertThat(buy.get("shares").getAsDouble(), is(2.5));
        assertThat(buy.getAsJsonObject("grossValue").get("value").getAsInt(), is(100));
        assertThat(buy.getAsJsonObject("fees").get("value").getAsDouble(), is(1.5));
        assertThat(debit.getAsJsonObject("value").get("value").getAsDouble(), is(-101.5));
        var charge = get(feeId);
        assertThat(charge.getAsJsonObject("value").get("value").getAsDouble(), is(-2.25));
        assertThat(charge.get("source").getAsString(), is("fee.pdf"));

        for (var format : List.of(SaveFlag.XML, SaveFlag.BINARY))
        {
            var file = tempFolder.newFile(format == SaveFlag.XML ? "sample.xml" : "sample.portfolio");
            var flags = format == SaveFlag.XML ? EnumSet.of(format) : EnumSet.of(format, SaveFlag.COMPRESSED);
            ClientFactory.saveAs(client, file, null, flags);
            var reopened = ClientFactory.load(file, null, new NullProgressMonitor());
            files.set(0, new FakeOpenFile(files.getFirst().getPath(), "sample", reopened));

            for (var entry : List.of(fx, incoming, buy, debit, charge))
                assertThat(get(entry.get("uuid").getAsString()), is(entry));
            assertThat(send(TRANSACTIONS, null, true, 200).get("total").getAsInt(), is(3));
            assertThat(call("pp_get_transaction", "sample", "{\"uuid\":\"" + buyId + "\"}", true, false),
                            containsString(debit.get("uuid").getAsString()));
            assertThat(reopened.getAccounts().get(0).getCurrentAmount(LocalDateTime.MAX), is(-10000L));
            assertThat(reopened.getAccounts().get(1).getCurrentAmount(LocalDateTime.MAX), is(2125L));
            send(TRANSACTIONS, fee(), true, 409);
        }
    }

    private JsonObject get(String uuid) throws Exception
    {
        return send(TRANSACTIONS + "/" + uuid, null, true, 200);
    }
}
