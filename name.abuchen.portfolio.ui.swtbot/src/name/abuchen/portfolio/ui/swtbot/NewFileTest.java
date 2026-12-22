package name.abuchen.portfolio.ui.swtbot;

import static org.eclipse.swtbot.swt.finder.matchers.WidgetMatcherFactory.allOf;
import static org.eclipse.swtbot.swt.finder.matchers.WidgetMatcherFactory.widgetOfType;
import static org.eclipse.swtbot.swt.finder.matchers.WidgetMatcherFactory.withStyle;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Text;
import org.eclipse.swtbot.swt.finder.finders.UIThreadRunnable;
import org.eclipse.swtbot.swt.finder.results.VoidResult;
import org.eclipse.swtbot.swt.finder.waits.Conditions;
import org.hamcrest.Matcher;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.RuleChain;
import org.junit.rules.TemporaryFolder;

@SuppressWarnings("nls")
public class NewFileTest
{
    private static final String PASSWORD = "secret-123";

    private final TemporaryFolder folder = new TemporaryFolder();
    private final PortfolioBot app = new PortfolioBot();

    // the application has to close the file before the folder is deleted
    @Rule
    public final RuleChain rules = RuleChain.outerRule(folder).around(app);

    @Test
    public void testSaveAndReopenAsXML() throws Exception
    {
        var file = folder.getRoot().toPath().resolve("created.xml");

        createFile();
        saveAs("XML", file);
        app.waitForFile("created.xml");
        assertTrue(Files.readString(file).startsWith("<client>"));

        app.closeFile("created.xml");
        open(file);

        assertContent();
    }

    @Test
    public void testSaveAndReopenWithPassword() throws Exception
    {
        var file = folder.getRoot().toPath().resolve("created.portfolio");

        createFile();
        saveAs("Password protected (AES-256)", file);

        var dialog = app.dialog();
        dialog.bot().textWithLabel("Password").setText(PASSWORD);
        assertFalse("password not repeated", dialog.bot().button("OK").isEnabled());
        dialog.bot().textWithLabel("Repeat").setText(PASSWORD);
        dialog.bot().button("OK").click();
        app.window().waitUntil(Conditions.shellCloses(dialog));

        app.waitForFile("created.portfolio");
        assertEquals("PORTFOLIO", new String(Files.readAllBytes(file), 0, 9));

        app.closeFile("created.portfolio");
        open(file);
        enterPassword("wrong password");
        enterPassword(PASSWORD);

        assertContent();
    }

    private void createFile()
    {
        app.selectMenu("File", "New...", "File");

        var wizard = app.dialog();
        var page = wizard.bot();
        page.comboBoxWithLabel("Currency").setSelection("USD (US dollar)");
        page.button("Next >").click();

        page.textWithLabel("Securities Account").setText("My Depot");
        page.textWithLabel("Reference Account").setText("My Account");
        assertFalse("needs a securities account", page.button("Next >").isEnabled());
        page.button("Add").click();
        page.button("Next >").click();

        page.textWithLabel("Account").setText("My Savings");
        page.button("Add").click();
        page.button("Next >").click();

        var taxonomies = page.table();
        taxonomies.doubleClick(taxonomies.indexOf("Asset Classes"), 0);
        page.button("Finish").click();
        app.window().waitUntil(Conditions.shellCloses(wizard));

        app.waitForFile("unnamed");
        app.addDeposit("1234.56");
    }

    private void saveAs(String format, Path file)
    {
        app.selectMenu("File", "Save");

        var dialog = app.dialog();
        assertEquals("Pick file format", dialog.getText());
        dialog.bot().radio(format).click();

        try (var picker = NativeFileDialog.picks(file))
        {
            dialog.bot().button("OK").click();
        }
    }

    private void open(Path file)
    {
        try (var picker = NativeFileDialog.picks(file))
        {
            app.selectMenu("File", "Open...");
        }
        app.waitForFile(file.getFileName().toString());
    }

    private void enterPassword(String password)
    {
        List<Matcher<? extends Text>> matchers = List.of(widgetOfType(Text.class),
                        withStyle(SWT.PASSWORD, "SWT.PASSWORD"));
        var field = app.window().widget(allOf(matchers));

        VoidResult enter = () -> {
            field.setText(password);
            field.notifyListeners(SWT.DefaultSelection, new Event());
        };
        UIThreadRunnable.syncExec(enter);

        // loading the file replaces the field, also if the password is wrong
        app.waitUntilDisposed(field);
    }

    private void assertContent()
    {
        // the tab opens before the file is loaded; until then, the View menu is
        // incomplete
        app.waitForViewTitle("Statement of Assets (Standard)");

        app.selectMenu("View", "Deposit Accounts");
        app.waitForViewTitle("Deposit Accounts");
        var accounts = app.tableWithColumns("Account", "Balance");
        assertEquals(2, accounts.rowCount());
        assertEquals("1,234.56", accounts.cell(accounts.indexOf("My Account", "Account"), "Balance"));
        assertEquals("0.00", accounts.cell(accounts.indexOf("My Savings", "Account"), "Balance"));
        assertEquals("USD", accounts.cell(accounts.indexOf("My Savings", "Account"), "Currency"));

        app.selectMenu("View", "Securities Accounts");
        app.waitForViewTitle("Securities Accounts");
        var portfolios = app.tableWithColumns("Securities Account", "Reference Account");
        assertEquals(1, portfolios.rowCount());
        assertEquals("My Depot", portfolios.cell(0, "Securities Account"));
        assertEquals("My Account", portfolios.cell(0, "Reference Account"));

        assertTrue(app.enabledMenuEntries("View").contains("Asset Classes"));
    }
}
