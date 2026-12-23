package name.abuchen.portfolio.online.impl;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.sameInstance;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.URISyntaxException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityPrice;
import name.abuchen.portfolio.model.SecurityProperty;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.online.QuoteFeedException;
import name.abuchen.portfolio.online.RateLimitExceededException;
import name.abuchen.portfolio.util.Pair;
import name.abuchen.portfolio.util.WebAccess;
import name.abuchen.portfolio.util.WebAccess.WebAccessException;

@SuppressWarnings("nls")
public class CoinGeckoQuoteFeedTest
{
    private static final String PRICES = """
                    {"prices":[[1766188800000,88000.5],[1766275200000,88500.25]]}
                    """;

    private static final String TIME_RANGE_EXCEEDED = """
                    {"error":{"status":{"timestamp":"2026-12-22T10:00:00.000+00:00","error_code":10012,
                    "error_message":"Your request exceeds the allowed time range."}}}
                    """;

    private static final String API_KEY_MISSING = """
                    {"status":{"timestamp":"2026-12-22T10:00:00.000+00:00","error_code":10002,
                    "error_message":"API Key Missing."}}
                    """;

    /**
     * Replays the given responses (JSON or exception) and records the URLs.
     */
    private static class ReplayFeed extends CoinGeckoQuoteFeed
    {
        private final Deque<Object> responses;
        private final List<String> urls = new ArrayList<>();

        ReplayFeed(Object... responses)
        {
            this.responses = new ArrayDeque<>(List.of(responses));
        }

        @Override
        String requestMarketChart(WebAccess webaccess) throws IOException
        {
            try
            {
                urls.add(webaccess.getURL());
            }
            catch (URISyntaxException e)
            {
                throw new IOException(e);
            }

            var response = responses.remove();
            if (response instanceof IOException e)
                throw e;
            return (String) response;
        }

        @Override
        String requestCoinList()
        {
            return """
                            [{"id":"ethereum","symbol":"eth","name":"Ethereum"}]
                            """;
        }
    }

    private Security security;

    @Before
    public void setup()
    {
        security = new Security("Bitcoin", "EUR");
        security.setTickerSymbol("BTC");
        security.setPropertyValue(SecurityProperty.Type.FEED, CoinGeckoQuoteFeed.COINGECKO_COIN_ID, "bitcoin");
    }

    private static WebAccessException error(int httpStatus, String body)
    {
        return new WebAccessException("HTTP " + httpStatus, httpStatus, List.of(), body);
    }

    private static ReplayFeed paidFeed(Object... responses)
    {
        var feed = new ReplayFeed(responses);
        feed.setApiKey("key");
        return feed;
    }

    private static String daysSince(LocalDate start)
    {
        return "days=" + (ChronoUnit.DAYS.between(start, LocalDate.now()) + 1) + "&";
    }

    @Test
    public void testFullRangeIsRequestedWithPlan() throws QuoteFeedException
    {
        var feed = paidFeed(PRICES);

        var data = feed.getHistoricalQuotes(security, false);

        assertTrue(data.getErrors().isEmpty());
        assertThat(feed.urls.size(), is(1));
        assertThat(feed.urls.get(0), containsString("https://pro-api.coingecko.com/api/v3/coins/bitcoin/market_chart?"));
        assertThat(feed.urls.get(0), containsString(daysSince(LocalDate.of(1970, 1, 1))));
    }

    @Test
    public void testFallbackToTwoYears() throws QuoteFeedException
    {
        var feed = paidFeed(error(401, TIME_RANGE_EXCEEDED), PRICES);

        var data = feed.getHistoricalQuotes(security, true);

        assertTrue(data.getErrors().isEmpty());
        assertThat(data.getPrices(),
                        is(List.of(new SecurityPrice(LocalDate.of(2025, 12, 19), Values.Quote.factorize(88000.5)),
                                        new SecurityPrice(LocalDate.of(2025, 12, 20),
                                                        Values.Quote.factorize(88500.25)))));

        assertThat(feed.urls.size(), is(2));
        assertThat(feed.urls.get(0), containsString(daysSince(LocalDate.of(1970, 1, 1))));
        assertThat(feed.urls.get(1), containsString("days=730&"));

        assertThat(data.getResponses().size(), is(1));
        assertThat(data.getResponses().get(0).getUrl(), is(feed.urls.get(1)));
    }

    @Test
    public void testSecondLookupAfterFallbackIsCached() throws QuoteFeedException
    {
        var feed = paidFeed(error(401, TIME_RANGE_EXCEEDED), PRICES);

        feed.getHistoricalQuotes(security, true);
        var data = feed.getHistoricalQuotes(security, true);

        assertThat(feed.urls.size(), is(2));
        assertTrue(data.getErrors().isEmpty());
        assertThat(data.getPrices().size(), is(2));
        assertThat(data.getResponses().get(0).getUrl(), is(feed.urls.get(1)));
    }

    @Test
    public void testLatestAfterHistoricalUsesSameResponse() throws QuoteFeedException
    {
        var feed = paidFeed(PRICES);

        security.addAllPrices(feed.getHistoricalQuotes(security, false).getPrices());
        var latest = feed.getLatestQuote(security);

        assertThat(feed.urls.size(), is(1));
        assertThat(latest.orElseThrow().getValue(), is(Values.Quote.factorize(88500.25)));
    }

    @Test
    public void testInvalidKeyIsNotRetried() throws QuoteFeedException
    {
        var error = error(401, API_KEY_MISSING);
        var feed = paidFeed(error);

        var data = feed.getHistoricalQuotes(security, false);

        assertThat(feed.urls.size(), is(1));
        assertTrue(data.getPrices().isEmpty());
        assertThat(data.getErrors().size(), is(1));
        assertThat(data.getErrors().get(0), is(sameInstance(error)));
    }

    @Test
    public void testFallbackIsTriedOnlyOnce() throws QuoteFeedException
    {
        var secondError = error(401, TIME_RANGE_EXCEEDED);
        var feed = paidFeed(error(401, TIME_RANGE_EXCEEDED), secondError);

        var data = feed.getHistoricalQuotes(security, false);

        assertThat(feed.urls.size(), is(2));
        assertTrue(data.getPrices().isEmpty());
        assertThat(data.getErrors().size(), is(1));
        assertThat(data.getErrors().get(0), is(sameInstance(secondError)));
    }

    @Test
    public void testRateLimitOnSecondRequest()
    {
        var feed = paidFeed(error(401, TIME_RANGE_EXCEEDED), error(429, null));

        assertThrows(RateLimitExceededException.class, () -> feed.getHistoricalQuotes(security, false));
        assertThat(feed.urls.size(), is(2));
    }

    @Test
    public void testRateLimitUsesTimeRequestedByServer()
    {
        var feed = new ReplayFeed(new WebAccessException("HTTP 429", 429, List.of(new Pair<>("retry-after", "60")),
                        null));

        var exception = assertThrows(RateLimitExceededException.class,
                        () -> feed.getHistoricalQuotes(security, false));
        assertThat(exception.getRetryAfter(), is(Duration.ofSeconds(61)));
    }

    @Test
    public void testRateLimitWithoutHeaderUsesDefault()
    {
        var feed = new ReplayFeed(error(429, null));

        var exception = assertThrows(RateLimitExceededException.class,
                        () -> feed.getHistoricalQuotes(security, false));
        assertThat(exception.getRetryAfter(), is(Duration.ofSeconds(30)));
    }

    private static Security coin(String coinId)
    {
        var coin = new Security(coinId, "EUR");
        coin.setTickerSymbol("ETH");
        coin.setPropertyValue(SecurityProperty.Type.FEED, CoinGeckoQuoteFeed.COINGECKO_COIN_ID, coinId);
        return coin;
    }

    @Test
    public void testWithoutKeyOnlyFiveRequestsAreSentAtOnce() throws QuoteFeedException
    {
        var feed = new ReplayFeed(PRICES, PRICES, PRICES, PRICES, PRICES);

        for (int i = 0; i < 5; i++)
            feed.getHistoricalQuotes(coin("coin" + i), false);

        var exception = assertThrows(RateLimitExceededException.class,
                        () -> feed.getHistoricalQuotes(coin("coin5"), false));

        assertThat(feed.urls.size(), is(5));
        assertTrue(exception.getRetryAfter().compareTo(Duration.ofSeconds(30)) > 0);
        assertTrue(exception.getRetryAfter().compareTo(Duration.ofSeconds(61)) <= 0);
    }

    @Test
    public void testWithoutKeyCoinListCountsTowardsLimit() throws QuoteFeedException
    {
        var feed = new ReplayFeed(PRICES, PRICES, PRICES, PRICES);

        var withoutId = new Security("Ethereum", "EUR");
        withoutId.setTickerSymbol("ETH");
        feed.getHistoricalQuotes(withoutId, false);
        assertThat(feed.urls.get(0), containsString("/coins/ethereum/"));

        for (int i = 0; i < 3; i++)
            feed.getHistoricalQuotes(coin("coin" + i), false);

        assertThrows(RateLimitExceededException.class, () -> feed.getHistoricalQuotes(coin("coin3"), false));
        assertThat(feed.urls.size(), is(4));
    }

    private static void assertRequestsSentAtOnce(ReplayFeed feed, int permits) throws QuoteFeedException
    {
        for (int i = 0; i < permits; i++)
            feed.getHistoricalQuotes(coin("coin" + i), false);

        assertThat(feed.urls.size(), is(permits));

        assertThrows(RateLimitExceededException.class,
                        () -> feed.getHistoricalQuotes(coin("coin" + permits), false));
        assertThat(feed.urls.size(), is(permits));
    }

    @Test
    public void testWithDemoKeyNinetyRequestsAreSentAtOnce() throws QuoteFeedException
    {
        var feed = new ReplayFeed(Collections.nCopies(90, PRICES).toArray());
        feed.setDemoApiKey("key");

        assertRequestsSentAtOnce(feed, 90);
    }

    @Test
    public void testWithPlan250RequestsAreSentAtOnce() throws QuoteFeedException
    {
        var feed = paidFeed(Collections.nCopies(250, PRICES).toArray());

        // the paid plan takes precedence
        feed.setDemoApiKey("demo");

        assertRequestsSentAtOnce(feed, 250);
    }

    @Test
    public void testNoFallbackIfRangeIsWithinTwoYears() throws QuoteFeedException
    {
        // 730 days including today
        security.addPrice(new SecurityPrice(LocalDate.now().minusDays(729), Values.Quote.factorize(1)));

        var feed = paidFeed(error(401, TIME_RANGE_EXCEEDED));

        var data = feed.getHistoricalQuotes(security, false);

        assertThat(feed.urls.size(), is(1));
        assertThat(feed.urls.get(0), containsString("days=730&"));
        assertThat(data.getErrors().size(), is(1));
    }

    @Test
    public void testWithoutPlanRangeIsCappedAndNotRetried() throws QuoteFeedException
    {
        var feed = new ReplayFeed(error(401, TIME_RANGE_EXCEEDED));

        var data = feed.getHistoricalQuotes(security, false);

        assertThat(feed.urls.size(), is(1));
        assertThat(feed.urls.get(0), containsString("https://api.coingecko.com/"));
        assertThat(feed.urls.get(0), containsString("days=365&"));
        assertThat(data.getErrors().size(), is(1));
    }

    @Test
    public void testExceedsTimeRange()
    {
        assertTrue(CoinGeckoQuoteFeed.exceedsTimeRange(error(401, TIME_RANGE_EXCEEDED)));
        assertTrue(CoinGeckoQuoteFeed.exceedsTimeRange(error(401, "{\"status\":{\"error_code\":10012}}")));

        assertFalse(CoinGeckoQuoteFeed.exceedsTimeRange(error(400, TIME_RANGE_EXCEEDED)));
        assertFalse(CoinGeckoQuoteFeed.exceedsTimeRange(error(401, API_KEY_MISSING)));
        assertFalse(CoinGeckoQuoteFeed.exceedsTimeRange(error(401, null)));
        assertFalse(CoinGeckoQuoteFeed.exceedsTimeRange(error(401, "")));
        assertFalse(CoinGeckoQuoteFeed.exceedsTimeRange(error(401, "<html>unauthorized</html>")));
        assertFalse(CoinGeckoQuoteFeed.exceedsTimeRange(error(401, "{\"error\":\"unauthorized\"}")));
    }
}
