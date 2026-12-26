package name.abuchen.portfolio.ui.swtbot;

import static org.junit.Assert.assertEquals;

import java.util.List;

import org.junit.Rule;
import org.junit.Test;

@SuppressWarnings("nls")
public class ViewTourTest
{
    private record View(String menuEntry, String title)
    {
    }

    private static final List<View> VIEWS = List.of( //
                    new View("All Securities", "Securities (Standard)"), //
                    new View("Indices", "Securities Indices (Standard)"), //
                    new View("Asia", "Securities Asia (Standard)"), //
                    new View("Deposit Accounts", "Deposit Accounts"), //
                    new View("Securities Accounts", "Securities Accounts"), //
                    new View("Grouped Accounts", "Grouped Accounts"), //
                    new View("Investment Plans", "Investment Plans"), //
                    new View("All transactions", "All transactions (102 transactions)"), //
                    new View("Statement of Assets", "Statement of Assets (Standard)"), //
                    new View("- Chart", "Statement of Assets - History (Standard)"), //
                    new View("- Holdings", "Statement of Assets - Holdings"), //
                    new View("Performance", "Dashboard"), //
                    new View("- Calculation", "Performance Calculation"), //
                    new View("- Chart", "Performance Chart (Standard)"), //
                    new View("- Return / Volatility", "Historical Returns and Volatility (Standard)"), //
                    new View("- Securities", "Security Performance (Standard)"), //
                    new View("- Payments", "∑"), //
                    new View("- Trades", "Trades"), //
                    new View("Asset Classes", "Asset Classes"), //
                    new View("Asset Allocation", "Asset Allocation"), //
                    new View("Industries (GICS, Sectors)", "Industries (GICS, Sectors)"), //
                    new View("Regions", "Regions"), //
                    new View("Regions (MSCI)", "Regions (MSCI)"), //
                    new View("Currencies", "Currencies"), //
                    new View("Settings", "Settings"), //
                    new View("Price Update Status", "Price Update Status"));

    @Rule
    public final PortfolioBot app = new PortfolioBot();

    @Test
    public void testEveryViewShowsItsTitleAndLogsNoError()
    {
        app.openSampleFile();

        var entries = app.enabledMenuEntries("View");
        assertEquals("entries of the View menu", VIEWS.stream().map(View::menuEntry).toList(), entries);

        for (var ii = 0; ii < entries.size(); ii++)
        {
            var entry = entries.get(ii);

            // two views have the same menu entry "- Chart"
            var occurrence = (int) entries.subList(0, ii).stream().filter(entry::equals).count();
            app.selectMenu("View", entry, occurrence);

            app.waitForViewTitle(VIEWS.get(ii).title());
            app.assertNoErrorLogged("view " + entry);
        }
    }
}
