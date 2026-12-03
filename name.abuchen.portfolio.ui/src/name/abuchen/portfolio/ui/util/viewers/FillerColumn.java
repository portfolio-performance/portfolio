package name.abuchen.portfolio.ui.util.viewers;

import org.eclipse.jface.layout.TableColumnLayout;
import org.eclipse.jface.layout.TreeColumnLayout;
import org.eclipse.jface.viewers.ColumnLabelProvider;
import org.eclipse.jface.viewers.ColumnPixelData;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.jface.viewers.TableViewerColumn;
import org.eclipse.jface.viewers.TreeViewer;
import org.eclipse.jface.viewers.TreeViewerColumn;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Item;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.swt.widgets.TreeColumn;
import org.eclipse.swt.widgets.Widget;

/**
 * Adds an empty filler column as last column to tables and trees on GTK.
 * <p>
 * GTK gives all remaining width of a table or tree to its last column. As most
 * columns in Portfolio Performance are right-aligned numbers, the content of
 * the last column then appears detached at the far right edge, and the column
 * cannot be resized. The empty filler column takes the remaining width
 * instead. On all other platforms, no column is added.
 * <p>
 * Code that iterates over all columns of a table or tree (copying, exporting,
 * storing the column configuration) must skip the filler column, see
 * {@link #isFiller(Widget)}.
 *
 * @see <a href="https://github.com/portfolio-performance/portfolio/issues/4200">Issue #4200</a>
 * @see <a href="https://github.com/portfolio-performance/portfolio/issues/5805">Issue #5805</a>
 */
public final class FillerColumn
{
    private static final String KEY = "$fillerColumn"; //$NON-NLS-1$

    /**
     * Minimum width of the filler column. A width of 0 would hide the column on
     * GTK, and GTK warns if the column header gets less than its padding.
     */
    private static final int MIN_WIDTH = 10;

    private static final boolean IS_REQUIRED = "gtk".equals(SWT.getPlatform()); //$NON-NLS-1$

    private FillerColumn()
    {
    }

    /**
     * Returns true if the platform needs a filler column (GTK).
     */
    public static boolean isRequired()
    {
        return IS_REQUIRED;
    }

    /**
     * Returns true if the given table or tree column is a filler column.
     */
    public static boolean isFiller(Widget column)
    {
        return column != null && column.getData(KEY) != null;
    }

    /**
     * Makes sure the table has a filler column and that it is the last column
     * (by index and in display order). Call again after columns have been
     * added, removed or reordered. A table without other columns gets no
     * filler column.
     */
    public static void ensure(TableViewer viewer, TableColumnLayout layout)
    {
        if (!IS_REQUIRED)
            return;

        Table table = viewer.getTable();

        // columns created after the filler column come after it by index.
        // Code that works with the column index (for example the first
        // column of a tree) must never see the filler column first.
        TableColumn filler = find(table.getColumns());
        if (filler != null && (table.indexOf(filler) != table.getColumnCount() - 1 || table.getColumnCount() == 1))
        {
            filler.dispose();
            filler = null;
        }

        // callers check for an empty table to create the default columns
        if (table.getColumnCount() == 0)
            return;

        if (filler == null)
        {
            var column = new TableViewerColumn(viewer, SWT.LEFT);
            filler = column.getColumn();
            setup(filler, layout);
            column.setLabelProvider(new EmptyLabelProvider());
            filler.addListener(SWT.Move, e -> moveToEndLater(table));
        }

        moveToEnd(table);
    }

    /**
     * Makes sure the tree has a filler column and that it is the last column
     * (by index and in display order). Call again after columns have been
     * added, removed or reordered. A tree without other columns gets no
     * filler column.
     */
    public static void ensure(TreeViewer viewer, TreeColumnLayout layout)
    {
        if (!IS_REQUIRED)
            return;

        Tree tree = viewer.getTree();

        // columns created after the filler column come after it by index. The
        // tree export uses the column with index 0 for the tree hierarchy.
        TreeColumn filler = find(tree.getColumns());
        if (filler != null && (tree.indexOf(filler) != tree.getColumnCount() - 1 || tree.getColumnCount() == 1))
        {
            filler.dispose();
            filler = null;
        }

        // callers check for an empty tree to create the default columns
        if (tree.getColumnCount() == 0)
            return;

        if (filler == null)
        {
            var column = new TreeViewerColumn(viewer, SWT.LEFT);
            filler = column.getColumn();
            setup(filler, layout);
            column.setLabelProvider(new EmptyLabelProvider());
            filler.addListener(SWT.Move, e -> moveToEndLater(tree));
        }

        moveToEnd(tree);
    }

    private static void setup(TableColumn filler, TableColumnLayout layout)
    {
        filler.setData(KEY, Boolean.TRUE);
        // register layout data first: on GTK, configuring the column can
        // trigger a layout
        layout.setColumnData(filler, new ColumnPixelData(MIN_WIDTH, false, false));
        filler.setResizable(false);
        filler.setMoveable(false);
    }

    private static void setup(TreeColumn filler, TreeColumnLayout layout)
    {
        filler.setData(KEY, Boolean.TRUE);
        // register layout data first: on GTK, configuring the column can
        // trigger a layout
        layout.setColumnData(filler, new ColumnPixelData(MIN_WIDTH, false, false));
        filler.setResizable(false);
        filler.setMoveable(false);
    }

    private static <T extends Item> T find(T[] columns)
    {
        for (T column : columns)
        {
            if (isFiller(column))
                return column;
        }
        return null;
    }

    private static void moveToEndLater(Table table)
    {
        // the user dragged a column behind the filler column
        table.getDisplay().asyncExec(() -> {
            if (!table.isDisposed())
                moveToEnd(table);
        });
    }

    private static void moveToEndLater(Tree tree)
    {
        // the user dragged a column behind the filler column
        tree.getDisplay().asyncExec(() -> {
            if (!tree.isDisposed())
                moveToEnd(tree);
        });
    }

    private static void moveToEnd(Table table)
    {
        TableColumn filler = find(table.getColumns());
        if (filler == null)
            return;

        int[] order = table.getColumnOrder();
        int index = table.indexOf(filler);
        if (order[order.length - 1] != index)
            table.setColumnOrder(withIndexAtEnd(order, index));
    }

    private static void moveToEnd(Tree tree)
    {
        TreeColumn filler = find(tree.getColumns());
        if (filler == null)
            return;

        int[] order = tree.getColumnOrder();
        int index = tree.indexOf(filler);
        if (order[order.length - 1] != index)
            tree.setColumnOrder(withIndexAtEnd(order, index));
    }

    private static int[] withIndexAtEnd(int[] order, int index)
    {
        int[] newOrder = new int[order.length];
        int pos = 0;
        for (int value : order)
        {
            if (value != index)
                newOrder[pos++] = value;
        }
        newOrder[pos] = index;
        return newOrder;
    }

    private static final class EmptyLabelProvider extends ColumnLabelProvider
    {
        @Override
        public String getText(Object element)
        {
            return ""; //$NON-NLS-1$
        }
    }
}
