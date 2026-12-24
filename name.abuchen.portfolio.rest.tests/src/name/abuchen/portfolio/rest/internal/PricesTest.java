package name.abuchen.portfolio.rest.internal;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.time.LocalDate;
import java.util.Arrays;

import org.junit.Assert;
import org.junit.Test;

import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.LatestSecurityPrice;
import name.abuchen.portfolio.model.SecurityPrice;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class PricesTest
{
    @Test
    public void testListsAllHistoricalPricesAscending()
    {
        var client = new Client();
        var security = new SecurityBuilder("USD") //
                        .addPrice("2026-01-03", Values.Quote.factorize(103.5)) //
                        .addPrice("2026-01-01", Values.Quote.factorize(100)) //
                        .addPrice("2026-01-02", Values.Quote.factorize(101.25)) //
                        .addTo(client);
        security.setName("ACME");

        var response = PricesHandler.list(client, security.getUUID(), null, null, null).getAsJsonObject();

        assertThat(response.get("uuid").getAsString(), is(security.getUUID()));
        assertThat(response.get("name").getAsString(), is("ACME"));
        assertThat(response.get("currencyCode").getAsString(), is("USD"));
        assertThat(response.get("totalCount").getAsInt(), is(3));
        assertThat(response.has("latest"), is(false));

        var items = response.getAsJsonArray("items");
        assertThat(items.size(), is(3));
        assertThat(items.get(0).getAsJsonObject().get("date").getAsString(), is("2026-01-01"));
        assertThat(items.get(0).getAsJsonObject().get("value").getAsDouble(), is(100d));
        assertThat(items.get(1).getAsJsonObject().get("date").getAsString(), is("2026-01-02"));
        assertThat(items.get(1).getAsJsonObject().get("value").getAsDouble(), is(101.25d));
        assertThat(items.get(2).getAsJsonObject().get("date").getAsString(), is("2026-01-03"));
        assertThat(items.get(2).getAsJsonObject().get("value").getAsDouble(), is(103.5d));
    }

    @Test
    public void testDateRangeIsInclusiveAndSupportsSingleDay()
    {
        var client = new Client();
        var security = new SecurityBuilder("EUR") //
                        .addPrice("2026-01-01", Values.Quote.factorize(10)) //
                        .addPrice("2026-01-02", Values.Quote.factorize(20)) //
                        .addPrice("2026-01-03", Values.Quote.factorize(30)) //
                        .addPrice("2026-01-04", Values.Quote.factorize(40)) //
                        .addTo(client);

        var range = PricesHandler.list(client, security.getUUID(), "2026-01-02", "2026-01-03", null).getAsJsonObject();
        assertThat(range.get("totalCount").getAsInt(), is(2));
        var items = range.getAsJsonArray("items");
        assertThat(items.size(), is(2));
        assertThat(items.get(0).getAsJsonObject().get("date").getAsString(), is("2026-01-02"));
        assertThat(items.get(1).getAsJsonObject().get("date").getAsString(), is("2026-01-03"));

        var singleDay = PricesHandler.list(client, security.getUUID(), "2026-01-02", "2026-01-02", null)
                        .getAsJsonObject();
        assertThat(singleDay.get("totalCount").getAsInt(), is(1));
        assertThat(singleDay.getAsJsonArray("items").size(), is(1));
        assertThat(singleDay.getAsJsonArray("items").get(0).getAsJsonObject().get("value").getAsDouble(), is(20d));
    }

    @Test
    public void testLimitReturnsMostRecentMatchingEntriesAndReportsTotalCount()
    {
        var client = new Client();
        var security = new SecurityBuilder("EUR") //
                        .addPrice("2026-01-01", Values.Quote.factorize(10)) //
                        .addPrice("2026-01-02", Values.Quote.factorize(20)) //
                        .addPrice("2026-01-03", Values.Quote.factorize(30)) //
                        .addPrice("2026-01-04", Values.Quote.factorize(40)) //
                        .addTo(client);

        var endLimited = PricesHandler.list(client, security.getUUID(), null, "2026-01-03", "2").getAsJsonObject();
        assertThat(endLimited.get("totalCount").getAsInt(), is(3));
        var items = endLimited.getAsJsonArray("items");
        assertThat(items.size(), is(2));
        assertThat(items.get(0).getAsJsonObject().get("date").getAsString(), is("2026-01-02"));
        assertThat(items.get(1).getAsJsonObject().get("date").getAsString(), is("2026-01-03"));

        var startLimited = PricesHandler.list(client, security.getUUID(), "2026-01-02", null, "2").getAsJsonObject();
        assertThat(startLimited.get("totalCount").getAsInt(), is(3));
        var startItems = startLimited.getAsJsonArray("items");
        assertThat(startItems.size(), is(2));
        assertThat(startItems.get(0).getAsJsonObject().get("date").getAsString(), is("2026-01-03"));
        assertThat(startItems.get(1).getAsJsonObject().get("date").getAsString(), is("2026-01-04"));

        var largerLimit = PricesHandler.list(client, security.getUUID(), null, null, "10").getAsJsonObject();
        assertThat(largerLimit.get("totalCount").getAsInt(), is(4));
        assertThat(largerLimit.getAsJsonArray("items").size(), is(4));
    }

    @Test
    public void testUnsortedAndDateLessStoredPricesAreHandledSafely()
    {
        var prices = Arrays.asList( //
                        new SecurityPrice(LocalDate.of(2026, 1, 3), Values.Quote.factorize(30)), //
                        null, //
                        new SecurityPrice(), //
                        new SecurityPrice(LocalDate.of(2026, 1, 1), Values.Quote.factorize(10)), //
                        new SecurityPrice(LocalDate.of(2026, 1, 2), Values.Quote.factorize(20)));

        var filtered = PricesHandler.filterPrices(prices, null, null);
        assertThat(filtered.size(), is(3));
        assertThat(filtered.get(0).getDate(), is(LocalDate.of(2026, 1, 1)));
        assertThat(filtered.get(1).getDate(), is(LocalDate.of(2026, 1, 2)));
        assertThat(filtered.get(2).getDate(), is(LocalDate.of(2026, 1, 3)));
    }

    @Test
    public void testLatestQuoteIncludesAvailableFieldsAndOmitsEmptyLatest()
    {
        var client = new Client();
        var security = new SecurityBuilder("USD").addTo(client);

        security.setLatest(new LatestSecurityPrice(LocalDate.of(2026, 8, 27), Values.Quote.factorize(225.4),
                        Values.Quote.factorize(226.1), Values.Quote.factorize(223.8), 41234567L));

        var full = PricesHandler.list(client, security.getUUID(), null, null, null).getAsJsonObject();
        var latest = full.getAsJsonObject("latest");
        assertThat(latest.get("date").getAsString(), is("2026-08-27"));
        assertThat(latest.get("value").getAsDouble(), is(225.4d));
        assertThat(latest.get("high").getAsDouble(), is(226.1d));
        assertThat(latest.get("low").getAsDouble(), is(223.8d));
        assertThat(latest.get("volume").getAsLong(), is(41234567L));

        security.setLatest(new LatestSecurityPrice(LocalDate.of(2026, 8, 27), Values.Quote.factorize(225.4),
                        LatestSecurityPrice.NOT_AVAILABLE, LatestSecurityPrice.NOT_AVAILABLE,
                        LatestSecurityPrice.NOT_AVAILABLE));

        var minimal = PricesHandler.list(client, security.getUUID(), "2026-01-01", "2026-01-31", "1").getAsJsonObject();
        var minimalLatest = minimal.getAsJsonObject("latest");
        assertThat(minimalLatest.get("date").getAsString(), is("2026-08-27"));
        assertThat(minimalLatest.get("value").getAsDouble(), is(225.4d));
        assertThat(minimalLatest.has("high"), is(false));
        assertThat(minimalLatest.has("low"), is(false));
        assertThat(minimalLatest.has("volume"), is(false));

        security.setLatest(new LatestSecurityPrice(LocalDate.of(2026, 8, 27), LatestSecurityPrice.NOT_AVAILABLE,
                        LatestSecurityPrice.NOT_AVAILABLE, LatestSecurityPrice.NOT_AVAILABLE,
                        LatestSecurityPrice.NOT_AVAILABLE));
        var dateOnlyLatest = PricesHandler.list(client, security.getUUID(), null, null, null).getAsJsonObject()
                        .getAsJsonObject("latest");
        assertThat(dateOnlyLatest.get("date").getAsString(), is("2026-08-27"));
        assertThat(dateOnlyLatest.has("value"), is(false));

        security.setLatest(new LatestSecurityPrice());
        var emptyLatest = PricesHandler.list(client, security.getUUID(), null, null, null).getAsJsonObject();
        assertThat(emptyLatest.has("latest"), is(false));
    }

    @Test
    public void testEmptyPriceHistoryAndCurrencyLessInstrument()
    {
        var client = new Client();
        var index = new SecurityBuilder(null).addTo(client);
        index.setName("CPI");

        var response = PricesHandler.list(client, index.getUUID(), null, null, null).getAsJsonObject();
        assertThat(response.get("currencyCode").isJsonNull(), is(true));
        assertThat(response.get("totalCount").getAsInt(), is(0));
        assertThat(response.getAsJsonArray("items").size(), is(0));
    }

    @Test
    public void testUnknownInstrumentIs404()
    {
        try
        {
            PricesHandler.list(new Client(), "no-such-uuid", "bad-date", null, "0");
            Assert.fail("expected ApiException");
        }
        catch (ApiException e)
        {
            assertThat(e.getStatus(), is(404));
        }
    }

    @Test
    public void testInvalidParametersAreReportedTogether()
    {
        var client = new Client();
        var security = new SecurityBuilder("EUR").addTo(client);

        try
        {
            PricesHandler.list(client, security.getUUID(), "not-a-date", "also-bad", "abc");
            Assert.fail("expected ApiException");
        }
        catch (ApiException e)
        {
            assertThat(e.getStatus(), is(400));
            assertThat(e.getErrors().size(), is(3));
            assertThat(e.getErrors().get(0).field(), is("startDate"));
            assertThat(e.getErrors().get(0).code(), is("invalid-value"));
            assertThat(e.getErrors().get(1).field(), is("endDate"));
            assertThat(e.getErrors().get(1).code(), is("invalid-value"));
            assertThat(e.getErrors().get(2).field(), is("limit"));
            assertThat(e.getErrors().get(2).code(), is("invalid-value"));
        }

        try
        {
            PricesHandler.list(client, security.getUUID(), "2026-05-10", "2026-05-01", "999999999999");
            Assert.fail("expected ApiException");
        }
        catch (ApiException e)
        {
            assertThat(e.getStatus(), is(400));
            assertThat(e.getErrors().size(), is(2));
            assertThat(e.getErrors().get(0).field(), is("endDate"));
            assertThat(e.getErrors().get(0).code(), is("invalid-range"));
            assertThat(e.getErrors().get(1).field(), is("limit"));
            assertThat(e.getErrors().get(1).code(), is("invalid-value"));
        }
        for (var invalidLimit : new String[] { "0", "-1" })
        {
            try
            {
                PricesHandler.list(client, security.getUUID(), null, null, invalidLimit);
                Assert.fail("expected ApiException");
            }
            catch (ApiException e)
            {
                assertThat(e.getStatus(), is(400));
                assertThat(e.getErrors().size(), is(1));
                assertThat(e.getErrors().get(0).field(), is("limit"));
                assertThat(e.getErrors().get(0).code(), is("invalid-value"));
            }
        }
    }
}
