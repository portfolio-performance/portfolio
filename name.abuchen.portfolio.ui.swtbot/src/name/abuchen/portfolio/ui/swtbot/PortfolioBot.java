package name.abuchen.portfolio.ui.swtbot;

import java.util.Arrays;

import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swtbot.swt.finder.SWTBot;
import org.eclipse.swtbot.swt.finder.finders.UIThreadRunnable;
import org.eclipse.swtbot.swt.finder.results.Result;
import org.eclipse.swtbot.swt.finder.waits.DefaultCondition;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotShell;

import name.abuchen.portfolio.ui.PortfolioPlugin;
import name.abuchen.portfolio.ui.UIConstants;

/**
 * Finds the windows of the application without asking for the active shell,
 * which is null as long as the application is not in the foreground.
 */
@SuppressWarnings("nls")
public class PortfolioBot
{
    private final SWTBot bot = new SWTBot();
    private final SWTBotShell window = bot.shell("Portfolio Performance");

    public PortfolioBot()
    {
        // set here because ClientInput ignores the defaults, and therefore also
        // plugin_customization.ini
        InstanceScope.INSTANCE.getNode(PortfolioPlugin.PLUGIN_ID)
                        .putBoolean(UIConstants.Preferences.UPDATE_QUOTES_AFTER_FILE_OPEN, false);
    }

    public void openSampleFile()
    {
        var label = "Open the Kommer sample file";
        window().link("<a>" + label + "</a>").click(label);
        window().cTabItem("kommer");
    }

    public SWTBot window()
    {
        return window.bot();
    }

    /** Selects an entry of the menu bar, for example "View", "All transactions". */
    public void selectMenu(String menu, String entry)
    {
        window.menu().menu(menu).menu(entry).click();
    }

    /** Waits for the dialog on top of the main window; most dialogs have no title to search for. */
    public SWTBotShell dialog()
    {
        bot.waitUntil(new DefaultCondition()
        {
            @Override
            public boolean test()
            {
                return findDialog() != null;
            }

            @Override
            public String getFailureMessage()
            {
                return "no dialog opened";
            }
        });
        return new SWTBotShell(findDialog());
    }

    private Shell findDialog()
    {
        Result<Shell> query = () -> Arrays.stream(window.widget.getShells()).filter(Shell::isVisible).findFirst()
                        .orElse(null);
        return UIThreadRunnable.syncExec(query);
    }
}
