package name.abuchen.portfolio.ui.swtbot;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.eclipse.swtbot.swt.finder.waits.Conditions;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotShell;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.RuleChain;
import org.junit.rules.TemporaryFolder;

@SuppressWarnings("nls")
public class ImportTest
{
    private static final int EXISTING_TRANSACTIONS = 102;

    private final TemporaryFolder folder = new TemporaryFolder();
    private final PortfolioBot app = new PortfolioBot();

    @Rule
    public final RuleChain rules = RuleChain.outerRule(folder).around(app);

    @Before
    public void openTransactions()
    {
        app.openSampleFile();
        app.selectMenu("View", "All transactions");
        waitForTransactions(EXISTING_TRANSACTIONS);
    }

    @Test
    public void testImportCSV() throws IOException
    {
        try (var picker = NativeFileDialog.picks(copy("portfolio-transactions.csv")))
        {
            app.selectMenu("File", "Import", "CSV files (comma-separated values)");
        }

        var wizard = app.dialog();
        var page = wizard.bot();
        page.comboBoxWithLabel("Type of data:").setSelection("Portfolio Transactions");
        var delimiters = page.comboBoxWithLabel("Delimiter:");
        delimiters.setSelection(Stream.of(delimiters.items()).filter(i -> i.startsWith("Comma")).findFirst()
                        .orElseThrow());
        // the first row shows the fields the columns are mapped to
        assertEquals(1 + 4, app.tableWithColumns(wizard, "Security Name").rowCount());
        page.button("Next >").click();

        // new security and three transactions
        waitForExtractedItems(wizard, 4);
        var errors = app.tableWithColumns(wizard, "Error Messages");
        assertEquals(1, errors.rowCount());
        assertTrue(errors.cell(0, 0), errors.cell(0, 0).contains("not a date"));
        page.button("Finish").click();
        app.window().waitUntil(Conditions.shellCloses(wizard));

        waitForTransactions(EXISTING_TRANSACTIONS + 3);
        assertTransaction("Jun 5, 2024", "Buy", "Imported AG", "250.00", "0.50", "250.50");
        assertTransaction("Jun 4, 2024", "Sell", "NVIDIA Corp.", "300.00", "5.00", "290.00");
        assertTransaction("Jun 3, 2024", "Buy", "NVIDIA Corp.", "1,000.00", "5.00", "1,005.00");
    }

    @Test
    public void testImportPDF() throws IOException
    {
        try (var picker = NativeFileDialog.picks(copy("ingdiba-kauf.pdf")))
        {
            app.selectMenu("File", "Import", "PDF Bank Documents");
        }

        var wizard = app.dialogWithTitle("Import transactions from PDF files");
        // new security and purchase
        waitForExtractedItems(wizard, 2);
        wizard.bot().button("Finish").click();
        app.window().waitUntil(Conditions.shellCloses(wizard));

        waitForTransactions(EXISTING_TRANSACTIONS + 1);
        assertTransaction("Nov 17, 2015", "Buy", "iSh.STOXX Europe 600 U.ETF DE Inhaber-Anteile", "533.39", "",
                        "533.39");
    }

    /** The wizard page extracts the items in a background job. */
    private void waitForExtractedItems(SWTBotShell wizard, int count)
    {
        var table = app.tableWithColumns(wizard, "Status", "Offset Account");
        app.window().waitUntil(Conditions.tableHasRows(table, count));
    }

    private Path copy(String sample) throws IOException
    {
        var file = folder.getRoot().toPath().resolve(sample);
        try (var in = ImportTest.class.getResourceAsStream(sample))
        {
            Files.copy(in, file);
        }
        return file;
    }

    private void waitForTransactions(int count)
    {
        app.waitForViewTitle("All transactions (" + count + " transactions)");
    }

    private void assertTransaction(String date, String type, String security, String amount, String fees, String net)
    {
        var table = app.tableWithColumns("Type", "Offset Account", "Note");
        // the date is followed by the time if the document contains one
        var row = IntStream.range(0, table.rowCount()).filter(i -> table.cell(i, "Date").startsWith(date)).findFirst()
                        .orElseThrow(() -> new AssertionError("no transaction on " + date));
        assertEquals(type, table.cell(row, "Type"));
        assertEquals(security, table.cell(row, "Security"));
        assertEquals(amount, table.cell(row, "Amount"));
        assertEquals(fees, table.cell(row, "Fees"));
        assertEquals(net, table.cell(row, "Net Transaction Value"));
    }
}
