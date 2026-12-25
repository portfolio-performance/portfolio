package name.abuchen.portfolio.rest.internal;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import java.util.Locale;

import org.junit.Assert;
import org.junit.Test;

import com.google.gson.JsonParser;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Client;

@SuppressWarnings("nls")
public class ReadEndpointsTest
{
    @Test
    public void testSecuritiesListAndGet()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setName("ACME");
        security.setIsin("DE0001234567");

        var list = SecuritiesHandler.list(client).getAsJsonObject();
        assertThat(list.get("items").getAsJsonArray().size(), is(1));

        var single = SecuritiesHandler.get(client, security.getUUID()).getAsJsonObject();
        assertThat(single.get("name").getAsString(), is("ACME"));
        assertThat(single.get("isin").getAsString(), is("DE0001234567"));
        assertThat(single.get("uuid").getAsString(), is(security.getUUID()));
    }

    /** a uuid is case-insensitive on input: one upper-cased on its way still finds its instrument */
    @Test
    public void testAnInstrumentIsFoundByItsUuidInCapitals()
    {
        var client = new Client();
        new SecurityBuilder().addTo(client);
        var wanted = new SecurityBuilder().addTo(client);

        var json = SecuritiesHandler.get(client, wanted.getUUID().toUpperCase(Locale.ROOT)).getAsJsonObject();
        assertThat(json.get("uuid").getAsString(), is(wanted.getUUID()));
    }

    /** a blank value is no value: omitted on instruments and accounts as an unset one is */
    @Test
    public void testABlankNoteIsOmitted()
    {
        var client = new Client();
        var blank = new SecurityBuilder().addTo(client);
        blank.setNote("  ");
        var set = new SecurityBuilder().addTo(client);
        set.setNote("kept");

        var items = SecuritiesHandler.list(client).getAsJsonObject().get("items").getAsJsonArray();
        assertThat(items.get(0).getAsJsonObject().has("note"), is(false));
        assertThat(items.get(1).getAsJsonObject().get("note").getAsString(), is("kept"));

        // the codes as well, while a set value goes out as stored
        var codes = new SecurityBuilder().addTo(client);
        codes.setIsin("");
        codes.setWkn(" ");
        codes.setTickerSymbol("");
        var spaced = new SecurityBuilder().addTo(client);
        spaced.setWkn("A19PCG ");
        items = SecuritiesHandler.list(client).getAsJsonObject().get("items").getAsJsonArray();
        var blankCodes = items.get(2).getAsJsonObject();
        assertThat(blankCodes.has("isin"), is(false));
        assertThat(blankCodes.has("wkn"), is(false));
        assertThat(blankCodes.has("tickerSymbol"), is(false));
        assertThat(items.get(3).getAsJsonObject().get("wkn").getAsString(), is("A19PCG "));

        var account = new name.abuchen.portfolio.model.Account();
        account.setName("Giro");
        account.setCurrencyCode("EUR");
        account.setNote("");
        assertThat(EntityJson.toJson(account).has("note"), is(false));
    }

    /**
     * The retired flag is not part of the API until the naming ("retired" in the
     * model, "deactivated" in the UI) is settled.
     */
    @Test
    public void testRetiredFlagIsNotExposed()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setRetired(true);

        var single = SecuritiesHandler.get(client, security.getUUID()).getAsJsonObject();
        assertThat(single.has("isRetired"), is(false));

        try
        {
            SecuritiesHandler.patch(client, security.getUUID(), JsonParser.parseString("{\"isRetired\":false}") //
                            .getAsJsonObject());
            Assert.fail("expected ApiException");
        }
        catch (ApiException e)
        {
            assertThat(e.getStatus(), is(422));
            assertThat(e.getErrors().get(0).code(), is("unknown-field"));
            assertThat(security.isRetired(), is(true)); // nothing applied
        }
    }

    @Test
    public void testUnknownSecurityUuidIs404()
    {
        try
        {
            SecuritiesHandler.get(new Client(), "no-such-uuid");
            Assert.fail("expected ApiException");
        }
        catch (ApiException e)
        {
            assertThat(e.getStatus(), is(404));
        }
    }

    @Test
    public void testAccountsAndPortfolios()
    {
        var client = new Client();
        var account = new AccountBuilder().addTo(client);
        new PortfolioBuilder(account).addTo(client);

        assertThat(AccountsHandler.list(client).getAsJsonObject().get("items").getAsJsonArray().size(), is(1));

        var portfolios = PortfoliosHandler.list(client).getAsJsonObject().get("items").getAsJsonArray();
        assertThat(portfolios.size(), is(1));
        assertThat(portfolios.get(0).getAsJsonObject().get("referenceCashAccount").getAsString(),
                        is(account.getUUID()));
    }
}
