package name.abuchen.portfolio.datatransfer.trading212;

import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.deposit;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.dividend;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasAmount;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasCurrencyCode;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasDate;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasFees;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasForexGrossValue;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasGrossValue;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasIsin;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasName;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasNote;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasShares;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasSource;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasTaxes;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasTicker;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.inboundDelivery;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.interest;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.purchase;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.removal;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.sale;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.security;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.taxRefund;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.withFailureMessage;
import static name.abuchen.portfolio.datatransfer.ExtractorTestUtilities.countAccountTransactions;
import static name.abuchen.portfolio.datatransfer.ExtractorTestUtilities.countAccountTransfers;
import static name.abuchen.portfolio.datatransfer.ExtractorTestUtilities.countBuySell;
import static name.abuchen.portfolio.datatransfer.ExtractorTestUtilities.countItemsWithFailureMessage;
import static name.abuchen.portfolio.datatransfer.ExtractorTestUtilities.countSecurities;
import static org.hamcrest.CoreMatchers.hasItem;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.collection.IsEmptyCollection.empty;

import java.io.IOException;
import java.text.MessageFormat;
import java.util.ArrayList;

import org.junit.Test;

import name.abuchen.portfolio.Messages;
import name.abuchen.portfolio.datatransfer.Extractor;
import name.abuchen.portfolio.datatransfer.TestExtractorHelper;
import name.abuchen.portfolio.model.Client;

@SuppressWarnings("nls")
public class Trading212CSVExtractorTest
{
    @Test
    public void testHistorySample() throws IOException
    {
        var client = new Client();
        var extractor = new Trading212CSVExtractor(client);
        var errors = new ArrayList<Exception>();

        var results = TestExtractorHelper.runExtractor(extractor, client, getClass(), "Trading212HistorySample.csv",
                        errors);

        assertThat(errors, empty());
        assertThat(countSecurities(results), is(4L));
        assertThat(countBuySell(results), is(2L));
        assertThat(countAccountTransactions(results), is(9L));
        assertThat(countAccountTransfers(results), is(1L));
        assertThat(countItemsWithFailureMessage(results), is(1L));

        assertThat(results, hasItem(security(hasName("Sample Stock"), hasIsin("US0000000001"), hasTicker("TEST"),
                        hasCurrencyCode("USD"))));

        assertThat(results, hasItem(deposit(hasDate("2022-01-31T19:53:54"), hasAmount("EUR", 40.00),
                        hasSource("Trading212HistorySample.csv"))));

        assertThat(results, hasItem(purchase(hasDate("2022-01-31T20:02:01"), hasShares(1.0), hasAmount("EUR", 5.28),
                        hasFees("EUR", 0.01), hasGrossValue("EUR", 5.27), hasForexGrossValue("USD", 5.92),
                        hasNote("buy-1"))));

        assertThat(results, hasItem(sale(hasDate("2022-10-14T13:39:06"), hasShares(18.0), hasAmount("EUR", 2103.99),
                        hasFees("EUR", 3.21), hasGrossValue("EUR", 2107.20), hasForexGrossValue("USD", 2055.24))));

        assertThat(results, hasItem(dividend(hasDate("2022-06-10T07:40:51"), hasShares(0.1531695),
                        hasAmount("EUR", 0.08), hasTaxes("EUR", 0.01), hasGrossValue("EUR", 0.09),
                        hasForexGrossValue("USD", 0.08))));

        assertThat(results, hasItem(interest(hasDate("2023-06-05T21:09:30"), hasAmount("EUR", 0.02))));
        assertThat(results, hasItem(removal(hasDate("2023-03-24T12:24:31"), hasAmount("EUR", 100.00))));
        assertThat(results, hasItem(removal(hasDate("2025-02-22T11:06:15"), hasAmount("EUR", 23.66),
                        hasNote("Sample Merchant · card-1"))));
        assertThat(results, hasItem(deposit(hasDate("2025-02-23T23:59:59"), hasAmount("EUR", 0.11))));
        assertThat(results, hasItem(inboundDelivery(hasDate("2025-10-06T14:38:54"), hasShares(2.37083315),
                        hasAmount("EUR", 0.00))));
        assertThat(results, hasItem(taxRefund(hasDate("2026-04-06T15:50:46"), hasAmount("EUR", 0.48))));

        var transfer = results.stream().filter(Extractor.AccountTransferItem.class::isInstance).findFirst()
                        .orElseThrow();
        assertThat(transfer.getAmount().getCurrencyCode(), is("USD"));
        assertThat(transfer.getAmount().getAmount(), is(300000L));

        assertThat(results, hasItem(withFailureMessage(
                        MessageFormat.format(Messages.Trading212CSVMsgUnsupportedTransactionType, "Mystery action"),
                        deposit(hasAmount("EUR", 1.00)))));
    }

    @Test
    public void testLegacyHeaderAndPencePrices() throws IOException
    {
        var client = new Client();
        var extractor = new Trading212CSVExtractor(client);
        var errors = new ArrayList<Exception>();

        var results = TestExtractorHelper.runExtractor(extractor, client, getClass(), "Trading212LegacySample.csv",
                        errors);

        assertThat(errors, empty());
        assertThat(countBuySell(results), is(1L));
        assertThat(results, hasItem(security(hasName("Legacy Holding"), hasCurrencyCode("GBP"))));
        assertThat(results, hasItem(purchase(hasDate("2021-05-04T10:15"), hasShares(10.0), hasAmount("EUR", 14.20),
                        hasGrossValue("EUR", 14.20), hasForexGrossValue("GBP", 12.55))));
    }
}
