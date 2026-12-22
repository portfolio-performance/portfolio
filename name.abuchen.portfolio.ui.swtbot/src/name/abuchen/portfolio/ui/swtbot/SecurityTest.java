package name.abuchen.portfolio.ui.swtbot;

import static org.eclipse.swtbot.swt.finder.matchers.WidgetMatcherFactory.allOf;
import static org.eclipse.swtbot.swt.finder.matchers.WidgetMatcherFactory.widgetOfType;
import static org.eclipse.swtbot.swt.finder.matchers.WidgetMatcherFactory.withLabel;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.eclipse.swt.widgets.Link;
import org.eclipse.swtbot.swt.finder.waits.Conditions;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotLink;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotShell;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotTable;
import org.hamcrest.Matcher;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

@SuppressWarnings("nls")
public class SecurityTest
{
    @Rule
    public final PortfolioBot app = new PortfolioBot();

    private int existingSecurities;

    @Before
    public void openSecurities()
    {
        app.openSampleFile();
        app.selectMenu("View", "All Securities");
        app.waitForViewTitle("Securities (Standard)");
        existingSecurities = table().rowCount();
    }

    @Test
    public void testCreateSecurity()
    {
        var dialog = openEmptySecurity();
        var form = dialog.bot();
        assertFalse("name is missing", form.button("OK").isEnabled());

        form.textWithLabel("Name").setText("SWTBot AG");
        form.textWithLabel("ISIN").setText("DE0007164600");
        form.textWithLabel("Symbol").setText("SWTB");
        form.textWithLabel("Note").setText("created by a test");

        form.cTabItem("Taxonomies").activate();
        selectCategory(dialog, "Asset Classes", "Equity");
        save(dialog);

        assertEquals(existingSecurities + 1, table().rowCount());
        assertSecurity("SWTBot AG", "ISIN", "DE0007164600");
        assertSecurity("SWTBot AG", "Symbol", "SWTB");
        assertSecurity("SWTBot AG", "Note", "created by a test");

        var saved = openSecurity("SWTBot AG");
        assertEquals("SWTBot AG", saved.getText());
        saved.bot().cTabItem("Taxonomies").activate();
        saved.bot().label("Equity");
    }

    @Test
    public void testInvalidISINIsRejected()
    {
        var form = openEmptySecurity().bot();
        form.textWithLabel("Name").setText("SWTBot AG");
        assertTrue(form.button("OK").isEnabled());

        // wrong check digit
        form.textWithLabel("ISIN").setText("DE0007164601");
        assertFalse(form.button("OK").isEnabled());
    }

    @Test
    public void testEditSecurityAndKeepItsQuotes()
    {
        var quotes = countQuotes("NVIDIA Corp.");
        assertTrue(quotes > 0);

        var dialog = openSecurity("NVIDIA Corp.");
        dialog.bot().textWithLabel("Name").setText("NVIDIA renamed");
        dialog.bot().textWithLabel("Symbol").setText("NEW.DE");
        dialog.bot().button("OK").click();

        // asked because the quotes might belong to the old symbol
        var question = app.dialog(dialog);
        assertEquals("Reload historical quotes?", question.getText());
        question.bot().button("Keep").click();
        app.window().waitUntil(Conditions.shellCloses(dialog));

        assertEquals(existingSecurities, table().rowCount());
        assertEquals("old name", -1, table().indexOf("NVIDIA Corp.", "Name"));
        assertSecurity("NVIDIA renamed", "Symbol", "NEW.DE");
        assertEquals(quotes, countQuotes("NVIDIA renamed"));
    }

    @Test
    public void testEditSecurityAndDeleteItsQuotes()
    {
        var dialog = openSecurity("NVIDIA Corp.");
        dialog.bot().textWithLabel("Symbol").setText("NEW.DE");
        dialog.bot().button("OK").click();

        var question = app.dialog(dialog);
        question.bot().button("Delete").click();
        app.window().waitUntil(Conditions.shellCloses(dialog));

        assertEquals(0, countQuotes("NVIDIA Corp."));
    }

    private SWTBotShell openEmptySecurity()
    {
        app.selectMenu("File", "New...", "Security");
        var search = app.dialog();
        search.bot().button("Empty instrument").click();
        app.window().waitUntil(Conditions.shellCloses(search));
        return app.dialog();
    }

    private SWTBotShell openSecurity(String name)
    {
        var table = table();
        table.select(table.indexOf(name, "Name"));
        table.contextMenu("Edit...").click();
        return app.dialog();
    }

    private void selectCategory(SWTBotShell dialog, String taxonomy, String category)
    {
        // the same link follows the heading of each taxonomy
        List<Matcher<? extends Link>> matchers = List.of(widgetOfType(Link.class),
                        withLabel(taxonomy, dialog.bot().getFinder()));
        new SWTBotLink(dialog.bot().widget(allOf(matchers))).click("New Category");

        var categories = app.dialog(dialog);
        assertEquals(taxonomy, categories.getText());
        categories.bot().table().select(category);
        categories.bot().button("OK").click();
        dialog.bot().waitUntil(Conditions.shellCloses(categories));
    }

    private void save(SWTBotShell dialog)
    {
        dialog.bot().button("OK").click();
        app.window().waitUntil(Conditions.shellCloses(dialog));
    }

    private int countQuotes(String name)
    {
        var table = table();
        table.select(table.indexOf(name, "Name"));
        app.showInformationPane("Historical Quotes");
        return app.tableWithColumns("Date", "Quote").rowCount();
    }

    private SWTBotTable table()
    {
        return app.tableWithColumns("Name", "ISIN", "Symbol");
    }

    private void assertSecurity(String name, String column, String expected)
    {
        var table = table();
        assertEquals(column, expected, table.cell(table.indexOf(name, "Name"), column));
    }
}
