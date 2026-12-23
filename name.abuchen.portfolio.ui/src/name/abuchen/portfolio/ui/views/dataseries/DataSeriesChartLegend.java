package name.abuchen.portfolio.ui.views.dataseries;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IMenuManager;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.action.Separator;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.resource.LocalResourceManager;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.jface.viewers.ISelectionChangedListener;
import org.eclipse.jface.viewers.ISelectionProvider;
import org.eclipse.jface.viewers.SelectionChangedEvent;
import org.eclipse.jface.viewers.StructuredSelection;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.MouseListener;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.ColorDialog;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Layout;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swtchart.LineStyle;
import org.eclipse.ui.forms.events.HyperlinkAdapter;
import org.eclipse.ui.forms.events.HyperlinkEvent;
import org.eclipse.ui.forms.widgets.ImageHyperlink;

import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.ui.Images;
import name.abuchen.portfolio.ui.Messages;
import name.abuchen.portfolio.ui.util.SimpleAction;
import name.abuchen.portfolio.ui.util.chart.TimelineChart;
import name.abuchen.portfolio.ui.util.swt.GCUtil;
import name.abuchen.portfolio.ui.views.dataseries.DataSeries.UseCase;
import name.abuchen.portfolio.util.TextUtil;

/**
 * A legend for charts to configure data series, e.g. color, area fill, and line
 * type.
 */
public class DataSeriesChartLegend extends Composite implements ISelectionProvider
{
    private final DataSeriesConfigurator configurator;
    private final LocalResourceManager resources;

    private final List<ISelectionChangedListener> listeners = new ArrayList<>();
    private Consumer<DataSeries> hoverListener = series -> {
    };

    /** holds the pinned series; <code>null</code> until connected */
    private TimelineChart chart;

    private String pointedAt;

    /** the first click of a double-click (show or hide the series) must not change the pin */
    private String pinBeforeClick;

    public DataSeriesChartLegend(Composite parent, DataSeriesConfigurator configurator)
    {
        super(parent, SWT.NONE);

        this.configurator = configurator;
        this.resources = new LocalResourceManager(JFaceResources.getResources(), parent);

        setLayout(new RowPlusChevronLayout(this));

        for (DataSeries series : configurator.getSelectedDataSeries())
            createItem(series);

        this.configurator.addListener(this::onUpdate);
    }

    /**
     * Highlights and pins series both ways between the legend and the chart.
     * Also turns on {@link TimelineChart#enableHoverHighlight()}.
     */
    public void connect(TimelineChart chart)
    {
        this.chart = chart;
        chart.enableHoverHighlight();
        setHoverListener(series -> chart.setHoveredSeries(series != null ? series.getUUID() : null));
        chart.setHoverListener(this::setPointedAt);
        chart.setPinListener(id -> redrawChangedFrames());
    }

    /** Called with the data series under the pointer, or <code>null</code> when the pointer leaves it. */
    private void setHoverListener(Consumer<DataSeries> listener)
    {
        this.hoverListener = listener;
    }

    /**
     * Frames the item of the series with the given UUID while the pointer is on the
     * item or on its line in the chart; <code>null</code> if there is none.
     */
    private void setPointedAt(String uuid)
    {
        this.pointedAt = uuid;
        redrawChangedFrames();
    }

    /** Called with the series of the item under the pointer, or <code>null</code>. */
    private void pointAt(DataSeries series)
    {
        hoverListener.accept(series);

        // only what the chart can highlight
        setPointedAt(chart != null && series != null && hasLine(series) ? series.getUUID() : null);
    }

    private void redrawChangedFrames()
    {
        for (Control child : getChildren())
            if (child instanceof PaintItem item && item.framed != isFramed(item.series))
                item.redraw();
    }

    private void onUpdate()
    {
        // disposed items do not report that the pointer left them
        pointAt(null);

        for (Control child : getChildren())
            if (child instanceof PaintItem)
                child.dispose();

        // unpin a series that has no line in the chart anymore
        String pinned = chart != null ? chart.getPinnedSeries() : null;
        if (pinned != null && configurator.getSelectedDataSeries().stream()
                        .noneMatch(s -> s.getUUID().equals(pinned) && hasLine(s)))
            chart.setPinnedSeries(null);

        for (DataSeries series : configurator.getSelectedDataSeries())
            createItem(series);

        layout();
        getParent().layout();

        // a new item gets MouseEnter only with the next mouse event, even if the pointer is on it already
        if (getDisplay().getCursorControl() instanceof PaintItem item && item.getParent() == this)
            pointAt(item.series);
    }

    private void createItem(DataSeries series)
    {
        PaintItem item = new PaintItem(this, series);
        item.addMouseListener(MouseListener.mouseUpAdapter(e -> {
            // only the left button: the right one opens the context menu
            if (e.button == 1 && e.count == 1)
            {
                pinBeforeClick = chart != null ? chart.getPinnedSeries() : null;
                togglePin(series);
            }

            listeners.forEach(
                            l -> l.selectionChanged(new SelectionChangedEvent(this, new StructuredSelection(series))));
        }));
    }

    private void restorePinBeforeClick()
    {
        if (chart != null)
            chart.setPinnedSeries(pinBeforeClick);
    }

    private void togglePin(DataSeries series)
    {
        if (chart == null || !hasLine(series))
            return;

        chart.setPinnedSeries(isPinned(series) ? null : series.getUUID());
        redrawChangedFrames();
    }

    private boolean isFramed(DataSeries series)
    {
        return isPinned(series) || series.getUUID().equals(pointedAt);
    }

    private boolean isPinned(DataSeries series)
    {
        return chart != null && series.getUUID().equals(chart.getPinnedSeries());
    }

    /** the chart highlights lines only, not bars or hidden series */
    private static boolean hasLine(DataSeries series)
    {
        return series.isVisible() && series.isLineChart();
    }

    @Override
    public void addSelectionChangedListener(ISelectionChangedListener listener)
    {
        this.listeners.add(listener);
    }

    @Override
    public void removeSelectionChangedListener(ISelectionChangedListener listener)
    {
        this.listeners.remove(listener);
    }

    @Override
    public ISelection getSelection()
    {
        throw new UnsupportedOperationException();
    }

    @Override
    public void setSelection(ISelection selection)
    {
        throw new UnsupportedOperationException();
    }

    private static final class PaintItem extends Canvas implements Listener // NOSONAR
    {
        private static final ResourceBundle LABELS = ResourceBundle.getBundle("name.abuchen.portfolio.ui.views.labels"); //$NON-NLS-1$
        private static final int PADDING = 10;

        private final DataSeries series;

        /** as last painted: the legend redraws only the items whose frame changes */
        private boolean framed;

        private PaintItem(Composite parent, DataSeries series)
        {
            super(parent, SWT.NONE);

            this.series = series;

            addListener(SWT.Paint, this);
            addListener(SWT.Resize, this);
            addListener(SWT.MouseDoubleClick, this);
            addListener(SWT.MouseEnter, this);
            addListener(SWT.MouseExit, this);

            MenuManager menuManager = new MenuManager();
            menuManager.setRemoveAllWhenShown(true);
            menuManager.addMenuListener(this::seriesMenuAboutToShow);
            setMenu(menuManager.createContextMenu(this));

            if (series.getInstance() instanceof Security security)
                setToolTipText(TextUtil.wordwrap(security.toInfoString()));
            else if (series.getInstance() instanceof Classification classification)
                setToolTipText(classification.getPathName(true));
            else if (series.getInstance() instanceof DerivedDataSeries derived
                            && derived.getBaseDataSeries().getInstance() instanceof Classification classification)
                setToolTipText(derived.getAspect().getLabel() + ": " + classification.getPathName(true)); //$NON-NLS-1$
            else
                setToolTipText(series.getLabel());
        }

        @Override
        public void handleEvent(Event event)
        {
            switch (event.type)
            {
                case SWT.Paint:
                    paintControl(event);
                    break;
                case SWT.Resize:
                    redraw();
                    break;
                case SWT.MouseEnter:
                    ((DataSeriesChartLegend) getParent()).pointAt(series);
                    break;
                case SWT.MouseExit:
                    ((DataSeriesChartLegend) getParent()).pointAt(null);
                    break;
                case SWT.MouseDoubleClick:
                    // only a click with the left button changed the pin
                    if (event.button == 1)
                        ((DataSeriesChartLegend) getParent()).restorePinBeforeClick();
                    series.setVisible(!series.isVisible());
                    ((DataSeriesChartLegend) getParent()).configurator.fireUpdate();
                    break;
                default:
                    break;
            }
        }

        private Color getColor()
        {
            var legend = (DataSeriesChartLegend) getParent();
            return legend.resources.createColor(series.getColor());
        }

        private Color getSecondoryTriangleColor()
        {
            var legend = (DataSeriesChartLegend) getParent();
            return legend.resources.createColor(series.getColorNegative());
        }

        private void paintControl(Event e)
        {
            Color oldForeground = e.gc.getForeground();
            Color oldBackground = e.gc.getBackground();

            Point size = getSize();
            Rectangle r = new Rectangle(0, 0, size.y, size.y);
            GC gc = e.gc;

            gc.setBackground(getColor());
            gc.fillRectangle(r.x, r.y, r.width, r.height);

            if (!getSecondoryTriangleColor().equals(getColor()))
            {
                gc.setBackground(getSecondoryTriangleColor());
                GCUtil.drawBottomRightTriangleOverlay(gc, r);
            }

            gc.setForeground(getForeground());
            gc.drawRectangle(r.x, r.y, r.width - 1, r.height - 1);

            String text = series.getLabel();

            e.gc.setForeground(getForeground());
            e.gc.drawString(text, size.y + 2, 1, true);

            if (!series.isVisible())
                e.gc.drawLine(size.y + 2, size.y / 2 + 1, size.x - PADDING, size.y / 2 + 1);

            framed = ((DataSeriesChartLegend) getParent()).isFramed(series);
            if (framed)
                e.gc.drawRectangle(0, 0, size.x - 1, size.y - 1);

            e.gc.setForeground(oldForeground);
            e.gc.setBackground(oldBackground);
        }

        @Override
        public Point computeSize(int wHint, int hHint, boolean changed)
        {
            String text = series.getLabel();

            GC gc = new GC(this);
            Point extentText = gc.stringExtent(text);
            gc.dispose();

            return new Point(extentText.x + extentText.y + PADDING + 2, extentText.y + 2);
        }

        private void seriesMenuAboutToShow(IMenuManager manager) // NOSONAR
        {
            DataSeriesConfigurator configurator = ((DataSeriesChartLegend) getParent()).configurator;

            manager.add(new Action(MessageFormat.format(Messages.ChartSeriesPickerColor, "")) //$NON-NLS-1$
            {
                @Override
                public void run()
                {
                    ColorDialog colorDialog = new ColorDialog(Display.getDefault().getActiveShell());
                    colorDialog.setRGB(series.getColor());
                    RGB newColor = colorDialog.open();
                    if (newColor != null)
                    {
                        series.setColor(newColor);
                        // the Negative Color of a data series shall be
                        // equal to the main color, unless the positive or
                        // negative color is specifically modified, which is not
                        // the goal of this Action
                        series.setColorNegative(newColor);
                        configurator.fireUpdate();
                    }
                }
            });

            if (!series.isLineChart() && configurator.getUseCase().equals(UseCase.PERFORMANCE))
            {
                manager.add(new Action(MessageFormat.format(Messages.ChartSeriesPickerColor, " (> 0)")) //$NON-NLS-1$
                {
                    @Override
                    public void run()
                    {
                        ColorDialog colorDialog = new ColorDialog(Display.getDefault().getActiveShell());
                        colorDialog.setRGB(series.getColor());
                        RGB newColor = colorDialog.open();
                        if (newColor != null)
                        {
                            series.setColor(newColor);
                            configurator.fireUpdate();
                        }
                    }
                });
                manager.add(new Action(MessageFormat.format(Messages.ChartSeriesPickerColor, " (< 0)")) //$NON-NLS-1$
                {
                    @Override
                    public void run()
                    {
                        ColorDialog colorDialog = new ColorDialog(Display.getDefault().getActiveShell());
                        colorDialog.setRGB(series.getColorNegative());
                        RGB newColor = colorDialog.open();
                        if (newColor != null)
                        {
                            series.setColorNegative(newColor);
                            configurator.fireUpdate();
                        }
                    }
                });
            }

            if (series.isLineChart())
            {
                MenuManager lineStyle = new MenuManager(Messages.ChartSeriesPickerLineStyle);
                for (final LineStyle style : LineStyle.values())
                {
                    if (style == LineStyle.NONE)
                        continue;

                    Action action = new SimpleAction(LABELS.getString("lineStyle." + style.name()), a -> { //$NON-NLS-1$
                        series.setLineStyle(style);
                        configurator.fireUpdate();
                    });
                    action.setChecked(style == series.getLineStyle());
                    lineStyle.add(action);
                }
                manager.add(lineStyle);

                Action actionShowArea = new SimpleAction(Messages.ChartSeriesPickerShowArea, a -> {
                    series.setShowArea(!series.isShowArea());
                    configurator.fireUpdate();
                });
                actionShowArea.setChecked(series.isShowArea());
                manager.add(actionShowArea);

                MenuManager lineWidth = new MenuManager(Messages.ChartSeriesPickerLineWidth);
                IntStream.range(1, 4).forEach(i -> {
                    Action action = new SimpleAction(i + " px", a -> { //$NON-NLS-1$
                        series.setLineWidth(i);
                        configurator.fireUpdate();
                    });
                    action.setChecked(i == series.getLineWidth());
                    lineWidth.add(action);

                });
                manager.add(lineWidth);

            }

            if (configurator.getSelectedDataSeries().size() > 1)
            {
                manager.add(new Separator());

                MenuManager position = new MenuManager(Messages.ChartMenuPosition);
                manager.add(position);

                int index = configurator.getSelectedDataSeries().indexOf(series);

                if (index > 0)
                {
                    position.add(new SimpleAction(Messages.ChartBringForward, a -> {
                        Collections.swap(configurator.getSelectedDataSeries(), index, index - 1);
                        configurator.fireUpdate();
                    }));

                    position.add(new SimpleAction(Messages.ChartBringToFront, a -> {
                        DataSeries s = configurator.getSelectedDataSeries().remove(index);
                        configurator.getSelectedDataSeries().add(0, s);
                        configurator.fireUpdate();
                    }));

                }

                if (index < configurator.getSelectedDataSeries().size() - 1)
                {
                    position.add(new SimpleAction(Messages.ChartSendBackwards, a -> {
                        Collections.swap(configurator.getSelectedDataSeries(), index, index + 1);
                        configurator.fireUpdate();
                    }));

                    position.add(new SimpleAction(Messages.ChartSendToBack, a -> {
                        DataSeries s = configurator.getSelectedDataSeries().remove(index);
                        configurator.getSelectedDataSeries().add(s);
                        configurator.fireUpdate();
                    }));

                }

                MenuManager sorting = new MenuManager(Messages.ChartMenuSorting);
                manager.add(sorting);

                sorting.add(new SimpleAction(Messages.ChartSortAZ, a -> {
                    Collections.sort(configurator.getSelectedDataSeries(),
                                    (r, l) -> r.getLabel().compareTo(l.getLabel()));
                    configurator.fireUpdate();
                }));
                sorting.add(new SimpleAction(Messages.ChartSortZA, a -> {
                    Collections.sort(configurator.getSelectedDataSeries(),
                                    (r, l) -> l.getLabel().compareTo(r.getLabel()));
                    configurator.fireUpdate();
                }));
            }

            manager.add(new Separator());
            manager.add(new SimpleAction(series.isVisible() ? Messages.LabelHide : Messages.LabelUnhide, a -> {
                series.setVisible(!series.isVisible());
                configurator.fireUpdate();
            }));

            manager.add(new Separator());
            manager.add(new SimpleAction(Messages.ChartSeriesPickerRemove, a -> configurator.doDeleteSeries(series)));
        }
    }

    /**
     * Displays at maximum LINES lines of legend items and displays a chevron
     * menu with the additional hidden items.
     */
    private class RowPlusChevronLayout extends Layout
    {
        private static final int LINES = 2;
        private static final int PADDING = 5;
        private static final int MARGIN = 5;

        private ImageHyperlink chevron;
        private Menu chevronMenu;

        private List<PaintItem> invisible = new ArrayList<>();
        private Map<Color, Image> colorRectangles = new HashMap<>();

        private RowPlusChevronLayout(Composite host)
        {
            this.chevron = new ImageHyperlink(host, SWT.PUSH);
            this.chevron.setImage(Images.CHEVRON.image());
            this.chevron.addHyperlinkListener(new HyperlinkAdapter()
            {
                @Override
                public void linkActivated(HyperlinkEvent e)
                {
                    ImageHyperlink item = (ImageHyperlink) e.widget;

                    if (chevronMenu == null)
                    {
                        MenuManager menuMgr = new MenuManager("#PopupMenu"); //$NON-NLS-1$
                        menuMgr.setRemoveAllWhenShown(true);
                        menuMgr.addMenuListener(mgr -> overflowMenuAboutToShow(mgr));

                        chevronMenu = menuMgr.createContextMenu(item.getParent());
                    }

                    Rectangle rect = item.getBounds();
                    Point pt = item.getParent().toDisplay(new Point(rect.x, rect.y));

                    chevronMenu.setLocation(pt.x, pt.y + rect.height);
                    chevronMenu.setVisible(true);

                    item.addDisposeListener(event -> chevronMenu.dispose());
                }
            });

            this.chevron.addDisposeListener(e -> colorRectangles.values().stream().forEach(image -> image.dispose()));
        }

        @Override
        protected Point computeSize(Composite composite, int wHint, int hHint, boolean flushCache)
        {
            return layout(composite, wHint);
        }

        @Override
        protected void layout(Composite composite, boolean flushCache)
        {
            Rectangle clientArea = composite.getClientArea();
            layout(composite, clientArea.width);
        }

        private Point layout(Composite composite, int wHint)
        {
            invisible.clear();

            Point chevronSize = this.chevron.computeSize(SWT.DEFAULT, SWT.DEFAULT);
            chevron.setVisible(false);

            PaintItem[] children = getChildren(composite);
            Point[] sizes = new Point[children.length];

            for (int ii = 0; ii < children.length; ii++)
                sizes[ii] = children[ii].computeSize(SWT.DEFAULT, SWT.DEFAULT);

            int x = MARGIN - PADDING;
            int y = MARGIN - PADDING;

            int line = 0;
            int lineHeight = 0;

            int width = 0;
            int height = 0;

            for (int ii = 0; ii < sizes.length; ii++)
            {
                // add the legend item to the line if
                // a) we anyway only have one line (SWT.DEFAULT), or
                // b) it fits onto the first full lines (where there is no space
                // for the chevron needed)
                // c) it is the last item and it fits, or
                // d) it is not the last item but the chevron would still fit

                if (wHint == SWT.DEFAULT || //
                                (line < LINES - 1 && x + PADDING + sizes[ii].x <= wHint - MARGIN) || //
                                (line == LINES - 1 && x + 1 == children.length
                                                && x + PADDING + sizes[ii].x <= wHint - MARGIN)
                                || //
                                (line == LINES - 1 && x + PADDING + sizes[ii].x + PADDING + chevronSize.x <= wHint
                                                - MARGIN))
                {
                    children[ii].setBounds(x + PADDING, y + PADDING, sizes[ii].x, sizes[ii].y);
                    children[ii].setVisible(true);

                    x += PADDING + sizes[ii].x;
                    lineHeight = Math.max(lineHeight, sizes[ii].y);

                    width = Math.max(x, width);
                    height = Math.max(y + PADDING + sizes[ii].y, height);
                }
                else
                {
                    if (line < LINES - 1) // new line
                    {
                        x = MARGIN - PADDING;
                        y += PADDING + lineHeight;

                        line++;
                        lineHeight = 0;

                        children[ii].setBounds(x + PADDING, y + PADDING, sizes[ii].x, sizes[ii].y);
                        children[ii].setVisible(true);

                        x += PADDING + sizes[ii].x;
                        lineHeight = Math.max(lineHeight, sizes[ii].y);

                        width = Math.max(x, width);
                        height = Math.max(y + PADDING + sizes[ii].y, height);
                    }
                    else // chevron
                    {
                        invisible.add((PaintItem) children[ii]);
                        children[ii].setVisible(false);

                        chevron.setBounds(x + PADDING, y + PADDING, chevronSize.x, chevronSize.y);
                        chevron.setVisible(true);

                        x += PADDING + chevronSize.x;
                        lineHeight = Math.max(lineHeight, sizes[ii].y);

                        width = Math.max(x, width);
                        height = Math.max(y + PADDING + sizes[ii].y, height);

                        for (int jj = ii + 1; jj < children.length; jj++)
                        {
                            invisible.add((PaintItem) children[jj]);
                            children[jj].setVisible(false);
                        }

                        break;
                    }
                }
            }

            return new Point(width + MARGIN, height + MARGIN);
        }

        private PaintItem[] getChildren(Composite composite)
        {
            Control[] children = composite.getChildren();

            PaintItem[] answer = new PaintItem[children.length - 1];

            int index = 0;
            for (int ii = 0; ii < children.length; ii++)
            {
                if (children[ii] instanceof PaintItem paintItem)
                    answer[index++] = paintItem;
            }

            return answer;
        }

        private void overflowMenuAboutToShow(IMenuManager manager)
        {
            for (PaintItem item : invisible)
            {
                Image image = colorRectangles.computeIfAbsent(item.getColor(), color -> {
                    Image i = new Image(null, 16, 16);
                    GC gc = new GC(i);
                    gc.setBackground(color);
                    gc.fillRectangle(0, 0, 16, 16);
                    gc.dispose();
                    return i;
                });

                MenuManager mgr = new MenuManager(item.series.getLabel(), ImageDescriptor.createFromImage(image), null);
                manager.add(mgr);

                item.seriesMenuAboutToShow(mgr);
            }
        }
    }
}
