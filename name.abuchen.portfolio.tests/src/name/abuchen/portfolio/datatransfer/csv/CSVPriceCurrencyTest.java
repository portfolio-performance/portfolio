package name.abuchen.portfolio.datatransfer.csv;

import static name.abuchen.portfolio.datatransfer.csv.CSVExtractorTestUtil.buildField2Column;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.datatransfer.Extractor.SecurityPriceItem;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Security;

@SuppressWarnings("nls")
public class CSVPriceCurrencyTest
{
    private Client client;

    @Before
    public void setup()
    {
        client = new Client();
        for (var currency : List.of("EUR", "USD"))
        {
            var security = new Security("SAP SE " + currency, currency);
            security.setIsin("DE0007164600");
            client.addSecurity(security);
        }
    }

    private void assertThatPricesKeepTheirCurrency(CSVExtractor extractor, List<Map<String, String>> rows)
    {
        var codes = extractor.getFields().stream().map(f -> f.getCode()).toList();
        var rawValues = new ArrayList<String[]>();
        for (var row : rows)
        {
            var values = new String[codes.size()];
            Arrays.fill(values, "");
            row.forEach((code, value) -> values[codes.indexOf(code)] = value);
            rawValues.add(values);
        }

        var errors = new ArrayList<Exception>();
        var results = extractor.extract(0, rawValues, buildField2Column(extractor), errors);
        assertThat(errors, empty());

        // both rows match both securities and share the placeholder
        var prices = results.stream().filter(SecurityPriceItem.class::isInstance).map(SecurityPriceItem.class::cast)
                        .toList();
        assertThat(prices.stream().map(SecurityPriceItem::getSecurity).distinct().count(), is(1L));
        assertThat(prices.stream().map(SecurityPriceItem::getExtractedCurrency).toList(), is(List.of("EUR", "USD")));
    }

    @Test
    public void testSecurities()
    {
        assertThatPricesKeepTheirCurrency(new CSVSecurityExtractor(client), List.of(
                        Map.of("isin", "DE0007164600", "currency", "EUR", "date", "2024-01-02", "quote", "140"),
                        Map.of("isin", "DE0007164600", "currency", "USD", "date", "2024-01-03", "quote", "150")));
    }

    @Test
    public void testPortfolio()
    {
        assertThatPricesKeepTheirCurrency(new CSVPortfolioExtractor(client), List.of(
                        Map.of("isin", "DE0007164600", "currency", "EUR", "value", "140", "shares", "1", "date-quote",
                                        "2024-01-02", "quote", "140"),
                        Map.of("isin", "DE0007164600", "currency", "USD", "value", "150", "shares", "1", "date-quote",
                                        "2024-01-03", "quote", "150")));
    }
}
