package name.abuchen.portfolio.ui.swtbot;

import static org.junit.Assert.assertEquals;

import org.eclipse.swtbot.swt.finder.waits.Conditions;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotShell;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotTable;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

@SuppressWarnings("nls")
public class TransactionTest
{
    private static final String SECURITY = "iShares Core Euro Government Bond UCITS ETF (Dist)";
    private static final int EXISTING_TRANSACTIONS = 102;

    /** Entered with every transaction, to find it in the table. */
    private static final String NOTE = "entered by SWTBot";

    @Rule
    public final PortfolioBot app = new PortfolioBot();

    @Before
    public void openTransactions()
    {
        app.openSampleFile();
        app.selectMenu("View", "All transactions");
        waitForTransactions(EXISTING_TRANSACTIONS);
    }

    @Test
    public void testBuy()
    {
        enterBuy();

        assertTransaction("Type", "Buy");
        assertTransaction("Security", SECURITY);
        assertTransaction("Quote", "100.00");
        assertTransaction("Amount", "1,000.00");
        assertTransaction("Fees", "5.00");
        assertTransaction("Net Transaction Value", "1,005.00");
        assertTransaction("Account", "Brokerage Account");
        assertTransaction("Offset Account", "Deposit Account");
    }

    @Test
    public void testSell()
    {
        var dialog = openDialog("Sell...");
        var form = dialog.bot();
        form.comboBoxWithLabel("Security").setSelection(SECURITY);
        form.comboBoxWithLabel("Securities Account").setSelection("Brokerage Account");
        form.textWithLabel("Shares").setText("5");
        form.textWithLabel("x Quote").setText("110");
        form.textWithLabel("- Fees").setText("5");
        form.textWithLabel("- Taxes").setText("10");
        assertEquals("535.00", form.textWithLabel("= Credit Note").getText());
        save(dialog);

        waitForTransactions(EXISTING_TRANSACTIONS + 1);
        assertTransaction("Type", "Sell");
        assertTransaction("Amount", "550.00");
        assertTransaction("Fees", "5.00");
        assertTransaction("Taxes", "10.00");
        assertTransaction("Net Transaction Value", "535.00");
    }

    @Test
    public void testDividend()
    {
        var dialog = openDialog("Dividend...");
        var form = dialog.bot();
        form.comboBoxWithLabel("Security").setSelection(SECURITY);
        form.comboBoxWithLabel("Account").setSelection("Deposit Account");
        form.textWithLabel("Gross Value").setText("50");
        form.textWithLabel("Taxes").setText("12.50");
        assertEquals("37.50", form.textWithLabel("Credit Note").getText());
        save(dialog);

        waitForTransactions(EXISTING_TRANSACTIONS + 1);
        assertTransaction("Type", "Dividend");
        assertTransaction("Security", SECURITY);
        assertTransaction("Amount", "50.00");
        assertTransaction("Taxes", "12.50");
        assertTransaction("Net Transaction Value", "37.50");
    }

    @Test
    public void testTransferBetweenAccounts()
    {
        var dialog = openDialog("Transfer between accounts...");
        var form = dialog.bot();
        form.comboBoxWithLabel("From").setSelection("Deposit Account");
        form.comboBoxWithLabel("To").setSelection("Call Money Account");
        form.textWithLabel("Amount").setText("250");
        save(dialog);

        waitForTransactions(EXISTING_TRANSACTIONS + 1);
        assertTransaction("Amount", "250.00");
        assertTransaction("Account", "Deposit Account");
        assertTransaction("Offset Account", "Call Money Account");
    }

    @Test
    public void testEdit()
    {
        enterBuy();

        selectTransaction().contextMenu("Edit transaction...").click();
        var dialog = app.dialog();
        assertEquals("1,005.00", dialog.bot().textWithLabel("= Debit Note").getText());
        dialog.bot().textWithLabel("Shares").setText("20");
        save(dialog);

        waitForTransactions(EXISTING_TRANSACTIONS + 1);
        assertTransaction("Amount", "2,000.00");
        assertTransaction("Net Transaction Value", "2,005.00");
    }

    @Test
    public void testDelete()
    {
        enterBuy();

        selectTransaction().contextMenu("Delete").click();

        waitForTransactions(EXISTING_TRANSACTIONS);
        assertEquals("deleted transaction", -1, table().indexOf(NOTE, "Note"));
    }

    private void enterBuy()
    {
        var dialog = openDialog("Buy...");
        var form = dialog.bot();
        form.comboBoxWithLabel("Security").setSelection(SECURITY);
        form.comboBoxWithLabel("Securities Account").setSelection("Brokerage Account");
        form.textWithLabel("Shares").setText("10");
        form.textWithLabel("x Quote").setText("100");
        form.textWithLabel("+ Fees").setText("5");
        assertEquals("1,005.00", form.textWithLabel("= Debit Note").getText());
        save(dialog);

        waitForTransactions(EXISTING_TRANSACTIONS + 1);
    }

    private SWTBotShell openDialog(String transactionType)
    {
        app.selectMenu("Transaction", transactionType);
        var dialog = app.dialog();
        dialog.bot().textWithLabel("Note").setText(NOTE);
        return dialog;
    }

    private void save(SWTBotShell dialog)
    {
        dialog.bot().button("Save").click();
        app.window().waitUntil(Conditions.shellCloses(dialog));
    }

    private void waitForTransactions(int count)
    {
        app.waitForViewTitle("All transactions (" + count + " transactions)");
    }

    private SWTBotTable table()
    {
        return app.tableWithColumns("Type", "Offset Account", "Note");
    }

    private SWTBotTable selectTransaction()
    {
        var table = table();
        table.select(table.indexOf(NOTE, "Note"));
        return table;
    }

    private void assertTransaction(String column, String expected)
    {
        var table = table();
        assertEquals(column, expected, table.cell(table.indexOf(NOTE, "Note"), column));
    }
}
