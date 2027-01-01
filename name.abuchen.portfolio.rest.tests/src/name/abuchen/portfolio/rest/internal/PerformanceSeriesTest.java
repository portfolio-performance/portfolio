package name.abuchen.portfolio.rest.internal;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import com.google.gson.JsonObject;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.money.ExchangeRateProviderFactory;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class PerformanceSeriesTest
{
    private static final String FILE = "series-test";

    /** a position that doubles in February, and a deposit in March */
    private static Client client()
    {
        var client = new Client();
        var security = new SecurityBuilder() //
                        .addPrice("2024-01-02", Values.Quote.factorize(100)) //
                        .addPrice("2024-02-10", Values.Quote.factorize(200)).addTo(client);
        var account = new AccountBuilder().deposit_("2024-01-02", Values.Amount.factorize(1000)) //
                        .deposit_("2024-03-05", Values.Amount.factorize(500)).addTo(client);
        new PortfolioBuilder(account).buy(security, "2024-01-02", Values.Share.factorize(10),
                        Values.Amount.factorize(1000)).addTo(client);
        return client;
    }

    @Test
    public void testOnePointPerMonthAndBothEnds()
    {
        var client = client();
        var items = list(client, null, null, null).getAsJsonArray("items");

        var dates = new java.util.ArrayList<String>();
        items.forEach(item -> dates.add(item.getAsJsonObject().get("date").getAsString()));
        assertThat(dates, is(java.util.List.of("2024-01-15", "2024-01-31", "2024-02-29", "2024-03-20")));

        assertThat(amount(items.get(0).getAsJsonObject(), "totalAssets"), is(1000d));
        assertThat(items.get(0).getAsJsonObject().get("ttwror").getAsDouble(), is(0d));
        assertThat(amount(items.get(2).getAsJsonObject(), "totalAssets"), is(2000d));
        assertThat(items.get(2).getAsJsonObject().get("ttwror").getAsDouble(), closeTo(1d, 1e-8));

        // money paid in raises the assets and not the return
        var last = items.get(3).getAsJsonObject();
        assertThat(amount(last, "totalAssets"), is(2500d));
        assertThat(amount(last, "netDeposits"), is(500d));

        var report = PerformanceHandler.list(client, new ExchangeRateProviderFactory(client), "2024-01-15",
                        "2024-03-20", null, null).getAsJsonObject();
        assertThat(last.get("ttwror").getAsDouble(), closeTo(report.get("ttwror").getAsDouble(), 1e-8));
        assertThat(amount(last, "totalAssets"), is(amount(report.getAsJsonObject("breakdown"), "closingValue")));
    }

    @Test
    public void testDaysComeInPagesWithoutAGap()
    {
        var client = client();
        var days = list(client, "day", null, null).getAsJsonArray("items").size();
        assertThat(days, is(66));

        var seen = 0;
        var deposits = 0d;
        String cursor = "";
        while (cursor != null)
        {
            var page = list(client, "day", cursor, "20");
            for (var item : page.getAsJsonArray("items"))
            {
                seen++;
                deposits += amount(item.getAsJsonObject(), "netDeposits");
            }
            var next = page.getAsJsonObject("page").get("nextCursor");
            cursor = next.isJsonNull() ? null : next.getAsString();
        }
        assertThat(seen, is(days));
        assertThat(deposits, is(500d));
    }

    @Test
    public void testAnUnknownStepAndACursorOfAnotherStepAreRefused()
    {
        var client = client();
        assertThat(assertThrows(ApiException.class, () -> list(client, "year", null, null)).getErrors().get(0).field(),
                        is("step"));

        var cursor = list(client, "day", null, "5").getAsJsonObject("page").get("nextCursor").getAsString();
        assertThat(assertThrows(ApiException.class, () -> list(client, "month", cursor, null)).getErrors().get(0)
                        .field(), is("cursor"));
    }

    @Test
    public void testAPeriodBeforeTheFirstBookingHasNoReturn()
    {
        var items = PerformanceSeriesHandler
                        .list(client(), FILE, new ExchangeRateProviderFactory(client()), "2020-01-01", "2020-02-01",
                                        null, null, null, null)
                        .getAsJsonObject().getAsJsonArray("items");
        assertThat(items.get(0).getAsJsonObject().get("ttwror").isJsonNull(), is(true));
    }

    private static JsonObject list(Client client, String step, String cursor, String limit)
    {
        return PerformanceSeriesHandler.list(client, FILE, new ExchangeRateProviderFactory(client), "2024-01-15",
                        "2024-03-20", step, null, cursor, limit).getAsJsonObject();
    }

    private static double amount(JsonObject json, String field)
    {
        return json.getAsJsonObject(field).get("value").getAsDouble();
    }
}
