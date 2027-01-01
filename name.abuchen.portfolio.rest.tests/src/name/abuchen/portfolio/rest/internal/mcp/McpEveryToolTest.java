package name.abuchen.portfolio.rest.internal.mcp;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.junit.TaxonomyBuilder;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Watchlist;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.rest.ApiRoutes;
import name.abuchen.portfolio.rest.ClientStore;
import name.abuchen.portfolio.rest.FileAccessRegistry;
import name.abuchen.portfolio.rest.PairingService;
import name.abuchen.portfolio.rest.internal.Request;
import name.abuchen.portfolio.rest.internal.Router;
import name.abuchen.portfolio.rest.testsupport.FakeHost;

/**
 * Calls every tool once the way a client does. The drift tests compare the
 * catalog with the routes; only a call shows that an argument arrives where it
 * is read.
 */
@SuppressWarnings("nls")
public class McpEveryToolTest
{
    private static final String FILE = "/tmp/every-tool.portfolio";

    private IEclipsePreferences node;
    private Router router;

    /** tool to its arguments without the file, and a text the answer has to hold */
    private final Map<String, String[]> calls = new LinkedHashMap<>();

    @Before
    public void setUp()
    {
        var client = new Client();
        var held = new SecurityBuilder().addPrice("2024-01-02", Values.Quote.factorize(100))
                        .addPrice("2024-06-03", Values.Quote.factorize(120)).addTo(client);
        held.setName("Held");
        var unused = new SecurityBuilder().addTo(client);
        unused.setName("Unused");
        var account = new AccountBuilder().deposit_("2024-01-02", Values.Amount.factorize(2000)).addTo(client);
        account.setName("Cash");
        var portfolio = new PortfolioBuilder(account).buy(held, "2024-01-02", Values.Share.factorize(10),
                        Values.Amount.factorize(1000)).addTo(client);
        portfolio.setName("Depot");
        var watchlist = new Watchlist();
        watchlist.setName("Core");
        client.addWatchlist(watchlist);
        var taxonomy = new TaxonomyBuilder().addClassification("equity").addClassification("bonds").addTo(client);

        var period = "'openingDate':'2024-01-31','closingDate':'2024-06-30'";
        var tree = "'taxonomy':'" + taxonomy.getId() + "'";
        var one = "'uuid':'" + held.getUUID() + "'";

        expect("pp_list_instruments", "'query':'Held'", held.getUUID());
        expect("pp_get_instrument", one, "Held");
        expect("pp_list_attribute_types", "", "logo");
        expect("pp_list_instrument_prices", one + ",'from':'2024-06-01'", "2024-06-03");
        expect("pp_list_cash_accounts", "", "Cash");
        expect("pp_get_cash_account", "'uuid':'" + account.getUUID() + "'", "Cash");
        expect("pp_list_investment_accounts", "", account.getUUID());
        expect("pp_get_investment_account", "'uuid':'" + portfolio.getUUID() + "'", "Depot");
        expect("pp_get_file_info", "", "\"instruments\":2");
        expect("pp_list_watchlists", "", "Core");
        expect("pp_list_investment_plans", "", "no investment plans");
        expect("pp_list_holdings", "'date':'2024-06-30'", "2200");
        expect("pp_list_taxonomies", tree, "equity");
        expect("pp_get_overall_performance", period, "\"closingValue\":2200");
        expect("pp_list_performance_series", period + ",'step':'week'", "\"2024-06-30\",2200");
        expect("pp_get_category_performance", period + ",'class':'equity'", "\"assignedCount\":0");
        expect("pp_list_instrument_performance", period, "Held");
        expect("pp_get_instrument_performance", period + "," + one, "Held");
        expect("pp_list_transactions", "'type':'DEPOSIT'", "2000");
        expect("pp_list_trades", "'status':['open']", "Held");
        expect("pp_list_instrument_trades", one, "Held");

        expect("pp_create_instrument", "'name':'New','currencyCode':'EUR'", "New");
        expect("pp_update_instrument", one + ",'note':'changed'", "changed");
        expect("pp_delete_instrument", "'uuid':'" + unused.getUUID() + "'", "Unused");
        expect("pp_update_quotes", "'scope':'active'", "\"started\":true");
        expect("pp_create_cash_account", "'name':'New cash'", "New cash");
        expect("pp_create_investment_account",
                        "'name':'New depot','referenceCashAccount':'" + account.getUUID() + "'", "New depot");
        expect("pp_create_watchlist", "'name':'New list'", "New list");
        expect("pp_update_watchlist", "'name':'Core','add':['" + held.getUUID() + "']", "\"added\":1");
        expect("pp_delete_watchlist", "'name':'Core'", "\"deleted\":true");
        expect("pp_create_taxonomy", "'name':'Regions','content':{'categories':[{'name':'Europe'}]}", "Regions");
        expect("pp_import_taxonomy", tree + ",'content':{'categories':[{'name':'cash'}]}", "\"created\":1");
        expect("pp_create_class", tree + ",'name':'New class'", "New class");
        expect("pp_update_class", tree + ",'class':'bonds','name':'Fixed income'", "Fixed income");
        expect("pp_assign_vehicle", tree + ",'class':'bonds','vehicle':'" + held.getUUID() + "','weight':0.5",
                        "\"assignedAfter\":1");
        expect("pp_unassign_vehicle", tree + ",'class':'bonds','vehicle':'" + held.getUUID() + "'",
                        "\"assignedAfter\":0");
        expect("pp_delete_class", tree + ",'class':'bonds'", "Fixed income");

        node = InstanceScope.INSTANCE.getNode("rest-test-" + UUID.randomUUID());
        var registry = new FileAccessRegistry(node);
        registry.setEnabled(FILE, true);
        registry.setAlias(FILE, "sample");
        var host = new FakeHost(List.of(new FakeHost.FakeOpenFile(FILE, "mcp", client)));
        router = ApiRoutes.create(registry, host,
                        new PairingService(new ClientStore(Path.of("target", "unused-client-store")), host));
    }

    @After
    public void tearDown() throws Exception
    {
        node.removeNode();
    }

    private void expect(String tool, String arguments, String answer)
    {
        var all = "{'file':'sample'" + (arguments.isEmpty() ? "" : "," + arguments) + "}";
        calls.put(tool, new String[] { all.replace('\'', '"'), answer });
    }

    /** a new tool needs an example here */
    @Test
    public void testEveryToolHasACall()
    {
        var tools = new TreeSet<String>();
        McpTools.all().forEach(tool -> tools.add(tool.name()));
        var called = new TreeSet<>(calls.keySet());
        called.add("pp_list_files"); // takes no file, see McpToolCallTest

        assertThat(called, is(tools));
    }

    @Test
    public void testEveryToolAnswersWhatItWasAskedFor()
    {
        for (var call : calls.entrySet())
        {
            var result = call(call.getKey(), call.getValue()[0]);
            var text = result.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString();

            assertThat(call.getKey() + ": " + text, result.has("isError"), is(false));
            assertThat(call.getKey(), text, containsString(call.getValue()[1]));
        }
    }

    private JsonObject call(String tool, String arguments)
    {
        var body = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool
                        + "\",\"arguments\":" + arguments + "}}";
        var response = McpEndpoint.handle(router, new Request("POST", "/mcp", Map.of(), Map.of(),
                        body.getBytes(StandardCharsets.UTF_8), Request.Authorization.VALID, null));
        return JsonParser.parseString(new String(response.body(), StandardCharsets.UTF_8)).getAsJsonObject()
                        .getAsJsonObject("result");
    }
}
