package name.abuchen.portfolio.datatransfer.csv;

import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasAmount;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasShares;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.purchase;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.withFailureMessage;
import static name.abuchen.portfolio.datatransfer.ExtractorTestUtilities.countSecurities;
import static org.hamcrest.CoreMatchers.hasItem;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.collection.IsEmptyCollection.empty;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import name.abuchen.portfolio.Messages;
import name.abuchen.portfolio.datatransfer.Extractor.Item;
import name.abuchen.portfolio.model.Client;

@SuppressWarnings("nls")
public class CSVPortfolioExtractorTest
{
    @Test
    public void testHoldingIsImportedAsPurchase()
    {
        var results = extractHolding("5", "100");

        assertThat(countSecurities(results), is(1L));
        assertThat(results.stream().noneMatch(Item::isFailure), is(true));
        assertThat(results, hasItem(purchase(hasShares(5), hasAmount("EUR", 100.00))));
    }

    @Test
    public void testHoldingWithoutSharesOrValueImportsOnlyTheSecurity()
    {
        var zeroShares = extractHolding("0", "100");

        assertThat(countSecurities(zeroShares), is(1L));
        assertThat(zeroShares, hasItem(withFailureMessage(Messages.MsgErrorTransactionTypeNotSupportedOrRequired,
                        purchase(hasShares(0), hasAmount("EUR", 100.00)))));

        var zeroValue = extractHolding("5", "0");

        assertThat(countSecurities(zeroValue), is(1L));
        assertThat(zeroValue, hasItem(withFailureMessage(Messages.MsgErrorTransactionTypeNotSupportedOrRequired,
                        purchase(hasShares(5), hasAmount("EUR", 0.00)))));
    }

    private List<Item> extractHolding(String shares, String value)
    {
        var extractor = new CSVPortfolioExtractor(new Client());

        var values = Map.of(FieldCode.ISIN, "DE0007164600", FieldCode.CURRENCY, "EUR", FieldCode.DATE, "2013-01-01",
                        FieldCode.SHARES, shares, FieldCode.VALUE, value);
        var row = extractor.getFields().stream().map(f -> values.getOrDefault(f.getCode(), ""))
                        .toArray(String[]::new);

        var errors = new ArrayList<Exception>();
        var results = extractor.extract(0, Collections.<String[]>singletonList(row),
                        CSVExtractorTestUtil.buildField2Column(extractor), errors);

        assertThat(errors, empty());
        return results;
    }
}
