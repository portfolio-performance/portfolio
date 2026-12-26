package name.abuchen.portfolio.ui.swtbot;

import static org.eclipse.swtbot.swt.finder.matchers.WidgetMatcherFactory.allOf;
import static org.eclipse.swtbot.swt.finder.matchers.WidgetMatcherFactory.widgetOfType;
import static org.eclipse.swtbot.swt.finder.matchers.WidgetMatcherFactory.withId;
import static org.eclipse.swtbot.swt.finder.matchers.WidgetMatcherFactory.withText;
import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.Widget;
import org.eclipse.swtbot.swt.finder.SWTBot;
import org.eclipse.swtbot.swt.finder.finders.UIThreadRunnable;
import org.eclipse.swtbot.swt.finder.results.ListResult;
import org.eclipse.swtbot.swt.finder.results.Result;
import org.eclipse.swtbot.swt.finder.results.VoidResult;
import org.eclipse.swtbot.swt.finder.utils.SWTUtils;
import org.eclipse.swtbot.swt.finder.waits.Conditions;
import org.eclipse.swtbot.swt.finder.waits.DefaultCondition;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotCTabItem;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotMenu;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotRootMenu;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotShell;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotTable;
import org.hamcrest.Matcher;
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
    private final ErrorRecorder errors = new ErrorRecorder();
    private final FailureReport report = new FailureReport();

    private Description test;

    @Override
    public Statement apply(Statement base, Description description)
    {
        test = description;

        // not in before(), whose failures are not reported and skip the cleanup
        var setUpAndTest = new Statement()
        {
            @Override
            public void evaluate() throws Throwable
            {
                setUp();
                base.evaluate();
            }
        };

        // inside of this rule, because the report must be written before the
        // cleanup closes the windows
        return super.apply(report.apply(setUpAndTest, description), description);
    }

    private void setUp()
    {
        // set here because ClientInput ignores the defaults, and therefore also
        // plugin_customization.ini
        InstanceScope.INSTANCE.getNode(PortfolioPlugin.PLUGIN_ID)
                        .putBoolean(UIConstants.Preferences.UPDATE_QUOTES_AFTER_FILE_OPEN, false);

        window().cTabItem(WELCOME).activate();

        // an error of a job started earlier does not belong to this test
        waitForBackgroundJobs();
        Platform.addLogListener(errors);
    }

    @Override
    protected void after()
    {
        Platform.removeLogListener(errors);
        try
        {
            // a job might still open a dialog, for example the price update
            cleanUp("cleanup-jobs", this::waitForBackgroundJobs);
        }
        finally
        {
            cleanUp("cleanup-windows", () -> {
                closeDialogs();
                closeFiles();
            });
        }
    }

    /** Reports a failure under its own name to keep the report of the test. */
    private void cleanUp(String step, Runnable action)
    {
        try
        {
            action.run();
        }
        catch (RuntimeException | Error e)
        {
            report.write(e, test, "." + step);
            throw e;
        }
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
    public void selectMenu(String menu, String... path)
    {
        window.menu().menu(menu).menu(path).click();
    }

    /** Selects one of several entries with the same label. */
    public void selectMenu(String menu, String entry, int occurrence)
    {
        window.menu().menu(menu).menu(entry, false, occurrence).click();
    }

    /** Opens the preferences; macOS shows the entry in the application menu. */
    public SWTBotShell openPreferences()
    {
        Result<MenuItem> query = () -> {
            var menu = Display.getDefault().getSystemMenu();
            return menu == null ? null
                            : Arrays.stream(menu.getItems()).filter(i -> i.getID() == SWT.ID_PREFERENCES).findFirst()
                                            .orElse(null);
        };
        var item = UIThreadRunnable.syncExec(query);
        if (item != null)
            new SWTBotMenu(item).click();
        else
            selectMenu("Help", "Preferences...");
        return dialogWithTitle("Settings");
    }

    /** Lists the entries of a menu of the menu bar, without submenus. */
    public List<String> enabledMenuEntries(String menu)
    {
        var item = window.menu().menu(menu);
        ListResult<String> query = () -> Arrays.stream(item.widget.getMenu().getItems())
                        .filter(i -> (i.getStyle() & (SWT.CASCADE | SWT.SEPARATOR)) == 0 && i.isEnabled())
                        .map(i -> SWTUtils.getText(i).replace("&", "")).toList();
        return UIThreadRunnable.syncExec(query);
    }

    /**
     * Returns the menu of a button that creates its menu on every click. The
     * menu does not open, because an open menu blocks the UI thread on macOS.
     */
    public SWTBotRootMenu toolbarMenu(String tooltip)
    {
        var button = window().toolbarButtonWithTooltip(tooltip);
        var menu = new AtomicReference<Menu>();

        // SWT sends this event for a new widget before it opens pending menus
        Listener catchMenu = event -> {
            if (event.widget instanceof Menu created && menu.compareAndSet(null, created))
                created.setVisible(false);
        };

        VoidResult start = () -> Display.getDefault().addFilter(SWT.Skin, catchMenu);
        VoidResult stop = () -> Display.getDefault().removeFilter(SWT.Skin, catchMenu);
        UIThreadRunnable.syncExec(start);
        try
        {
            button.click();
            waitUntil(() -> menu.get() != null, "no menu created: " + tooltip);
        }
        finally
        {
            UIThreadRunnable.syncExec(stop);
        }
        return new SWTBotRootMenu(menu.get());
    }

    /** Waits until the active view has the title; the sidebar shows some of the titles, too. */
    public void waitForViewTitle(String title)
    {
        List<Matcher<? extends Label>> matchers = List.of(widgetOfType(Label.class),
                        withId(UIConstants.CSS.CLASS_NAME, UIConstants.CSS.HEADING1), withText(title));
        window().widget(allOf(matchers));
    }

    /** Shows a page of the pane below the view, for example "Trades". */
    public void showInformationPane(String page)
    {
        window().toolbarButton(page).click();
    }

    /** Waits for the background jobs before looking at the errors. */
    public void assertNoErrorLogged(String context)
    {
        waitForBackgroundJobs();
        assertEquals("errors logged: " + context, "", String.join("\n", errors.getErrors()));
    }

    /** Finds the only visible table with these columns; most views show more than one table. */
    public SWTBotTable tableWithColumns(String... columns)
    {
        return tableWithColumns(window, columns);
    }

    public SWTBotTable tableWithColumns(SWTBotShell shell, String... columns)
    {
        waitUntil(() -> findTables(shell, columns).size() == 1, () -> findTables(shell, columns).size()
                        + " instead of one table with the columns " + Arrays.toString(columns));
        return new SWTBotTable(findTables(shell, columns).getFirst());
    }

    private static List<Table> findTables(SWTBotShell shell, String... columns)
    {
        ListResult<Table> query = () -> {
            var tables = new ArrayList<Table>();
            collectTables(shell.widget, tables);
            tables.removeIf(table -> !Arrays.stream(table.getColumns()).map(TableColumn::getText).toList()
                            .containsAll(List.of(columns)));
            return tables;
        };
        return UIThreadRunnable.syncExec(query);
    }

    private static void collectTables(Composite parent, List<Table> tables)
    {
        for (var child : parent.getChildren())
        {
            if (child instanceof Table table && table.isVisible())
                tables.add(table);
            else if (child instanceof Composite composite)
                collectTables(composite, tables);
        }
    }

    public void waitUntilDisposed(Widget widget)
    {
        waitUntil(() -> isDisposed(widget), "still shown: " + widget);
    }

    /** Counts the open files, the welcome page, and the error log if it is shown. */
    public int countTabs()
    {
        var welcome = window().cTabItem(WELCOME).widget;
        Result<Integer> query = () -> welcome.getParent().getItemCount();
        return UIThreadRunnable.syncExec(query);
    }

    public void waitForFile(String label)
    {
        window().cTabItem(label);
    }

    /** Closes a file that has no unsaved changes. */
    public void closeFile(String label)
    {
        var tab = window().cTabItem(label).activate();
        selectMenu("File", "Close File");
        waitUntil(() -> isDisposed(tab.widget), "file not closed, probably it has unsaved changes");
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

    /**
     * Waits for a dialog to open; most dialogs have no title to search for.
     *
     * @param known
     *            the dialogs that are open already
     */
    public SWTBotShell dialog(SWTBotShell... known)
    {
        waitUntil(() -> findDialog(known) != null, "no dialog opened");
        return new SWTBotShell(findDialog(known));
    }

    /** Waits for a dialog that opens after another one, for example after a progress dialog. */
    public SWTBotShell dialogWithTitle(String title)
    {
        waitUntil(() -> findDialogWithTitle(title) != null, "no dialog with the title " + title);
        return new SWTBotShell(findDialogWithTitle(title));
    }

    /**
     * Searches all shells, because a dialog has no parent if it is opened while
     * the application is not in the foreground.
     */
    private Shell findDialog(SWTBotShell... known)
    {
        var ignored = Stream.concat(Stream.of(window), Stream.of(known)).map(s -> s.widget).toList();
        Result<Shell> query = () -> Arrays.stream(Display.getDefault().getShells()) //
                        // popups, for example content proposals, have no title bar
                        .filter(s -> s.isVisible() && (s.getStyle() & SWT.TITLE) != 0 && !ignored.contains(s)) //
                        .findFirst().orElse(null);
        return UIThreadRunnable.syncExec(query);
    }

    private static Shell findDialogWithTitle(String title)
    {
        Result<Shell> query = () -> Arrays.stream(Display.getDefault().getShells()) //
                        .filter(s -> s.isVisible() && title.equals(s.getText())) //
                        .findFirst().orElse(null);
        return UIThreadRunnable.syncExec(query);
    }

    private void waitForBackgroundJobs()
    {
        waitUntil(() -> activeJobs().isEmpty(), () -> "background jobs still running: " + activeJobs());
    }

    private static List<String> activeJobs()
    {
        return Arrays.stream(Job.getJobManager().find(null)) //
                        .filter(job -> job.getState() == Job.RUNNING || job.getState() == Job.WAITING) //
                        .map(job -> job.getName() + " (" + job.getClass().getName() + ")").toList();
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

    /** Finds the dialog, or popup, that has to be closed first. */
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

    private static boolean isDisposed(Widget widget)
    {
        Result<Boolean> query = widget::isDisposed;
        return UIThreadRunnable.syncExec(query);
    }

    private void waitUntil(BooleanSupplier condition, String failureMessage)
    {
        waitUntil(condition, () -> failureMessage);
    }

    private void waitUntil(BooleanSupplier condition, Supplier<String> failureMessage)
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
                return failureMessage.get();
            }
        });
    }
}
