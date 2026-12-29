package name.abuchen.portfolio.datatransfer;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.nullValue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;

import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.Messages;
import name.abuchen.portfolio.checks.impl.DividendsAndInterestCheck;
import name.abuchen.portfolio.checks.impl.FixDepositsWithSecurityCheck;
import name.abuchen.portfolio.checks.impl.TransactionCurrencyCheck;
import name.abuchen.portfolio.datatransfer.ImportAction.Status.Code;
import name.abuchen.portfolio.datatransfer.actions.DetectDuplicatesAction;
import name.abuchen.portfolio.datatransfer.csv.CSVImporter;
import name.abuchen.portfolio.datatransfer.csv.exporter.CSVExporter;
import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.AccountTransaction.Type;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class DividendReversalDataTransferTest
{
    private Client client;
    private Account account;
    private AccountTransaction dividend;
    private AccountTransaction reversal;

    @Before
    public void setup()
    {
        client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setIsin("DE0007164600");
        account = new AccountBuilder().dividend("2025-06-01", Values.Amount.factorize(75), security)
                        .dividend_reversal("2025-09-01").addTo(client);
        dividend = account.getTransactions().get(0);
        reversal = account.getTransactions().get(1);
    }

    @Test
    public void testReversalIsExportedButNotImported() throws Exception
    {
        var file = File.createTempFile("export", ".csv");
        file.deleteOnExit();
        new CSVExporter().exportTransactions(file, new ArrayList<>(account.getTransactions()));

        var row = Files.readAllLines(file.toPath()).stream().filter(l -> l.contains(Type.DIVIDEND_REVERSAL.toString()))
                        .findAny().orElseThrow();
        assertThat(row, containsString("-" + Values.Amount.format(reversal.getAmount())));

        var importer = new CSVImporter(client, file);
        importer.setEncoding(StandardCharsets.UTF_8);
        importer.setExtractor(importer.getExtractorByCode("account-transaction").orElseThrow());
        importer.processFile(true);

        var errors = new ArrayList<Exception>();
        var items = importer.createItems(errors);

        assertThat(items.size(), is(1));
        assertThat(((AccountTransaction) items.get(0).getSubject()).getType(), is(Type.DIVIDENDS));
        assertThat(errors.size(), is(1));
        assertThat(errors.get(0).getMessage(), containsString(Messages.CSVImportDividendReversalUnsupported));
    }

    @Test
    public void testReversedDividendIsDetectedAsDuplicate()
    {
        var action = new DetectDuplicatesAction(client);

        var imported = new AccountTransaction(dividend.getDateTime(), CurrencyUnit.EUR, dividend.getAmount(),
                        dividend.getSecurity(), Type.DIVIDENDS);
        assertThat(action.process(imported, account).getCode(), is(Code.WARNING));

        // a new dividend on the day of the reversal
        imported.setDateTime(reversal.getDateTime());
        assertThat(action.process(imported, account).getCode(), is(Code.OK));
    }

    @Test
    public void testReversalHasNoIssues()
    {
        assertThat(new DividendsAndInterestCheck().execute(client), empty());
        assertThat(new FixDepositsWithSecurityCheck().execute(client), empty());
        assertThat(new TransactionCurrencyCheck().execute(client), empty());
        assertThat(reversal.getSecurity(), is(dividend.getSecurity()));
    }

    @Test
    public void testMissingCurrencyIsFixedForDividendAndReversal()
    {
        dividend.setCurrencyCode(null);
        reversal.setCurrencyCode(null);
        assertThat(reversal.getCurrencyCode(), is(nullValue()));

        var issues = new TransactionCurrencyCheck().execute(client);
        assertThat(issues.size(), is(1));

        // first fix deletes the transactions
        issues.get(0).getAvailableFixes().get(1).execute();
        assertThat(dividend.getCurrencyCode(), is(CurrencyUnit.EUR));
        assertThat(reversal.getCurrencyCode(), is(CurrencyUnit.EUR));
        assertThat(new TransactionCurrencyCheck().execute(client), empty());
    }
}
