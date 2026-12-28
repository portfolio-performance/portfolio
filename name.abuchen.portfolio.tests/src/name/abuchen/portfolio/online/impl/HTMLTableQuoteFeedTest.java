package name.abuchen.portfolio.online.impl;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

import java.io.IOException;
import java.net.URISyntaxException;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.junit.Test;

import name.abuchen.portfolio.junit.TestUtilities;
import name.abuchen.portfolio.model.LatestSecurityPrice;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityPrice;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.online.QuoteFeedData;

@SuppressWarnings("nls")
public class HTMLTableQuoteFeedTest
{

    @Test
    public void testHistorical()
    {
        HTMLTableQuoteFeed feed = new HTMLTableQuoteFeed();

        String html = TestUtilities.read(getClass(), "HTMLTableQuoteFeedHistoricalSample.html");

        QuoteFeedData data = feed.getHistoricalQuotes(html);

        List<LatestSecurityPrice> prices = data.getLatestPrices();

        assertThat(prices.size(), is(3));

        Collections.sort(prices, new SecurityPrice.ByDate());

        assertPrice(prices.get(0), "2020-12-03", 675, 675, 665.89);
        assertPrice(prices.get(1), "2020-12-04", 675.37, 675.37, 667.46);
        assertPrice(prices.get(2), "2020-12-07", 677.13, 680.31, 677.13);
    }

    @Test
    public void testCombinedDateAndTime()
    {
        var data = new HTMLTableQuoteFeed().getHistoricalQuotes("""
                        <html lang="de"><table>
                        <thead><tr><th>Datum/Zeit</th><th>Kurs</th></tr></thead>
                        <tbody>
                        <tr><td>26.11.26&nbsp;09:20:10</td><td>12,00</td></tr>
                        <tr><td>26.11.26&nbsp;09:20:45</td><td>13,35</td></tr>
                        <tr><td>23.12.26 21:30</td><td>14,00</td></tr>
                        <tr><td>24.12.26 / 21:30</td><td>15,00</td></tr>
                        <tr><td>2026-12-25T16:00:00</td><td>16,00</td></tr>
                        </tbody></table></html>
                        """);

        assertThat(data.getErrors().size(), is(0));
        var prices = data.getLatestPrices();
        assertThat(prices.size(), is(4));
        prices.sort(new SecurityPrice.ByDate());
        assertThat(prices.get(0).getDate(), is(LocalDate.of(2026, 11, 26)));
        assertThat(prices.get(0).getValue(), is(Values.Quote.factorize(13.35)));
        assertThat(prices.get(1).getDate(), is(LocalDate.of(2026, 12, 23)));
        assertThat(prices.get(2).getDate(), is(LocalDate.of(2026, 12, 24)));
        assertThat(prices.get(3).getDate(), is(LocalDate.of(2026, 12, 25)));
    }

    @Test
    public void testSingleDigitHourInDateCell()
    {
        var data = new HTMLTableQuoteFeed().getHistoricalQuotes("""
                        <table>
                        <thead><tr><th>Date</th><th>Price</th></tr></thead>
                        <tbody>
                        <tr><td>23.12.26 9:30</td><td>10</td></tr>
                        <tr><td>23.12.26 / 9:30:05</td><td>12</td></tr>
                        <tr><td>23.12.26 09:30:01</td><td>11</td></tr>
                        </tbody></table>
                        """);

        assertThat(data.getErrors().size(), is(0));
        assertThat(data.getLatestPrices().size(), is(1));
        assertThat(data.getLatestPrices().get(0).getValue(), is(Values.Quote.factorize(12)));
    }

    @Test
    public void testMixedTimedAndUntimedRows()
    {
        var data = new HTMLTableQuoteFeed().getHistoricalQuotes("""
                        <table>
                        <thead><tr><th>Date</th><th>Price</th></tr></thead>
                        <tbody>
                        <tr><td>23.12.26 09:00</td><td>10</td></tr>
                        <tr><td>23.12.26</td><td>11</td></tr>
                        <tr><td>23.12.26 11:00</td><td>12</td></tr>
                        <tr><td>24.12.26</td><td>13</td></tr>
                        <tr><td>24.12.26</td><td>14</td></tr>
                        </tbody></table>
                        """);

        assertThat(data.getErrors().size(), is(0));
        var prices = data.getLatestPrices();
        assertThat(prices.size(), is(2));
        assertThat(prices.get(0).getValue(), is(Values.Quote.factorize(13)));
        assertThat(prices.get(1).getValue(), is(Values.Quote.factorize(12)));
    }

    @Test
    public void testSeparateTimeColumnTakesPrecedence()
    {
        var data = new HTMLTableQuoteFeed().getHistoricalQuotes("""
                        <table>
                        <thead><tr><th>Zeit</th><th>Datum Zeit</th><th>Kurs</th></tr></thead>
                        <tbody>
                        <tr><td>10:00</td><td>23.12.26 21:30</td><td>12,00</td></tr>
                        <tr><td>11:00</td><td>23.12.26 09:00</td><td>15,00</td></tr>
                        </tbody></table>
                        """);

        assertThat(data.getErrors().size(), is(0));
        assertThat(data.getLatestPrices().size(), is(1));
        assertThat(data.getLatestPrices().get(0).getValue(), is(Values.Quote.factorize(15)));
    }

    @Test
    public void testInvalidTimeDoesNotTurnIntoADateOnlyQuote()
    {
        var data = new HTMLTableQuoteFeed().getHistoricalQuotes("""
                        <table>
                        <thead><tr><th>Date</th><th>Price</th></tr></thead>
                        <tbody>
                        <tr><td>2026-12-23 25:91</td><td>12.00</td></tr>
                        <tr><td>2026-12-23 9:60</td><td>12.00</td></tr>
                        <tr><td>2026-12-23 24:00</td><td>12.00</td></tr>
                        <tr><td>2026-12-24</td><td>15.00</td></tr>
                        </tbody></table>
                        """);

        assertThat(data.getErrors().size(), is(3));
        assertThat(data.getLatestPrices().size(), is(1));
        assertThat(data.getLatestPrices().get(0).getDate(), is(LocalDate.of(2026, 12, 24)));
    }

    @Test
    public void testGetLatestQuote()
    {
        HTMLTableQuoteFeed feed = new HTMLTableQuoteFeed()
        {
            @Override
            String getHtml(String url) throws IOException, URISyntaxException
            {
                return TestUtilities.read(getClass(), "HTMLTableQuoteFeedNonHistoricalSample.html");
            }
        };
        Security security = new Security("foo", "EUR");
        security.setLatestFeed("Tabelle");
        security.setLatestFeedURL("http://www.example.com/foo");

        Optional<LatestSecurityPrice> quote = feed.getLatestQuote(security);

        assertThat(quote.isPresent(), is(true));

        LatestSecurityPrice price = quote.orElseThrow(IllegalArgumentException::new);
        assertThat(price.getValue(), is(Values.Quote.factorize(671.4)));

    }

    private void assertPrice(LatestSecurityPrice price, String date, double value, double high, double low)
    {
        assertThat(price.getDate(), is(LocalDate.parse(date)));
        assertThat(price.getValue(), is(Values.Quote.factorize(value)));
        assertThat(price.getHigh(), is(Values.Quote.factorize(high)));
        assertThat(price.getLow(), is(Values.Quote.factorize(low)));
    }
}
