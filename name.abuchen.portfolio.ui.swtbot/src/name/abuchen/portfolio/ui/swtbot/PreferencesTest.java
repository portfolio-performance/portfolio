package name.abuchen.portfolio.ui.swtbot;

import static org.hamcrest.CoreMatchers.allOf;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.swt.custom.CLabel;
import org.eclipse.swtbot.swt.finder.matchers.WidgetMatcherFactory;
import org.eclipse.swtbot.swt.finder.waits.Conditions;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotShell;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotTreeItem;
import org.junit.Rule;
import org.junit.Test;

@SuppressWarnings("nls")
public class PreferencesTest
{
    private static final List<String> PAGES = List.of("General", "Update Quotes", "Presets", "Backups", //
                    "Presentation", "Language", "Theme", "Formatting", //
                    "Calendar", //
                    "API Keys", "Portfolio Performance (built-in)", "Alpha Vantage", "CoinGecko", "DivvyDiary",
                    "EOD Historical Data", "Finnhub", "PWP Leeway UG", "myDividends24", "Sifting", "Twelve Data",
                    "Quandl", //
                    "MCP Server & REST API", "Proxy", "Experimental Features");

    private static final String DOUBLE_CLICK = "Double click cell to edit";

    @Rule
    public final PortfolioBot app = new PortfolioBot();

    @Test
    public void testEveryPageOpensAndLogsNoError()
    {
        app.openSampleFile();
        var dialog = app.openPreferences();

        var items = new ArrayList<SWTBotTreeItem>();
        for (var root : dialog.bot().tree().getAllItems())
        {
            items.add(root);
            items.addAll(List.of(root.getItems()));
        }
        // the page for updates exists only if the product can update itself
        assertEquals(PAGES, items.stream().map(SWTBotTreeItem::getText).filter(t -> !"Updates".equals(t)).toList());

        for (var item : items)
        {
            item.select();
            // the title above the page; a label shows a single & only if it is doubled
            dialog.bot().widget(allOf(WidgetMatcherFactory.widgetOfType(CLabel.class),
                            WidgetMatcherFactory.withText(item.getText().replace("&", "&&"))));
            app.assertNoErrorLogged(item.getText());
        }

        close(dialog, "Cancel");
    }

    @Test
    public void testChangedPreferenceIsKept()
    {
        try
        {
            assertTrue(isDoubleClickEnabled(openGeneralPage()));

            var dialog = openGeneralPage();
            dialog.bot().checkBox(DOUBLE_CLICK).deselect();
            close(dialog, "Apply and Close");

            assertFalse(isDoubleClickEnabled(openGeneralPage()));
        }
        finally
        {
            // all tests share the preferences
            InstanceScope.INSTANCE.getNode("name.abuchen.portfolio.ui").remove("DOUBLE_CLICK_CELL_TO_EDIT");
        }
    }

    private SWTBotShell openGeneralPage()
    {
        var dialog = app.openPreferences();
        dialog.bot().tree().getTreeItem("General").select();
        return dialog;
    }

    private boolean isDoubleClickEnabled(SWTBotShell dialog)
    {
        var isChecked = dialog.bot().checkBox(DOUBLE_CLICK).isChecked();
        close(dialog, "Cancel");
        return isChecked;
    }

    private void close(SWTBotShell dialog, String button)
    {
        dialog.bot().button(button).click();
        app.window().waitUntil(Conditions.shellCloses(dialog));
    }
}
