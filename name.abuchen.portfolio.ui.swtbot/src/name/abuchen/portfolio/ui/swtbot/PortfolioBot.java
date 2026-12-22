package name.abuchen.portfolio.ui.swtbot;

import java.util.Arrays;
import java.util.Comparator;
import java.util.function.BooleanSupplier;

import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swtbot.swt.finder.SWTBot;
import org.eclipse.swtbot.swt.finder.finders.UIThreadRunnable;
import org.eclipse.swtbot.swt.finder.results.Result;
import org.eclipse.swtbot.swt.finder.waits.Conditions;
import org.eclipse.swtbot.swt.finder.waits.DefaultCondition;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotCTabItem;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotShell;
import org.junit.rules.ExternalResource;
import org.junit.runner.Description;
import org.junit.runners.model.Statement;

import name.abuchen.portfolio.ui.PortfolioPlugin;
import name.abuchen.portfolio.ui.UIConstants;

/**
 * Drives the application, which all tests share. As a rule, it closes the
 * dialogs and files a test leaves behind, so that the next test starts on the
 * welcome page.
 * <p>
 * Finds the windows of the application without asking for the active shell,
 * which is null as long as the application is not in the foreground.
 */
@SuppressWarnings("nls")
public class PortfolioBot extends ExternalResource
{
    private static final String WELCOME = "Welcome";

    /** Nested dialogs that a cleanup closes at most, in case closing one opens another. */
    private static final int MAX_DIALOGS = 10;

    private final SWTBot bot = new SWTBot();
    private final SWTBotShell window = bot.shell("Portfolio Performance");

    @Override
    public Statement apply(Statement base, Description description)
    {
        // inside of this rule, because the report must be written before the
        // cleanup closes the windows
        return super.apply(new FailureReport().apply(base, description), description);
    }

    @Override
    protected void before()
    {
        // set here because ClientInput ignores the defaults, and therefore also
        // plugin_customization.ini
        InstanceScope.INSTANCE.getNode(PortfolioPlugin.PLUGIN_ID)
                        .putBoolean(UIConstants.Preferences.UPDATE_QUOTES_AFTER_FILE_OPEN, false);

        window().cTabItem(WELCOME).activate();
    }

    @Override
    protected void after()
    {
        closeDialogs();
        closeFiles();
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

    /** Counts the open files, the welcome page, and the error log if it is shown. */
    public int countTabs()
    {
        var welcome = window().cTabItem(WELCOME).widget;
        Result<Integer> query = () -> welcome.getParent().getItemCount();
        return UIThreadRunnable.syncExec(query);
    }

    public void addDeposit(String amount)
    {
        selectMenu("Transaction", "Deposit...");

        var deposit = dialog();
        deposit.bot().comboBoxWithLabel("Account").setSelection(0);
        deposit.bot().textWithLabel("Credit Note").setText(amount);
        deposit.bot().button("Save").click();
        window().waitUntil(Conditions.shellCloses(deposit));
    }

    /** Waits for the dialog on top of the main window; most dialogs have no title to search for. */
    public SWTBotShell dialog()
    {
        waitUntil(() -> findDialog() != null, "no dialog opened");
        return new SWTBotShell(findDialog());
    }

    private Shell findDialog()
    {
        Result<Shell> query = () -> Arrays.stream(window.widget.getShells()).filter(Shell::isVisible).findFirst()
                        .orElse(null);
        return UIThreadRunnable.syncExec(query);
    }

    private void closeDialogs()
    {
        for (var ii = 0; ii < MAX_DIALOGS; ii++)
        {
            var dialog = findTopmostDialog();
            if (dialog == null)
                return;
            new SWTBotShell(dialog).close();
        }

        throw new IllegalStateException("dialogs keep opening");
    }

    /**
     * Searches all shells, because a dialog has no parent if it is opened while
     * the application is not in the foreground.
     */
    private Shell findTopmostDialog()
    {
        Result<Shell> query = () -> Arrays.stream(Display.getDefault().getShells()) //
                        .filter(s -> s != window.widget && s.isVisible()) //
                        .max(Comparator.comparingInt(PortfolioBot::depth)).orElse(null);
        return UIThreadRunnable.syncExec(query);
    }

    private static int depth(Shell shell)
    {
        var depth = 0;
        for (var parent = shell.getParent(); parent != null; parent = parent.getParent())
            depth++;
        return depth;
    }

    private void closeFiles()
    {
        for (var tab = findFileTab(); tab != null; tab = findFileTab())
            closeWithoutSaving(tab);
    }

    private void closeWithoutSaving(CTabItem tab)
    {
        new SWTBotCTabItem(tab).activate().close();

        waitUntil(() -> isDisposed(tab) || findTopmostDialog() != null, "file neither closed nor asked to save");

        var prompt = findTopmostDialog();
        if (prompt != null)
            new SWTBotShell(prompt).bot().button("No").click();

        waitUntil(() -> isDisposed(tab), "file not closed");
    }

    /** Returns any tab next to the welcome page, or null if there is none. */
    private CTabItem findFileTab()
    {
        var welcome = window().cTabItem(WELCOME).widget;
        Result<CTabItem> query = () -> Arrays.stream(welcome.getParent().getItems()).filter(t -> t != welcome)
                        .findFirst().orElse(null);
        return UIThreadRunnable.syncExec(query);
    }

    private static boolean isDisposed(CTabItem tab)
    {
        Result<Boolean> query = tab::isDisposed;
        return UIThreadRunnable.syncExec(query);
    }

    private void waitUntil(BooleanSupplier condition, String failureMessage)
    {
        bot.waitUntil(new DefaultCondition()
        {
            @Override
            public boolean test()
            {
                return condition.getAsBoolean();
            }

            @Override
            public String getFailureMessage()
            {
                return failureMessage;
            }
        });
    }
}
