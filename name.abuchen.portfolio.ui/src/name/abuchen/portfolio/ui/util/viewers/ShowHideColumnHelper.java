package name.abuchen.portfolio.ui.util.viewers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;
import java.util.stream.Stream;

import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IMenuListener;
import org.eclipse.jface.action.IMenuManager;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.action.Separator;
import org.eclipse.jface.action.ToolBarManager;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.layout.TableColumnLayout;
import org.eclipse.jface.layout.TreeColumnLayout;
import org.eclipse.jface.preference.IPreferenceStore;
import org.eclipse.jface.viewers.CellLabelProvider;
import org.eclipse.jface.viewers.ColumnPixelData;
import org.eclipse.jface.viewers.ColumnViewer;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.jface.viewers.TableViewerColumn;
import org.eclipse.jface.viewers.TreeViewer;
import org.eclipse.jface.viewers.TreeViewerColumn;
import org.eclipse.jface.viewers.ViewerColumn;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.ControlListener;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Item;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.ScrollBar;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.swt.widgets.TreeColumn;
import org.eclipse.swt.widgets.TreeItem;
import org.eclipse.swt.widgets.Widget;

import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.ui.Messages;
import name.abuchen.portfolio.ui.preferences.Experiments;
import name.abuchen.portfolio.ui.theme.ThemePreferences;
import name.abuchen.portfolio.ui.util.ConfigurationStore;
import name.abuchen.portfolio.ui.util.ConfigurationStore.ConfigurationStoreOwner;
import name.abuchen.portfolio.ui.util.ContextMenu;
import name.abuchen.portfolio.ui.util.LabelOnly;
import name.abuchen.portfolio.ui.util.SimpleAction;
import name.abuchen.portfolio.ui.util.action.MenuContribution;
import name.abuchen.portfolio.ui.util.viewers.Column.CacheInvalidationListener;
import name.abuchen.portfolio.util.TextUtil;

public class ShowHideColumnHelper implements IMenuListener, ConfigurationStoreOwner
{
    @FunctionalInterface
    public interface Listener
    {
        void onConfigurationPicked();
    }

    private abstract static class ViewerPolicy
    {
        /**
         * The changeListener is attached to various SWT events (ordering,
         * resizing or moving columns) in order to store the updated
         * configuration.
         */
        private org.eclipse.swt.widgets.Listener changeListener;
        private boolean redraw = true;

        abstract ColumnViewer getViewer();

        abstract int getColumnCount();

        abstract int getHeaderHeight();

        abstract Item[] getColumns();

        abstract Item getColumn(int index);

        abstract Item getSortColumn();

        abstract Item getColumnWidget(ViewerColumn column);

        abstract int[] getColumnOrder();

        abstract int getSortDirection();

        abstract int getWidth(Item col);

        abstract int getColumnIndex(Point pt);

        abstract Item create(Column column, Object option, Integer direction, int width);

        abstract void ensureFillerColumn();

        void setCommonParameters(Column column, ViewerColumn viewerColumn, Integer direction)
        {
            if (column.getSorter() != null)
            {
                if (direction != null)
                    column.getSorter().attachTo(getViewer(), viewerColumn, direction);
                else
                    column.getSorter().attachTo(getViewer(), viewerColumn);

                // add selection listener *after* attaching the viewer sorter
                // because the viewer sorter will add a listener that actually
                // changes the sort order
                if (changeListener != null)
                    getColumnWidget(viewerColumn).addListener(SWT.Selection, changeListener);
            }

            if (column.getEditingSupport() != null)
            {
                viewerColumn.setEditingSupport(
                                new ColumnEditingSupportWrapper(getViewer(), column.getEditingSupport()));
            }

            if (changeListener != null)
            {
                getColumnWidget(viewerColumn).addListener(SWT.Resize, changeListener);
                getColumnWidget(viewerColumn).addListener(SWT.Move, changeListener);
            }
        }

        void setRedraw(boolean redraw)
        {
            this.redraw = redraw;
            getViewer().getControl().setRedraw(redraw);
        }

        boolean isRedraw()
        {
            return redraw;
        }

        public void setChangeListener(org.eclipse.swt.widgets.Listener changeListener)
        {
            this.changeListener = changeListener;
        }

        String createToolTip(String label, String description, String menuLabel)
        {
            if (description != null)
                return label + "\n\n" + wordwrap(description); //$NON-NLS-1$

            if (menuLabel != null && !label.equals(menuLabel))
                return label + "\n\n" + menuLabel; //$NON-NLS-1$

            return label;
        }

        String wordwrap(String text)
        {
            // other platforms such as Mac and Linux natively wrap tool tip
            // labels, but not Windows
            return Platform.OS_WIN32.equals(Platform.getOS()) ? TextUtil.wordwrap(text) : text;
        }
    }

    /** Returns the label without the line break of a wrapped header, e.g. for exports. */
    public static String getColumnLabel(Item column)
    {
        var label = (String) column.getData(WRAP_LABEL_KEY);
        return label != null ? label : column.getText();
    }

    private static void reflowHeader(Item column)
    {
        if (column.getData(REFLOW_KEY) instanceof Runnable reflow)
            reflow.run();
    }

    /** The reflow updates the height only if it changes a label itself. */
    private void updateHeaderHeight()
    {
        if (new Experiments().isEnabled(Experiments.Feature.NOV26_WRAP_COLUMN_HEADERS))
            WindowsHeaderWrap.update(policy.getViewer().getControl());
    }

    /**
     * Returns the line by which a column is fitted on a double click on its divider,
     * so that a long label keeps two lines, or null if the label cannot wrap.
     */
    static String headerLineToFit(Item column, Control measureControl)
    {
        if (!(column.getData(REFLOW_KEY) instanceof Runnable))
            return null;

        var label = (String) column.getData(WRAP_LABEL_KEY);
        if (label == null || !label.contains(" ")) //$NON-NLS-1$
            return null;

        var gc = new GC(measureControl);
        try
        {
            useHeaderFont(gc, measureControl);
            return HeaderLabelWrap.longerLineOfBalancedSplit(label, text -> gc.textExtent(text).x);
        }
        finally
        {
            gc.dispose();
        }
    }

    /** Returns 0 on macOS, where the measurement includes the margin, see the reflow. */
    private static int headerLabelMargin(Control control, Item column)
    {
        var os = Platform.getOS();
        if (Platform.OS_WIN32.equals(os))
            return WindowsHeaderWrap.labelMargin(control);
        if (Platform.OS_LINUX.equals(os))
            return LinuxHeaderWrap.labelMargin(control, column);
        return 0;
    }

    private static int cellMargin(Control control)
    {
        if (Platform.OS_LINUX.equals(Platform.getOS()))
            return LinuxHeaderWrap.cellMargin();
        return WindowsHeaderWrap.labelMargin(control);
    }

    /** Only GTK draws the header in another font than the control. */
    private static void useHeaderFont(GC gc, Control control)
    {
        if (Platform.OS_LINUX.equals(Platform.getOS()))
            gc.setFont(LinuxHeaderWrap.headerFont(control));
    }

    /**
     * Widens the column until the header and all cells fit, then wraps the label. The
     * native fit ignores the font of the cells (bold sums) and cuts off some cells
     * with images. Cells of virtual tables are skipped, measuring would create them.
     *
     * @param line
     *            the result of {@link #headerLineToFit(Item, Control)}
     */
    static void completeFit(Item column, Control control, String line)
    {
        if (column.isDisposed() || control.isDisposed())
            return;

        var needed = 0;

        var gc = new GC(control);
        try
        {
            var headerText = line != null ? line : getColumnLabel(column);
            if (!headerText.isEmpty())
            {
                useHeaderFont(gc, control);
                needed = gc.textExtent(headerText).x + headerLabelMargin(control, column);
            }
            if ((control.getStyle() & SWT.VIRTUAL) == 0)
                needed = Math.max(needed, widestCell(column, control, gc) + cellMargin(control));
        }
        finally
        {
            gc.dispose();
        }

        if (getWidth(column) < needed)
            setWidth(column, needed);

        if (column.getData(REFLOW_KEY) instanceof Runnable reflow)
            reflow.run();
    }

    /** Returns the width without the right margin. Trees count expanded items only. */
    private static int widestCell(Item column, Control control, GC gc)
    {
        var widest = 0;

        if (control instanceof Table table && column instanceof TableColumn tableColumn)
        {
            var index = table.indexOf(tableColumn);
            var left = columnLeft(index, table.getColumnOrder(), table::getColumn, table.getHorizontalBar());
            for (TableItem item : table.getItems())
            {
                var text = item.getText(index);
                if (text.isEmpty())
                    continue;
                gc.setFont(item.getFont(index));
                widest = Math.max(widest, item.getTextBounds(index).x - left + gc.textExtent(text).x);
            }
        }
        else if (control instanceof Tree tree && column instanceof TreeColumn treeColumn)
        {
            var index = tree.indexOf(treeColumn);
            var left = columnLeft(index, tree.getColumnOrder(), tree::getColumn, tree.getHorizontalBar());
            var pending = new ArrayList<TreeItem>(Arrays.asList(tree.getItems()));
            while (!pending.isEmpty())
            {
                var item = pending.remove(pending.size() - 1);
                if (item.getExpanded())
                    pending.addAll(Arrays.asList(item.getItems()));

                var text = item.getText(index);
                if (text.isEmpty())
                    continue;
                gc.setFont(item.getFont(index));
                widest = Math.max(widest, item.getTextBounds(index).x - left + gc.textExtent(text).x);
            }
        }

        return widest;
    }

    /** Returns the left edge of the column in the client area. */
    private static int columnLeft(int index, int[] order, IntFunction<Item> columnAt,
                    ScrollBar horizontalBar)
    {
        var left = horizontalBar != null ? -horizontalBar.getSelection() : 0;
        for (int ii : order)
        {
            if (ii == index)
                break;
            left += getWidth(columnAt.apply(ii));
        }
        return left;
    }

    /**
     * The sort indicator of GTK takes space from the label. Call after the sort
     * column has changed to wrap the labels again and, if a line still does not fit,
     * to widen the column by the space of the indicator.
     */
    static void updateSortColumn(Control control, Item previous, Item column)
    {
        if (previous == column || !Platform.OS_LINUX.equals(Platform.getOS())
                        || !(column.getData(REFLOW_KEY) instanceof Runnable))
            return;

        if (previous != null && !previous.isDisposed())
            reflowHeader(previous);
        reflowHeader(column);

        var gc = new GC(control);
        try
        {
            useHeaderFont(gc, control);
            var needed = headerLabelMargin(control, column);
            needed += column.getText().lines().mapToInt(line -> gc.textExtent(line).x).max().orElse(0);

            var width = getWidth(column);
            if (width < needed)
                setWidth(column, Math.min(needed, width + LinuxHeaderWrap.SORT_INDICATOR_WIDTH));
        }
        finally
        {
            gc.dispose();
        }
    }

    static int getWidth(Item item)
    {
        if (item instanceof TableColumn tableColumn)
            return tableColumn.getWidth();
        if (!(item instanceof TreeColumn treeColumn))
            return 0;

        int width = treeColumn.getWidth();
        if (width >= 0)
            return width;

        // on GTK a tree column that has no fixed width reports -1 (see
        // SafeTreeColumnLayout). Never write such a value into the column
        // configuration, but the width the layout keeps for the column
        int storedWidth = SafeTreeColumnLayout.storedWidth(treeColumn);
        if (storedWidth >= 0)
            return storedWidth;

        Object column = treeColumn.getData(Column.class.getName());
        return column instanceof Column c ? c.getDefaultWidth() : 0;
    }

    private static void setWidth(Item column, int width)
    {
        if (column instanceof TableColumn tableColumn)
            tableColumn.setWidth(width);
        else if (column instanceof TreeColumn treeColumn)
            treeColumn.setWidth(width);
    }

    /** An unknown size counts as too large: a cut off second line is worse than none. */
    private static boolean isFontSizeSmallEnoughToWrap()
    {
        return ThemePreferences.getSessionFontSize().orElse(Integer.MAX_VALUE) <= MAX_FONT_SIZE_FOR_WRAP;
    }

    /**
     * Wraps the label while it does not fit the column. The label is kept in
     * {@link #WRAP_LABEL_KEY}, so that a later rename is wrapped, too.
     */
    private static void attachDynamicHeaderWrap(Item column, IntSupplier widthSupplier, Consumer<String> textSetter,
                    Control measureControl, String fullLabel)
    {
        if (!new Experiments().isEnabled(Experiments.Feature.NOV26_WRAP_COLUMN_HEADERS))
            return;

        // macOS and GTK draw a label with a line break on two lines themselves
        var os = Platform.getOS();
        var isMac = Platform.OS_MACOSX.equals(os);
        var isWindows = Platform.OS_WIN32.equals(os);
        var isLinux = Platform.OS_LINUX.equals(os);
        if (!isMac && !isWindows && !isLinux)
            return;

        // on macOS the header height is fixed, but the header inherits a larger
        // font size configured for the table: the second line would be cut off
        if (isMac && !isFontSizeSmallEnoughToWrap())
            return;

        // WindowsHeaderWrap does not draw labels next to an image
        if (isWindows && column.getImage() != null)
            return;

        column.setData(WRAP_LABEL_KEY, fullLabel);

        Consumer<String> setIfChanged = text -> {
            if (!text.equals(column.getText()))
            {
                textSetter.accept(text);
                WindowsHeaderWrap.update(measureControl);
            }
        };

        Runnable reflow = () -> {
            var label = (String) column.getData(WRAP_LABEL_KEY);
            if (label == null)
                label = fullLabel;

            // without WindowsHeaderWrap the header cannot show a second line
            if (!label.contains(" ") || (isWindows && WindowsHeaderWrap.hasFailed())) //$NON-NLS-1$
            {
                setIfChanged.accept(label);
                return;
            }

            var gc = new GC(measureControl);
            try
            {
                // on macOS the header is drawn in an 11pt font, but measured here
                // with the 13pt font of the table: the difference makes up for the
                // sort arrow and the padding, which SWT does not expose
                var available = widthSupplier.getAsInt();
                available -= headerLabelMargin(measureControl, column);
                useHeaderFont(gc, measureControl);

                if (available <= 0)
                    return;

                setIfChanged.accept(HeaderLabelWrap.wrap(label, column.getText(), available, UNWRAP_HYSTERESIS_PX,
                                isLinux, text -> gc.textExtent(text).x));
            }
            finally
            {
                gc.dispose();
            }
        };

        column.setData(REFLOW_KEY, reflow);

        if (isWindows)
            WindowsHeaderWrap.attach(measureControl);
        else if (isLinux)
        {
            LinuxHeaderWrap.alignLines(column);
            LinuxHeaderWrap.attach(measureControl);
        }

        if (column instanceof TableColumn tc)
            tc.addControlListener(ControlListener.controlResizedAdapter(e -> reflow.run()));
        else if (column instanceof TreeColumn tc)
            tc.addControlListener(ControlListener.controlResizedAdapter(e -> reflow.run()));

        reflow.run();

        // the theme engine sets the font after the columns have been created and
        // without a resize event: measure again with the final font
        measureControl.getDisplay().asyncExec(() -> {
            if (!column.isDisposed() && !measureControl.isDisposed())
                reflow.run();
        });
    }

    private static class TableViewerPolicy extends ViewerPolicy
    {
        private TableViewer table;
        private TableColumnLayout layout;

        public TableViewerPolicy(TableViewer table, TableColumnLayout layout)
        {
            this.table = table;
            this.layout = layout;
        }

        @Override
        public ColumnViewer getViewer()
        {
            return table;
        }

        @Override
        public int getColumnCount()
        {
            return table.getTable().getColumnCount();
        }

        @Override
        int getHeaderHeight()
        {
            return table.getTable().getHeaderHeight();
        }

        @Override
        public Item[] getColumns()
        {
            return table.getTable().getColumns();
        }

        @Override
        public Item getColumn(int index)
        {
            return table.getTable().getColumn(index);
        }

        @Override
        public Item getSortColumn()
        {
            return table.getTable().getSortColumn();
        }

        @Override
        Item getColumnWidget(ViewerColumn column)
        {
            return ((TableViewerColumn) column).getColumn();
        }

        @Override
        public int[] getColumnOrder()
        {
            return table.getTable().getColumnOrder();
        }

        @Override
        public int getSortDirection()
        {
            return table.getTable().getSortDirection();
        }

        @Override
        public int getWidth(Item col)
        {
            return ((TableColumn) col).getWidth();
        }

        @Override
        int getColumnIndex(Point pt)
        {
            // https://stackoverflow.com/a/22197297/1158146

            int rowCount = table.getTable().getItemCount();

            TableItem item = rowCount == 0 ? new TableItem(table.getTable(), 0) : table.getTable().getItem(0);

            try
            {
                int columnCount = table.getTable().getColumnCount();
                int[] order = table.getTable().getColumnOrder();

                for (int index = 0; index < columnCount; index++)
                {
                    Rectangle rect = item.getBounds(order[index]);
                    if (pt.x >= rect.x && pt.x <= rect.x + rect.width)
                        return order[index];
                }
            }
            finally
            {
                if (rowCount == 0)
                    item.dispose();
            }

            return NO_COLUMN_SELECTED;
        }

        @Override
        public Item create(Column column, Object option, Integer direction, int width)
        {
            TableViewerColumn col = new TableViewerColumn(table, column.getStyle(),
                            FillerColumn.insertionIndex(table.getTable()));

            // a column configuration can carry an invalid width: a negative
            // value makes JFace assert (see SafeTableColumnLayout) and a width
            // of 0 would hide the column, so fall back to the default width
            int columnWidth = width > 0 ? width : column.getDefaultWidth();

            TableColumn tableColumn = col.getColumn();
            tableColumn.setMoveable(true);
            tableColumn.setWidth(columnWidth);
            tableColumn.setData(Column.class.getName(), column);

            // register column data immediately after creation so that
            // TableColumnLayout never encounters a column without layout data
            // (even if a later step in this method triggers a layout cascade)
            layout.setColumnData(tableColumn, new ColumnPixelData(columnWidth));

            if (column.getImage() != null)
                tableColumn.setImage(column.getImage().image());

            if (option == null)
            {
                tableColumn.setText(column.getLabel());
                tableColumn.setToolTipText(
                                createToolTip(column.getLabel(), column.getDescription(), column.getMenuLabel()));
                attachDynamicHeaderWrap(tableColumn, tableColumn::getWidth, tableColumn::setText, table.getTable(),
                                column.getLabel());
            }
            else
            {
                final String text = column.getOptions().getColumnLabel(option);
                tableColumn.setText(text);
                String description = column.getOptions().getDescription(option);
                tableColumn.setToolTipText(createToolTip(text, description, column.getMenuLabel()));

                tableColumn.setData(OPTIONS_KEY, option);
                attachDynamicHeaderWrap(tableColumn, tableColumn::getWidth, tableColumn::setText, table.getTable(),
                                text);
            }

            CellLabelProvider labelProvider = column.getLabelProvider().get();
            col.setLabelProvider(labelProvider);

            if (labelProvider instanceof CellItemImageClickedListener listener)
                setupImageClickedListener(col, listener);

            if (labelProvider instanceof ParameterizedColumnLabelProvider<?> parametrized)
                parametrized.setTableColumn(tableColumn);

            setCommonParameters(column, col, direction);

            return tableColumn;
        }

        @Override
        void ensureFillerColumn()
        {
            FillerColumn.ensure(table, layout);
        }

        private void setupImageClickedListener(TableViewerColumn viewerColumn, CellItemImageClickedListener cellImage)
        {
            org.eclipse.swt.widgets.Listener listener = event -> {

                int columnIndex = table.getTable().indexOf(viewerColumn.getColumn());
                if (columnIndex == -1)
                    return;

                Point pt = new Point(event.x, event.y);

                TableItem tableItem = table.getTable().getItem(pt);
                if (tableItem == null)
                    return;

                Rectangle rect = tableItem.getImageBounds(columnIndex);
                if (rect.contains(pt))
                    cellImage.onImageClicked(tableItem.getData());
            };

            table.getTable().addListener(SWT.MouseUp, listener);
            viewerColumn.getColumn().addDisposeListener(e -> table.getTable().removeListener(SWT.MouseUp, listener));
        }
    }

    private static class TreeViewerPolicy extends ViewerPolicy
    {
        private TreeViewer tree;
        private TreeColumnLayout layout;

        public TreeViewerPolicy(TreeViewer tree, TreeColumnLayout layout)
        {
            this.tree = tree;
            this.layout = layout;
        }

        @Override
        public ColumnViewer getViewer()
        {
            return tree;
        }

        @Override
        public int getColumnCount()
        {
            return tree.getTree().getColumnCount();
        }

        @Override
        int getHeaderHeight()
        {
            return tree.getTree().getHeaderHeight();
        }

        @Override
        public Item[] getColumns()
        {
            return tree.getTree().getColumns();
        }

        @Override
        public Item getColumn(int index)
        {
            return tree.getTree().getColumn(index);
        }

        @Override
        public Item getSortColumn()
        {
            return tree.getTree().getSortColumn();
        }

        @Override
        Item getColumnWidget(ViewerColumn column)
        {
            return ((TreeViewerColumn) column).getColumn();
        }

        @Override
        public int[] getColumnOrder()
        {
            return tree.getTree().getColumnOrder();
        }

        @Override
        public int getSortDirection()
        {
            return tree.getTree().getSortDirection();
        }

        @Override
        public int getWidth(Item col)
        {
            return ShowHideColumnHelper.getWidth(col);
        }

        @Override
        int getColumnIndex(Point pt)
        {
            int rowCount = tree.getTree().getItemCount();

            TreeItem item = rowCount == 0 ? new TreeItem(tree.getTree(), 0) : tree.getTree().getItem(0);

            try
            {
                int columnCount = tree.getTree().getColumnCount();
                int[] order = tree.getTree().getColumnOrder();

                for (int index = 0; index < columnCount; index++)
                {
                    Rectangle rect = item.getBounds(order[index]);
                    if (pt.x >= rect.x && pt.x <= rect.x + rect.width)
                        return order[index];
                }
            }
            finally
            {
                if (rowCount == 0)
                    item.dispose();
            }

            return NO_COLUMN_SELECTED;
        }

        @Override
        public Item create(Column column, Object option, Integer direction, int width)
        {
            TreeViewerColumn col = new TreeViewerColumn(tree, column.getStyle(),
                            FillerColumn.insertionIndex(tree.getTree()));

            // a column configuration can carry an invalid width: a negative
            // value makes JFace assert (see SafeTreeColumnLayout) and a width
            // of 0 would hide the column, so fall back to the default width
            int columnWidth = width > 0 ? width : column.getDefaultWidth();

            TreeColumn treeColumn = col.getColumn();
            treeColumn.setMoveable(true);
            treeColumn.setWidth(columnWidth);
            treeColumn.setData(Column.class.getName(), column);

            // register column data immediately after creation so that
            // TreeColumnLayout never encounters a column without layout data
            // (even if a later step in this method triggers a layout cascade)
            layout.setColumnData(treeColumn, new ColumnPixelData(columnWidth));

            if (column.getImage() != null)
                treeColumn.setImage(column.getImage().image());

            if (option == null)
            {
                treeColumn.setText(column.getLabel());
                treeColumn.setToolTipText(
                                createToolTip(column.getLabel(), column.getDescription(), column.getMenuLabel()));
                attachDynamicHeaderWrap(treeColumn, treeColumn::getWidth, treeColumn::setText, tree.getTree(),
                                column.getLabel());
            }
            else
            {
                String text = column.getOptions().getColumnLabel(option);
                treeColumn.setText(text);
                String description = column.getOptions().getDescription(option);
                treeColumn.setToolTipText(createToolTip(text, description, column.getMenuLabel()));
                treeColumn.setData(OPTIONS_KEY, option);
                attachDynamicHeaderWrap(treeColumn, treeColumn::getWidth, treeColumn::setText, tree.getTree(), text);
            }

            CellLabelProvider labelProvider = column.getLabelProvider().get();
            col.setLabelProvider(labelProvider);

            setCommonParameters(column, col, direction);

            if (labelProvider instanceof CellItemImageClickedListener listener)
                setupImageClickedListener(col, listener);

            return treeColumn;
        }

        @Override
        void ensureFillerColumn()
        {
            FillerColumn.ensure(tree, layout);
        }

        private void setupImageClickedListener(TreeViewerColumn viewerColumn, CellItemImageClickedListener cellImage)
        {
            org.eclipse.swt.widgets.Listener listener = event -> {

                int columnIndex = tree.getTree().indexOf(viewerColumn.getColumn());
                if (columnIndex == -1)
                    return;

                Point pt = new Point(event.x, event.y);
                TreeItem treeItem = tree.getTree().getItem(pt);
                if (treeItem == null)
                    return;

                Rectangle rect = treeItem.getImageBounds(columnIndex);
                if (rect.contains(pt))
                    cellImage.onImageClicked(treeItem.getData());
            };

            tree.getTree().addListener(SWT.MouseUp, listener);
            viewerColumn.getColumn().addDisposeListener(e -> tree.getTree().removeListener(SWT.MouseUp, listener));
        }

    }

    /* package */static final String OPTIONS_KEY = Column.class.getName() + "_OPTION"; //$NON-NLS-1$
    private static final String ORIGINAL_LABEL_KEY = "$original_label$"; //$NON-NLS-1$
    private static final String WRAP_LABEL_KEY = "$wrap_label$"; //$NON-NLS-1$
    private static final String REFLOW_KEY = "$wrap_reflow$"; //$NON-NLS-1$
    private static final int UNWRAP_HYSTERESIS_PX = 8;
    private static final int MAX_FONT_SIZE_FOR_WRAP = 11;
    private static final int NO_COLUMN_SELECTED = -1;

    private final String identifier;

    private List<Column> columns = new ArrayList<>();
    private Map<String, Column> id2column = new HashMap<>();

    private IPreferenceStore preferences;
    private ConfigurationStore store;
    private List<Listener> listeners = new ArrayList<>();

    private ViewerPolicy policy;
    private Menu contextMenu;
    private int selectedColumnIndex = NO_COLUMN_SELECTED;

    public ShowHideColumnHelper(String identifier, IPreferenceStore preferences, TreeViewer viewer,
                    TreeColumnLayout layout)
    {
        this(identifier, null, preferences, new TreeViewerPolicy(viewer, layout));
    }

    public ShowHideColumnHelper(String identifier, IPreferenceStore preferences, TableViewer viewer,
                    TableColumnLayout layout)
    {
        this(identifier, null, preferences, viewer, layout);
    }

    public ShowHideColumnHelper(String identifier, Client client, IPreferenceStore preferences, TableViewer viewer,
                    TableColumnLayout layout)
    {
        this(identifier, client, preferences, new TableViewerPolicy(viewer, layout));
    }

    private ShowHideColumnHelper(String identifier, Client client, IPreferenceStore preferences, ViewerPolicy policy)
    {
        this.identifier = identifier;
        this.policy = policy;
        this.preferences = preferences;

        if (client != null)
        {
            this.store = new ConfigurationStore(identifier, client, preferences, this);
            this.policy.setChangeListener(e -> {
                if (this.policy.isRedraw())
                    store.updateActive(serialize());
            });
        }

        this.policy.getViewer().getControl().addDisposeListener(e -> ShowHideColumnHelper.this.widgetDisposed());
    }

    private void widgetDisposed()
    {
        if (store != null)
            store.updateActive(serialize());
        else
            preferences.setValue(identifier, serialize());

        if (contextMenu != null)
            contextMenu.dispose();
    }

    public Stream<Column> getColumns()
    {
        return columns.stream();
    }

    public String getConfigurationName()
    {
        return store != null ? store.getActiveName() : null;
    }

    public void addListener(Listener l)
    {
        this.listeners.add(l);
    }

    public void setToolBarManager(ToolBarManager toolBar)
    {
        if (store == null)
            throw new NullPointerException("store"); //$NON-NLS-1$

        store.setToolBarManager(toolBar);
    }

    public void showHideShowColumnsMenu(Shell shell)
    {
        if (contextMenu == null)
        {
            MenuManager menuMgr = new MenuManager("#PopupMenu"); //$NON-NLS-1$
            menuMgr.setRemoveAllWhenShown(true);
            menuMgr.addMenuListener(this);

            contextMenu = menuMgr.createContextMenu(shell);
        }

        contextMenu.setVisible(true);
    }

    @Override
    public void menuAboutToShow(final IMenuManager manager) // NOSONAR
    {
        final Map<Column, List<Object>> visible = new HashMap<>();
        for (Widget col : policy.getColumns())
        {
            if (FillerColumn.isFiller(col))
                continue;

            Column column = (Column) col.getData(Column.class.getName());
            visible.computeIfAbsent(column, k -> new ArrayList<Object>()).add(col.getData(OPTIONS_KEY));
        }

        Map<String, IMenuManager> groups = new HashMap<>();

        for (final Column column : columns)
        {
            IMenuManager managerToAdd = manager;

            // create a sub-menu for each group label
            if (column.getGroupLabel() != null)
            {
                managerToAdd = groups.computeIfAbsent(column.getGroupLabel(), l -> {
                    MenuManager m = new MenuManager(TextUtil.tooltip(l));
                    manager.add(m);
                    return m;
                });
                if (column.hasHeading())
                    managerToAdd.add(new LabelOnly(TextUtil.tooltip(column.getHeading())));
            }

            if (column.hasOptions())
            {
                List<Object> options = visible.getOrDefault(column, Collections.emptyList());

                MenuManager subMenu = new MenuManager(TextUtil.tooltip(column.getMenuLabel()));

                for (Object option : column.getOptions().getOptions())
                {
                    boolean isVisible = options.contains(option);
                    String label = column.getOptions().getMenuLabel(option);
                    addShowHideAction(subMenu, column, label, isVisible, option);

                    if (isVisible)
                        options.remove(option);
                }

                for (Object option : options)
                {
                    String label = column.getOptions().getMenuLabel(option);
                    addShowHideAction(subMenu, column, label, true, option);
                }

                if (column.getOptions().canCreateNewOptions())
                    addCreateOptionAction(subMenu, column);

                managerToAdd.add(subMenu);
            }
            else
            {
                addShowHideAction(managerToAdd, column, column.getMenuLabel(), visible.containsKey(column), null);
            }
        }

        addMenuAddGroup(groups, visible);

        manager.add(new Separator());

        manager.add(new Action(Messages.MenuResetColumns)
        {
            @Override
            public void run()
            {
                doResetColumns();
            }
        });
    }

    private void addCreateOptionAction(MenuManager manager, Column column)
    {
        manager.add(new Separator());
        manager.add(new Action(Messages.MenuCreateColumnConfig)
        {
            @Override
            public void run()
            {
                Object option = column.getOptions().createNewOption(Display.getCurrent().getActiveShell());
                if (option != null)
                {
                    policy.create(column, option, column.getDefaultSortDirection(), column.getDefaultWidth());
                    policy.ensureFillerColumn();
                    policy.getViewer().refresh(true);
                    if (store != null)
                        store.updateActive(serialize());
                }
            }
        });
    }

    private void addShowHideAction(IMenuManager manager, final Column column, String label, final boolean isChecked,
                    final Object option)
    {
        manager.add(new MenuContribution(label, () -> {
            if (isChecked)
            {
                if (column.isRemovable())
                    destroyColumnWithOption(column, option);
            }
            else
            {
                policy.create(column, option, column.getDefaultSortDirection(), column.getDefaultWidth());
                policy.ensureFillerColumn();
                policy.getViewer().refresh(true);
            }

            if (store != null)
                store.updateActive(serialize());
        }, isChecked));
    }

    public void destroyColumnWithOption(Column column, Object option)
    {
        for (Item widget : policy.getColumns())
        {
            if (column.equals(widget.getData(Column.class.getName())) //
                            && (option == null || option.equals(widget.getData(OPTIONS_KEY))))
            {
                destroyColumn(widget);
                break;
            }
        }
    }

    private void destroyColumn(Item viewerColumn)
    {
        try
        {
            policy.setRedraw(false);

            Widget sortColumn = policy.getSortColumn();
            if (viewerColumn.equals(sortColumn))
                policy.getViewer().setComparator(null);

            viewerColumn.dispose();
            updateHeaderHeight();

            // no filler column without other columns
            policy.ensureFillerColumn();

            if (store != null)
                store.updateActive(serialize());
        }
        finally
        {
            policy.getViewer().refresh();
            policy.setRedraw(true);
        }
    }

    private void addMenuAddGroup(Map<String, IMenuManager> groups, final Map<Column, List<Object>> visible)
    {
        for (final Entry<String, IMenuManager> entry : groups.entrySet())
        {
            IMenuManager manager = entry.getValue();
            manager.add(new Separator());
            manager.add(new Action(Messages.MenuAddAll)
            {
                @Override
                public void run()
                {
                    doAddGroup(entry.getKey(), visible);
                }
            });
            manager.add(new Action(Messages.MenuRemoveAll)
            {
                @Override
                public void run()
                {
                    doRemoveGroup(entry.getKey());
                }
            });
        }
    }

    private void doAddGroup(String group, Map<Column, List<Object>> visible)
    {
        try
        {
            policy.setRedraw(false);

            for (Column column : columns) // NOSONAR
            {
                if (!group.equals(column.getGroupLabel()))
                    continue;
                if (visible.containsKey(column))
                    continue;

                if (column.hasOptions())
                {
                    for (Object element : column.getOptions().getOptions())
                        policy.create(column, element, column.getDefaultSortDirection(), column.getDefaultWidth());
                }
                else
                {
                    policy.create(column, null, column.getDefaultSortDirection(), column.getDefaultWidth());
                }
            }

            policy.ensureFillerColumn();
        }
        finally
        {
            policy.getViewer().refresh();
            policy.setRedraw(true);
        }
    }

    private void doRemoveGroup(String group)
    {
        try
        {
            policy.setRedraw(false);

            var sortColumn = policy.getSortColumn();

            for (Widget col : policy.getColumns())
            {
                if (FillerColumn.isFiller(col))
                    continue;

                Column column = (Column) col.getData(Column.class.getName());
                if (group.equals(column.getGroupLabel()))
                {
                    if (sortColumn == col)
                        policy.getViewer().setComparator(null);

                    col.dispose();
                }
            }

            // no filler column without other columns
            policy.ensureFillerColumn();
            updateHeaderHeight();
        }
        finally
        {
            policy.getViewer().refresh();
            policy.setRedraw(true);
        }
    }

    public void addColumn(Column column)
    {
        // columns used to be identified by index only
        if (column.getId() == null)
            column.setId(Integer.toString(columns.size()));

        columns.add(column);
        id2column.put(column.getId(), column);
    }

    public void createColumns()
    {
        createColumns(false);
    }

    public void createColumns(boolean isEditable) // NOSONAR
    {
        createFromColumnConfig(store != null ? store.getActive() : preferences.getString(identifier));

        if (policy.getColumnCount() == 0)
        {
            columns.stream().filter(Column::isVisible)
                            .forEach(c -> policy.create(c, null, c.getDefaultSortDirection(), c.getDefaultWidth()));
        }

        policy.ensureFillerColumn();

        if (isEditable)
        {
            var headerMenu = new ContextMenu(policy.getViewer().getControl(), manager -> {
                headerMenuAboutToShow(manager);
                manager.add(new Separator());
                menuAboutToShow(manager);
            });

            policy.getViewer().getControl().addListener(SWT.MenuDetect, event -> {
                Control control = policy.getViewer().getControl();
                Menu tableMenu = (Menu) control.getData(ContextMenu.DEFAULT_MENU);
                Point pt = event.display.map(null, control, new Point(event.x, event.y));
                Rectangle clientArea = ((Composite) control).getClientArea();
                boolean isHeader = clientArea.y <= pt.y && pt.y < (clientArea.y + policy.getHeaderHeight());

                if (isHeader)
                {
                    // remember the current column in selectedColumnIndex for
                    // later use in the context menu

                    selectedColumnIndex = policy.getColumnIndex(pt);
                    control.setMenu(headerMenu.getMenu());
                }
                else
                {
                    control.setMenu(tableMenu);
                }
            });
        }
    }

    private void createFromColumnConfig(String config)
    {
        ColumnConfiguration configuration = ColumnConfiguration.read(config);
        if (configuration == null)
            return;

        try
        {
            policy.setRedraw(false);

            // turn of sorting in case new columns define no viewer comparator
            policy.getViewer().setComparator(null);

            Item[] oldColumns = policy.getColumns();

            configuration.getItems().forEach(item -> {
                // index
                Column col = id2column.get(item.getId());
                if (col == null)
                    return;

                // option
                Object option = null;

                if (col.hasOptions())
                {
                    option = col.getOptions().valueOf(item.getOption());
                    if (option == null)
                        return;
                }

                Item viewerColumn = policy.create(col, option, item.getSortDirection(), item.getWidth());

                if (item.getLabel() != null)
                {
                    var cleanDefault = viewerColumn.getData(WRAP_LABEL_KEY);
                    viewerColumn.setData(ORIGINAL_LABEL_KEY,
                                    cleanDefault != null ? cleanDefault : viewerColumn.getText());
                    viewerColumn.setText(item.getLabel());
                    viewerColumn.setData(WRAP_LABEL_KEY, item.getLabel());
                    reflowHeader(viewerColumn);
                }
            });

            for (Item column : oldColumns)
                column.dispose();

            // the old filler column has been disposed with the old columns
            policy.ensureFillerColumn();
            updateHeaderHeight();
        }
        finally
        {
            policy.setRedraw(true);
        }
    }

    private void doResetColumns()
    {
        try
        {
            // first add, then remove columns
            // (otherwise rendering of first column is broken)
            policy.setRedraw(false);

            // turn of sorting in case new columns define no viewer comparator
            policy.getViewer().setComparator(null);

            Item[] oldColumns = policy.getColumns();

            for (Column column : columns)
            {
                // columns w/ options are not created by default
                if (column.isVisible() && !column.hasOptions())
                    policy.create(column, null, column.getDefaultSortDirection(), column.getDefaultWidth());
            }

            for (Item column : oldColumns)
                column.dispose();

            policy.ensureFillerColumn();
            updateHeaderHeight();
        }
        finally
        {
            policy.getViewer().refresh();
            policy.setRedraw(true);
        }

        if (store != null)
            store.updateActive(serialize());
    }

    private String serialize()
    {
        ColumnConfiguration configuration = new ColumnConfiguration();

        Widget sortedColumn = policy.getSortColumn();

        for (int index : policy.getColumnOrder())
        {
            Item col = policy.getColumn(index);
            if (FillerColumn.isFiller(col))
                continue;

            Column column = (Column) col.getData(Column.class.getName());

            ColumnConfiguration.Item item = new ColumnConfiguration.Item(column.getId());

            if (column.hasOptions())
                item.setOption(column.getOptions().toString(col.getData(OPTIONS_KEY)));
            if (col.equals(sortedColumn))
                item.setSortDirection(policy.getSortDirection());

            item.setWidth(policy.getWidth(col));

            String originalLabel = (String) col.getData(ORIGINAL_LABEL_KEY);
            if (originalLabel != null)
            {
                var wrapLabel = (String) col.getData(WRAP_LABEL_KEY);
                item.setLabel(wrapLabel != null ? wrapLabel : col.getText());
            }

            configuration.addItem(item);
        }

        return configuration.serialize();
    }

    @Override
    public void beforeConfigurationPicked()
    {
        store.updateActive(serialize());
    }

    @Override
    public void onConfigurationPicked(String data)
    {
        if (data == null || data.isEmpty())
            doResetColumns();
        else
            createFromColumnConfig(data);

        listeners.stream().forEach(Listener::onConfigurationPicked);

        policy.getViewer().refresh();
    }

    private void headerMenuAboutToShow(IMenuManager manager)
    {
        if (selectedColumnIndex == NO_COLUMN_SELECTED)
            return;

        Item widget = policy.getColumn(selectedColumnIndex);
        if (widget == null)
            return;

        Column column = (Column) widget.getData(Column.class.getName());
        if (column == null)
            return;

        String originalLabel = (String) widget.getData(ORIGINAL_LABEL_KEY);
        var wrapLabel = (String) widget.getData(WRAP_LABEL_KEY);
        var currentLabel = wrapLabel != null ? wrapLabel : widget.getText();

        manager.add(new LabelOnly(originalLabel != null ? originalLabel : currentLabel));

        manager.add(new SimpleAction(Messages.MenuRenameColumn, a -> {

            var oldLabel = currentLabel;

            InputDialog dlg = new InputDialog(Display.getCurrent().getActiveShell(), Messages.ColumnName,
                            Messages.ColumnName, oldLabel,
                            text -> text != null && text.length() > 0 ? null : Messages.LabelError);
            if (dlg.open() != InputDialog.OK) // NOSONAR
                return;

            String newLabel = dlg.getValue();
            widget.setText(newLabel);
            widget.setData(WRAP_LABEL_KEY, newLabel);
            reflowHeader(widget);
            updateHeaderHeight();

            if (originalLabel == null)
                widget.setData(ORIGINAL_LABEL_KEY, oldLabel);
        }));

        if (originalLabel != null)
        {
            manager.add(new SimpleAction(Messages.MenuResetColumnName, a -> {
                widget.setData(ORIGINAL_LABEL_KEY, null);
                widget.setText(originalLabel);
                widget.setData(WRAP_LABEL_KEY, originalLabel);
                reflowHeader(widget);
                updateHeaderHeight();
            }));
        }

        if (column.isRemovable())
        {
            manager.add(new Separator());
            manager.add(new SimpleAction(Messages.MenuHideColumn, a -> destroyColumn(widget)));
        }
    }

    public void invalidateCache()
    {
        for (var c : columns)
        {
            if (c instanceof CacheInvalidationListener listener)
                listener.invalidateCache();
        }
    }
}
