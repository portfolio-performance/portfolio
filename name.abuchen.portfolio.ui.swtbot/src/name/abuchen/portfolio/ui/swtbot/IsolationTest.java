package name.abuchen.portfolio.ui.swtbot;

import static org.junit.Assert.assertEquals;

import org.junit.Rule;
import org.junit.Test;

/**
 * Each test leaves a modified file and an open dialog behind. Whichever runs
 * second fails unless the cleanup of {@link PortfolioBot} works.
 */
@SuppressWarnings("nls")
public class IsolationTest
{
    @Rule
    public final PortfolioBot app = new PortfolioBot();

    @Test
    public void testFirstLeavesModifiedFileAndDialog()
    {
        modifySampleFileAndLeaveDialogOpen();
    }

    @Test
    public void testSecondLeavesModifiedFileAndDialog()
    {
        modifySampleFileAndLeaveDialogOpen();
    }

    private void modifySampleFileAndLeaveDialogOpen()
    {
        assertEquals("only the welcome page is open", 1, app.countTabs());

        app.openSampleFile();
        app.selectMenu("View", "All transactions");
        app.window().label("All transactions (102 transactions)");

        app.addDeposit("1234.56");
        app.window().label("All transactions (103 transactions)");

        app.selectMenu("Transaction", "Deposit...");
        app.dialog();
    }
}
