package name.abuchen.portfolio.ui.swtbot;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swtbot.swt.finder.finders.UIThreadRunnable;
import org.eclipse.swtbot.swt.finder.results.ListResult;
import org.eclipse.swtbot.swt.finder.results.Result;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotRootMenu;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotTable;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotTableColumn;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

@SuppressWarnings("nls")
public class StatementOfAssetsTest
{
    /** An entry of the menu; some labels occur twice in the same submenu. */
    private record Entry(List<String> path, int occurrence)
    {
    }

    private record Sorting(TableColumn column, int direction)
    {
    }

    private static final Pattern EQUITY = Pattern.compile("Equity \\((\\d+)\\)");

    @Rule
    public final PortfolioBot app = new PortfolioBot();

    private SWTBotTable table;

    @Before
    public void openView()
    {
        app.openSampleFile();
        app.selectMenu("View", "Statement of Assets");
        app.waitForViewTitle("Statement of Assets (Standard)");
        table = app.tableWithColumns("Name", "Market Value");
    }

    @Test
    public void testEveryColumnCanBeAddedAndSorted()
    {
        var gearMenu = app.toolbarMenu("Show or hide columns");
        var defaultColumns = columns();

        var added = new ArrayList<TableColumn>();
        for (var entry : hiddenColumns(gearMenu))
        {
            click(gearMenu, entry);
            app.assertNoErrorLogged("adding the column " + entry);

            var columns = new ArrayList<>(columns());
            columns.removeAll(defaultColumns);
            columns.removeAll(added);
            assertEquals("columns added by " + entry, 1, columns.size());
            added.addAll(columns);
        }

        assertEquals("columns still hidden", List.of(), hiddenColumns(gearMenu));
        assertEquals("adjust the number if a column was added", 94, added.size());

        var notSortable = columns().stream().filter(column -> !isSortable(column)).map(this::label).toList();
        assertEquals("columns without sorting", List.of("Exchange Rate"), notSortable);
    }

    @Test
    public void testSortByName()
    {
        var ascending = equityPositions().stream().sorted(String.CASE_INSENSITIVE_ORDER).toList();
        assertNotEquals("names must differ to see the sorting", ascending, ascending.reversed());

        var header = table.header("Name");

        header.click();
        assertEquals(ascending.reversed(), equityPositions());

        header.click();
        assertEquals(ascending, equityPositions());
    }

    /** Clicks twice on the header of the column, to sort in both directions. */
    private boolean isSortable(TableColumn column)
    {
        var label = label(column);
        var before = sorting();
        var header = new SWTBotTableColumn(column, table.widget);

        header.click();
        app.assertNoErrorLogged("sorting by " + label);
        if (before.equals(sorting()))
            return false;
        assertEquals("sorting by " + label, new Sorting(column, SWT.DOWN), sorting());

        header.click();
        app.assertNoErrorLogged("sorting by " + label + " again");
        assertEquals("sorting by " + label + " again", new Sorting(column, SWT.UP), sorting());
        return true;
    }

    /** The label of the category contains the number of positions that follow. */
    private List<String> equityPositions()
    {
        var names = IntStream.range(0, table.rowCount()).mapToObj(row -> table.cell(row, "Name")).toList();
        for (var row = 0; row < names.size(); row++)
        {
            var category = EQUITY.matcher(names.get(row));
            if (category.matches())
                return names.subList(row + 1, row + 1 + Integer.parseInt(category.group(1)));
        }
        throw new AssertionError("no category Equity in " + names);
    }

    private String label(TableColumn column)
    {
        Result<String> query = column::getText;
        return UIThreadRunnable.syncExec(query);
    }

    private Sorting sorting()
    {
        Result<Sorting> query = () -> new Sorting(table.widget.getSortColumn(), table.widget.getSortDirection());
        return UIThreadRunnable.syncExec(query);
    }

    private List<TableColumn> columns()
    {
        // GTK only: the empty last column, see FillerColumn, whose package is
        // not exported
        ListResult<TableColumn> query = () -> Arrays.stream(table.widget.getColumns())
                        .filter(column -> column.getData("$fillerColumn") == null).toList();
        return UIThreadRunnable.syncExec(query);
    }

    private void click(SWTBotRootMenu menu, Entry entry)
    {
        var path = entry.path();
        if (path.size() == 1)
        {
            menu.menu(path.getFirst(), false, entry.occurrence()).click();
            return;
        }

        var submenu = menu.menu(path.getFirst());
        for (var label : path.subList(1, path.size() - 1))
            submenu = submenu.menu(label);
        submenu.menu(path.getLast(), false, entry.occurrence()).click();
    }

    /** The columns are listed between the taxonomies and the entry to reset them. */
    private List<Entry> hiddenColumns(SWTBotRootMenu menu)
    {
        ListResult<Entry> query = () -> {
            var entries = new ArrayList<Entry>();
            collectUnchecked(menu.widget, List.of(), entries);
            return entries;
        };
        return UIThreadRunnable.syncExec(query);
    }

    private static void collectUnchecked(Menu menu, List<String> parent, List<Entry> entries)
    {
        menu.notifyListeners(SWT.Show, new Event());

        var labels = new ArrayList<String>();
        for (var item : menu.getItems())
        {
            var label = item.getText().replace("&", "");
            var path = new ArrayList<>(parent);
            path.add(label);

            if (parent.isEmpty() && "Columns".equals(label))
                entries.clear();
            else if (parent.isEmpty() && "Reset columns".equals(label))
                break;
            else if (item.getMenu() != null)
                collectUnchecked(item.getMenu(), path, entries);
            else if ((item.getStyle() & SWT.CHECK) != 0 && !item.getSelection())
                entries.add(new Entry(path, (int) labels.stream().filter(label::equals).count()));

            labels.add(label);
        }

        menu.notifyListeners(SWT.Hide, new Event());
    }
}
