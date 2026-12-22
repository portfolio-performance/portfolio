package name.abuchen.portfolio.ui.swtbot;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.eclipse.swtbot.swt.finder.waits.Conditions;
import org.junit.Rule;
import org.junit.Test;

@SuppressWarnings("nls")
public class DepositTest
{
    @Rule
    public final FailureReport failureReport = new FailureReport();

    private final PortfolioBot app = new PortfolioBot();

    @Test
    public void testDepositAddsTransaction()
    {
        app.openSampleFile();

        app.selectMenu("View", "All transactions");
        app.window().label("All transactions (102 transactions)");

        app.selectMenu("Transaction", "Deposit...");

        var deposit = app.dialog();
        var form = deposit.bot();
        assertFalse("must not be saved without account and amount", form.button("Save").isEnabled());

        form.comboBoxWithLabel("Account").setSelection(0);
        form.textWithLabel("Credit Note").setText("1234.56");
        form.button("Save").click();
        app.window().waitUntil(Conditions.shellCloses(deposit));

        app.window().label("All transactions (103 transactions)");

        // the latest transaction comes first
        var transactions = app.window().table();
        assertEquals("Deposit", transactions.cell(0, "Type"));
        assertEquals("1,234.56", transactions.cell(0, "Amount"));
    }
}
