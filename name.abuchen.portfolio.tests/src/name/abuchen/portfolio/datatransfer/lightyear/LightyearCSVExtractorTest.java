package name.abuchen.portfolio.datatransfer.lightyear;

import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.deposit;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.dividend;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.fee;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasAmount;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasDate;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasFees;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasForexGrossValue;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasIsin;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasNote;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasSecurity;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasShares;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasSource;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasTaxes;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.hasTicker;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.inboundCash;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.interest;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.outboundCash;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.purchase;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.removal;
import static name.abuchen.portfolio.datatransfer.ExtractorMatchers.sale;
import static name.abuchen.portfolio.datatransfer.ExtractorTestUtilities.countAccountTransactions;
import static name.abuchen.portfolio.datatransfer.ExtractorTestUtilities.countAccountTransfers;
import static name.abuchen.portfolio.datatransfer.ExtractorTestUtilities.countBuySell;
import static name.abuchen.portfolio.datatransfer.ExtractorTestUtilities.countItemsWithFailureMessage;
import static name.abuchen.portfolio.datatransfer.ExtractorTestUtilities.countSecurities;
import static name.abuchen.portfolio.datatransfer.ExtractorTestUtilities.countSkippedItems;
import static org.hamcrest.CoreMatchers.instanceOf;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import name.abuchen.portfolio.datatransfer.Extractor.InputFile;
import name.abuchen.portfolio.datatransfer.SecurityCache;
import name.abuchen.portfolio.datatransfer.TestExtractorHelper;
import name.abuchen.portfolio.datatransfer.actions.AssertImportActions;
import name.abuchen.portfolio.model.Client;

@SuppressWarnings("nls")
public class LightyearCSVExtractorTest
{
    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private String readRealFixture() throws IOException
    {
        try (var in = getClass().getResourceAsStream("LightyearExport01.csv"))
        {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    public void testLightyearExport01() throws IOException
    {
        var client = new Client();
        var extractor = new LightyearCSVExtractor(client);
        var errors = new ArrayList<Exception>();
        var filename = "LightyearExport01.csv";

        var results = TestExtractorHelper.runExtractor(extractor, client, getClass(), filename, errors);

        assertThat(errors, empty());
        assertThat(countSecurities(results), is(5L));
        assertThat(countBuySell(results), is(5L));
        assertThat(countAccountTransactions(results), is(10L));
        assertThat(countAccountTransfers(results), is(1L));
        assertThat(countItemsWithFailureMessage(results), is(0L));
        assertThat(countSkippedItems(results), is(0L));
        assertThat(results.size(), is(5 + 5 + 10 + 1));
        new AssertImportActions().check(results, "EUR", "USD");

        // Dividend GOOG
        assertThat(results, hasItem(dividend( //
                        hasDate("2025-12-16T06:02:35"), //
                        hasSource(filename), //
                        hasNote("DD-ASDFSDIE32"), //
                        hasAmount("USD", 11.98), //
                        hasTaxes("USD", 2.11), //
                        hasFees("USD", 0.00), //
                        hasSecurity(hasTicker("GOOG"), hasIsin("US02079K1079")))));

        // Dividend V
        assertThat(results, hasItem(dividend( //
                        hasDate("2025-12-02T06:16:10"), //
                        hasSource(filename), //
                        hasNote("DD-WERWERWEE1"), //
                        hasAmount("USD", 1.14), //
                        hasTaxes("USD", 0.20), //
                        hasFees("USD", 0.00), //
                        hasSecurity(hasTicker("V"), hasIsin("US92826C8394")))));

        // MMF Distribution BRICEKSP
        assertThat(results, hasItem(dividend( //
                        hasDate("2025-12-01T13:33:55"), //
                        hasSource(filename), //
                        hasNote("Distribution BRICEKSP REF: IN-POIU34PUW1"), //
                        hasAmount("EUR", 6.83), //
                        hasTaxes("EUR", 0.00), //
                        hasFees("EUR", 0.36), //
                        hasSecurity(hasTicker("BRICEKSP"), hasIsin("IE000GWTNRJ7")))));

        // MMF Distribution ICSUSSDP
        assertThat(results, hasItem(dividend( //
                        hasDate("2025-12-01T13:33:55"), //
                        hasSource(filename), //
                        hasNote("Distribution ICSUSSDP REF: IN-DFASD7SSE0"), //
                        hasAmount("USD", 21.17), //
                        hasTaxes("USD", 0.00), //
                        hasFees("USD", 0.81), //
                        hasSecurity(hasTicker("ICSUSSDP"), hasIsin("IE00B44BQ083")))));

        // Reward
        assertThat(results, hasItem(interest( //
                        hasDate("2025-10-02T17:19:06"), //
                        hasSource(filename), //
                        hasNote("Reward RW-QWERQ234W9"), //
                        hasAmount("EUR", 0.05))));

        // Uninvested cash interest
        assertThat(results, hasItem(interest( //
                        hasDate("2025-10-01T03:18:28"), //
                        hasSource(filename), //
                        hasNote("Interest IN-ASDFWER2S8"), //
                        hasAmount("USD", 0.02))));

        // Deposit
        assertThat(results, hasItem(deposit( //
                        hasDate("2025-04-07T16:04:53"), //
                        hasSource(filename), //
                        hasNote("DT-234WERWE33"), //
                        hasAmount("EUR", 100.00))));

        // Withdrawals
        assertThat(results, hasItem(removal( //
                        hasDate("2025-07-30T09:01:34"), //
                        hasSource(filename), //
                        hasNote("WL-QWERQ34237"), //
                        hasAmount("USD", 300.00))));
        assertThat(results, hasItem(removal( //
                        hasDate("2025-07-25T07:45:01"), //
                        hasSource(filename), //
                        hasNote("WL-ERQWE23345"), //
                        hasAmount("USD", 1.00))));

        // BRICEKSP Buy
        assertThat(results, hasItem(purchase( //
                        hasDate("2025-12-01T13:47:22"), //
                        hasSource(filename), //
                        hasNote("OR-WER8W9WE32"), //
                        hasShares(6.83), //
                        hasAmount("EUR", 6.83), //
                        hasFees("EUR", 0.00), //
                        hasSecurity(hasTicker("BRICEKSP"), hasIsin("IE000GWTNRJ7")))));

        // ICSUSSDP Buy
        assertThat(results, hasItem(purchase( //
                        hasDate("2025-12-01T13:47:22"), //
                        hasSource(filename), //
                        hasNote("OR-ASDF7S8SR2"), //
                        hasShares(21.17), //
                        hasAmount("USD", 21.17), //
                        hasFees("USD", 0.00), //
                        hasSecurity(hasTicker("ICSUSSDP"), hasIsin("IE00B44BQ083")))));

        // ICSUSSDP Sell
        assertThat(results, hasItem(sale( //
                        hasDate("2025-07-30T04:31:04"), //
                        hasSource(filename), //
                        hasNote("OR-WERWE334S6"), //
                        hasShares(300.00), //
                        hasAmount("USD", 300.00), //
                        hasFees("USD", 0.00), //
                        hasSecurity(hasTicker("ICSUSSDP"), hasIsin("IE00B44BQ083")))));

        // INTC Buy (with Fee)
        assertThat(results, hasItem(purchase( //
                        hasDate("2025-04-07T19:09:41"), //
                        hasSource(filename), //
                        hasNote("OR-ASDFWERWE4"), //
                        hasShares(150.00), //
                        hasAmount("USD", 2918.50), //
                        hasFees("USD", 1.00), //
                        hasSecurity(hasTicker("INTC"), hasIsin("US4581401001")))));

        // INTC Sell (with Fee)
        assertThat(results, hasItem(sale( //
                        hasDate("2025-04-10T17:36:20"), //
                        hasSource(filename), //
                        hasNote("OR-ER3DWWWER3"), //
                        hasShares(216.00), //
                        hasAmount("USD", 4239.08), //
                        hasFees("USD", 1.00), //
                        hasSecurity(hasTicker("INTC"), hasIsin("US4581401001")))));

        // Conversion: Transfer out from EUR, in to USD, and fee
        assertThat(results, hasItem(outboundCash( //
                        hasDate("2025-04-07T19:09:30"), //
                        hasSource(filename), //
                        hasNote("Currency conversion Ref: CN-WER343DRFS"), //
                        hasAmount("EUR", 59.03), //
                        hasForexGrossValue("USD", 64.50))));
        assertThat(results, hasItem(inboundCash( //
                        hasDate("2025-04-07T19:09:30"), //
                        hasSource(filename), //
                        hasNote("Currency conversion Ref: CN-WER343DRFS"), //
                        hasAmount("USD", 64.50))));
        assertThat(results, hasItem(fee( //
                        hasDate("2025-04-07T19:09:30"), //
                        hasSource(filename), //
                        hasNote("Currency conversion fee Ref: CN-WER343DRFS"), //
                        hasAmount("EUR", 0.21))));
    }

    // Format change only: prepends a UTF-8 byte order mark to LightyearExport01.csv.
    @Test
    public void testUtf8BomHandling() throws IOException
    {
        var file = tempFolder.newFile("LightyearExport01_bom.csv");
        Files.writeString(file.toPath(), "\uFEFF" + readRealFixture(), StandardCharsets.UTF_8);

        var client = new Client();
        var errors = new ArrayList<Exception>();
        var results = new LightyearCSVExtractor(client).extract(new SecurityCache(client), new InputFile(file), errors);

        assertThat(errors, empty());
        assertThat(countBuySell(results), is(5L));
        assertThat(countAccountTransactions(results), is(10L));
        assertThat(countAccountTransfers(results), is(1L));
    }

    // Format change only: removes the closing quote on the first data line of LightyearExport01.csv.
    @Test
    public void testMalformedQuoteReportsSingleError() throws IOException
    {
        var content = readRealFixture();
        var broken = content.replaceFirst("\"DD-ASDFSDIE32\"", "\"DD-ASDFSDIE32");
        var file = tempFolder.newFile("LightyearExport01_broken.csv");
        Files.writeString(file.toPath(), broken, StandardCharsets.UTF_8);

        var client = new Client();
        List<Exception> errors = new ArrayList<>();
        var results = new LightyearCSVExtractor(client).extract(new SecurityCache(client), new InputFile(file), errors);

        assertThat(results, empty());
        assertThat(errors.size(), is(1));
        assertThat(errors.get(0), instanceOf(UncheckedIOException.class));
    }
}
