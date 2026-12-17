package name.abuchen.portfolio.ui.util.chart;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.eclipse.jface.action.IMenuManager;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.PaintEvent;
import org.eclipse.swt.events.PaintListener;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swtchart.Chart;
import org.eclipse.swtchart.IAxis;
import org.eclipse.swtchart.IAxis.Position;
import org.eclipse.swtchart.IBarSeries;
import org.eclipse.swtchart.ICustomPaintListener;
import org.eclipse.swtchart.ILineSeries;
import org.eclipse.swtchart.ILineSeries.PlotSymbolType;
import org.eclipse.swtchart.ISeries;
import org.eclipse.swtchart.ISeries.SeriesType;
import org.eclipse.swtchart.LineStyle;
import org.eclipse.swtchart.Range;
import org.eclipse.swtchart.internal.PlotArea;
import org.eclipse.swtchart.internal.series.Series;

import name.abuchen.portfolio.ui.UIConstants;
import name.abuchen.portfolio.ui.util.Colors;

public class TimelineChart extends Chart // NOSONAR
{

    private static class MarkerLine
    {
        private LocalDate date;
        private Color color;
        private String label;
        private Double value;

        private MarkerLine(LocalDate date, Color color, String label, Double value)
        {
            this.date = date;
            this.color = color;
            this.label = label;
            this.value = value;
        }

        public long getEpochDay()
        {
            return date.toEpochDay();
        }
    }

    private static class NonTradingDayMarker
    {
        private LocalDate date;
        private Color color;

        private NonTradingDayMarker(LocalDate date, Color color)
        {
            this.date = date;
            this.color = color;
        }

        public long getEpochDay()
        {
            return date.toEpochDay();
        }
    }

    private List<MarkerLine> markerLines = new ArrayList<>();
    private List<NonTradingDayMarker> nonTradingDayMarkers = new ArrayList<>();
    private Map<Object, IAxis> addedAxis = new HashMap<>();

    private static final int HIGHLIGHT_EXTRA_WIDTH = 2;

    /** in pixels */
    private static final int HOVER_DISTANCE = 6;

    private String hoveredSeriesId;
    private Consumer<String> hoverListener = id -> {
    };
    private Consumer<String> pinListener = id -> {
    };

    /** <code>null</code> unless the press can still become a click */
    private MousePress clickStart;
    private String pinnedSeriesId;

    private ILineSeries<?> highlightedLine;
    private int highlightedOriginalWidth;
    private Color highlightedOriginalColor;

    /** by identity: a rebuilt series with the same id has its original color */
    private final Map<ILineSeries<?>, Color> dimmedOriginalColors = new IdentityHashMap<>();

    private ChartToolsManager chartTools;
    private TimelineChartToolTip toolTip;
    private ChartContextMenu contextMenu;

    @SuppressWarnings("restriction")
    public TimelineChart(Composite parent)
    {
        super(parent, SWT.NONE, null);

        // we must use the secondary constructor that is not creating the
        // PlotArea because the default constructor adds a mouse move listener
        // that is redrawing the chart on every mouse move. That leads to janky
        // UI when the tooltip is shown.
        new PlotArea(this, SWT.NONE);

        setData(UIConstants.CSS.CLASS_NAME, "chart"); //$NON-NLS-1$

        getLegend().setVisible(false);

        // x axis
        IAxis xAxis = getAxisSet().getXAxis(0);
        xAxis.getTitle().setVisible(false);
        xAxis.getTick().setVisible(false);
        xAxis.getGrid().setStyle(LineStyle.NONE);

        // y axis
        IAxis yAxis = getAxisSet().getYAxis(0);
        yAxis.getTitle().setVisible(false);
        yAxis.setPosition(Position.Secondary);

        getPlotArea().addCustomPaintListener(new ICustomPaintListener()
        {
            @Override
            public void paintControl(PaintEvent e)
            {
                paintTimeGrid(e);
                paintNonTradingDayMarker(e);
            }

            @Override
            public boolean drawBehindSeries()
            {
                return true;
            }
        });

        // added first to paint before the marker lines and other plot listeners
        getPlotArea().addCustomPaintListener(new ICustomPaintListener()
        {
            @Override
            public void paintControl(PaintEvent e)
            {
                paintHighlightedLineOnTop(e);
            }

            @Override
            public boolean drawBehindSeries()
            {
                return false;
            }
        });

        getPlotArea().getControl().addPaintListener(this::paintMarkerLines);

        toolTip = new TimelineChartToolTip(this);

        chartTools = new ChartToolsManager(this);

        ZoomMouseWheelListener.attachTo(this);
        MovePlotKeyListener.attachTo(this);
        ZoomInAreaListener.attachTo(this);
        getPlotArea().getControl().addTraverseListener(event -> event.doit = true);

        this.contextMenu = new ChartContextMenu(this);
        this.contextMenu.setLineWidthConfigurable(true);
    }

    /**
     * Offers the line width in the context menu. Offered by default; charts
     * with configurable data series switch it off because the user picks a line
     * width per data series there.
     */
    public void setLineWidthConfigurable(boolean configurable)
    {
        contextMenu.setLineWidthConfigurable(configurable);
    }

    /**
     * Highlights the series with the given id instead of the pinned one;
     * <code>null</code> ends the hover. Bars are ignored.
     */
    public void setHoveredSeries(String id)
    {
        this.hoveredSeriesId = id;
        applyHighlight();
    }

    /**
     * Sets the series that stays highlighted while no other one is hovered, or
     * <code>null</code>. Does nothing visible while the chart has no such line
     * series.
     */
    public void setPinnedSeries(String id)
    {
        this.pinnedSeriesId = id;
        applyHighlight();
    }

    /** The id of the pinned series, or <code>null</code>. */
    public String getPinnedSeries()
    {
        return pinnedSeriesId;
    }

    /**
     * Off by default, because it dims all other lines: only for charts that show
     * many similar series.
     */
    public void enableHoverHighlight()
    {
        getPlotArea().getControl().addListener(SWT.MouseMove, this::onHoverMouseMove);
        getPlotArea().getControl().addListener(SWT.MouseExit, e -> pointerOn(null, e));
        getPlotArea().getControl().addListener(SWT.MouseDown, this::onHoverMouseDown);
        getPlotArea().getControl().addListener(SWT.MouseUp, this::onHoverMouseUp);
    }

    /** Called with the id of the line the user pinned, or <code>null</code> when the pin was removed. */
    public void setPinListener(Consumer<String> listener)
    {
        this.pinListener = listener;
    }

    private void onHoverMouseDown(Event e)
    {
        // plain left button only: with Ctrl the user zooms into an area
        boolean plainLeft = e.button == 1 && e.stateMask == 0 && !chartTools.isToolActive();

        // a double-click would pin and unpin again
        clickStart = plainLeft && e.count == 1 ? new MousePress(e.x, e.y, e.time) : null;
    }

    private void onHoverMouseUp(Event e)
    {
        MousePress start = clickStart;
        clickStart = null;

        // moving, zooming, or holding the button to read the tool tip is not a click
        if (e.button != 1 || start == null || !start.isClickWhenReleasedAt(e.x, e.y, e.time))
            return;

        String id = seriesAt(e.x, e.y);

        // moves with the button down update the hover only while the tool tip is open
        hoverChanged(id);

        // a second click on the pinned line, or a click next to any line, removes the pin
        String pinned = id != null && !id.equals(pinnedSeriesId) ? id : null;

        setPinnedSeries(pinned);
        pinListener.accept(pinned);
    }

    /**
     * Called with the id of the line series under the pointer, or
     * <code>null</code>: lets the legend show which series it is.
     */
    public void setHoverListener(Consumer<String> listener)
    {
        this.hoverListener = listener;
    }

    private void hoverChanged(String id)
    {
        if (Objects.equals(id, hoveredSeriesId))
            return;

        setHoveredSeries(id);
        hoverListener.accept(id);
    }

    private void onHoverMouseMove(Event e)
    {
        // dragging to zoom or with a chart tool; a drag with the tool tip open follows the lines
        boolean dragging = (e.stateMask & SWT.BUTTON_MASK) != 0;
        if (dragging && (chartTools.isToolActive() || !toolTip.isShown()))
            return;

        pointerOn(seriesAt(e.x, e.y), e);
    }

    private void pointerOn(String id, Event e)
    {
        if (Objects.equals(id, hoveredSeriesId))
            return;

        hoverChanged(id);

        // an open tool tip still marks the previous highlight
        if (toolTip.isShown())
            toolTip.refresh(e);
    }

    /** the id of the line series closest to the point, or null if none is closer than HOVER_DISTANCE */
    private String seriesAt(int x, int y)
    {
        IAxis xAxis = getAxisSet().getXAxis(0);
        double from = xAxis.getDataCoordinate(x - HOVER_DISTANCE);
        double to = xAxis.getDataCoordinate(x + HOVER_DISTANCE);

        ISeries<?> closest = null;
        double closestDistance = HOVER_DISTANCE;

        for (ISeries<?> series : getSeriesSet().getSeries())
        {
            // not series.getXSeries(): it copies all data on every call
            if (!(series instanceof ILineSeries<?>) || !(series.getDataModel() instanceof TimelineSeriesModel model))
                continue;

            IAxis yAxis = getAxisSet().getYAxis(series.getYAxisId());

            double distance = LineHitTest.distance(model.getXValues(), model.getYValues(), from, to,
                            xAxis::getPixelCoordinate, yAxis::getPixelCoordinate, x, y);

            // on a tie the line drawn on top wins: the highlighted one, otherwise the later one
            boolean wins = distance < closestDistance || (distance == closestDistance
                            && (closest == null || closest != highlightedLine));
            if (wins)
            {
                closest = series;
                closestDistance = distance;
            }
        }

        return closest != null ? closest.getId() : null;
    }

    public String getHighlightedSeriesId()
    {
        return highlightedLine != null ? highlightedLine.getId() : null;
    }

    /** The color of the data series, not the highlighted or dimmed one. */
    public Color getOriginalLineColor(ILineSeries<?> series)
    {
        if (series == highlightedLine)
            return highlightedOriginalColor;

        return dimmedOriginalColors.getOrDefault(series, series.getLineColor());
    }

    /** Call after the series were deleted and added again: the new lines are drawn without highlighting. */
    public void refreshHighlight()
    {
        // applying alone skips an unchanged highlighted line and would leave new lines undimmed
        removeHighlight();
        applyHighlight();
    }

    private ILineSeries<?> lineSeries(String id)
    {
        return id != null && getSeriesSet().getSeries(id) instanceof ILineSeries<?> line ? line : null;
    }

    private void applyHighlight()
    {
        ILineSeries<?> line = lineSeries(hoveredSeriesId);
        if (line == null)
            line = lineSeries(pinnedSeriesId);

        // same line: skip the redraw (a rebuilt series is another object)
        if (line == highlightedLine)
            return;

        removeHighlight();

        if (line != null)
        {
            RGB background = getPlotArea().getBackground().getRGB();

            highlightedOriginalWidth = line.getLineWidth();
            line.setLineWidth(highlightedOriginalWidth + HIGHLIGHT_EXTRA_WIDTH);

            highlightedOriginalColor = line.getLineColor();
            line.setLineColor(new Color(HighlightColor.boost(highlightedOriginalColor.getRGB(), background)));

            for (ISeries<?> other : getSeriesSet().getSeries())
            {
                if (other != line && other instanceof ILineSeries<?> otherLine)
                {
                    Color original = otherLine.getLineColor();
                    otherLine.setLineColor(new Color(HighlightColor.dim(original.getRGB(), background)));
                    dimmedOriginalColors.put(otherLine, original);
                }
            }

            highlightedLine = line;
        }

        redraw();
    }

    private void removeHighlight()
    {
        // rebuilt series are other objects: they have the colors and width of their data series already
        if (isInChart(highlightedLine))
        {
            highlightedLine.setLineWidth(highlightedOriginalWidth);
            highlightedLine.setLineColor(highlightedOriginalColor);
        }

        dimmedOriginalColors.forEach((series, original) -> {
            if (isInChart(series))
                series.setLineColor(original);
        });

        dimmedOriginalColors.clear();
        highlightedLine = null;
    }

    private boolean isInChart(ISeries<?> series)
    {
        return series != null && getSeriesSet().getSeries(series.getId()) == series;
    }

    // not bringToFront: the order of the series set also orders the tool tip rows and the CSV export
    @SuppressWarnings("restriction")
    private void paintHighlightedLineOnTop(PaintEvent e)
    {
        if (!isInChart(highlightedLine) || !(highlightedLine instanceof Series<?> series))
            return;

        // the translucent area is drawn already, a second one would darken it and cover the other lines
        boolean areaEnabled = highlightedLine.isAreaEnabled();
        highlightedLine.enableArea(false);
        try
        {
            Point size = getPlotArea().getSize();
            series.draw(e.gc, size.x, size.y);
        }
        finally
        {
            highlightedLine.enableArea(areaEnabled);
        }
    }

    public void addMarkerLine(LocalDate date, Color color, String label)
    {
        addMarkerLine(date, color, label, null);
    }

    public void addMarkerLine(LocalDate date, Color color, String label, Double value)
    {
        this.markerLines.add(new MarkerLine(date, color, label, value));
        Collections.sort(this.markerLines, (ml1, ml2) -> ml1.date.compareTo(ml2.date));
    }

    public void clearMarkerLines()
    {
        this.markerLines.clear();
    }

    public void addNonTradingDayMarker(LocalDate date, Color color)
    {
        this.nonTradingDayMarkers.add(new NonTradingDayMarker(date, color));
        Collections.sort(this.nonTradingDayMarkers, (ml1, ml2) -> ml1.date.compareTo(ml2.date));
    }

    public void removeNonTradingDayMarker(LocalDate date, Color color)
    {
        this.nonTradingDayMarkers.remove(new NonTradingDayMarker(date, color));
    }

    public void clearNonTradingDayMarker()
    {
        this.nonTradingDayMarkers.clear();
    }

    public void addPlotPaintListener(PaintListener listener)
    {
        getPlotArea().addCustomPaintListener(new ICustomPaintListener()
        {
            @Override
            public void paintControl(PaintEvent e)
            {
                listener.paintControl(e);
            }

            @Override
            public boolean drawBehindSeries()
            {
                return false;
            }
        });
    }

    public ILineSeries<Integer> addDateSeries(String id, LocalDate[] dates, double[] values, String label)
    {
        return addDateSeries(id, dates, values, Colors.BLACK, false, label);
    }

    public ILineSeries<Integer> addDateSeries(String id, LocalDate[] dates, double[] values, Color color, String label)
    {
        return addDateSeries(id, dates, values, color, false, label);
    }

    private ILineSeries<Integer> addDateSeries(String id, LocalDate[] dates, double[] values, Color color,
                    boolean showArea, String label)
    {
        @SuppressWarnings("unchecked")
        var lineSeries = (ILineSeries<Integer>) getSeriesSet().createSeries(SeriesType.LINE, id);
        lineSeries.setDescription(label);
        lineSeries.setDataModel(new TimelineSeriesModel(dates, values));
        lineSeries.enableArea(showArea);
        lineSeries.setLineWidth(ChartLineWidth.get());
        lineSeries.setSymbolType(PlotSymbolType.NONE);
        lineSeries.setLineColor(color);
        lineSeries.setAntialias(SWT.ON);
        return lineSeries;
    }

    public IBarSeries<Integer> addDateBarSeries(String id, LocalDate[] dates, double[] values, String label)
    {
        return addDateBarSeries(id, dates, values, Colors.DARK_GRAY, label);
    }

    public IBarSeries<Integer> addDateBarSeries(String id, LocalDate[] dates, double[] values, Color color,
                    String label)
    {
        @SuppressWarnings("unchecked")
        var barSeries = (IBarSeries<Integer>) getSeriesSet().createSeries(SeriesType.BAR, id);
        barSeries.setDescription(label);
        barSeries.setDataModel(new TimelineSeriesModel(dates, values));
        barSeries.setBarColor(color);
        barSeries.setBarPadding(100);
        return barSeries;
    }

    public TimelineChartToolTip getToolTip()
    {
        return toolTip;
    }

    public ChartToolsManager getChartToolsManager()
    {
        return chartTools;
    }

    private void paintTimeGrid(PaintEvent e)
    {
        IAxis xAxis = getAxisSet().getXAxis(0);
        Range range = xAxis.getRange();

        LocalDate start = LocalDate.ofEpochDay((long) range.lower);
        LocalDate end = LocalDate.ofEpochDay((long) range.upper);

        TimeGridHelper.paintTimeGrid(this, e, start, end, cursor -> xAxis.getPixelCoordinate(cursor.toEpochDay()));
    }

    private void paintMarkerLines(PaintEvent e) // NOSONAR
    {
        if (markerLines.isEmpty())
            return;

        IAxis xAxis = getAxisSet().getXAxis(0);
        IAxis yAxis = getAxisSet().getYAxis(0);

        int labelExtentX = 0;
        int labelStackY = 0;

        for (MarkerLine marker : markerLines)
        {
            int x = xAxis.getPixelCoordinate(marker.getEpochDay());

            e.gc.setLineStyle(SWT.LINE_SOLID);
            e.gc.setForeground(marker.color);
            e.gc.setLineWidth(ChartLineWidth.get());
            e.gc.drawLine(x, 0, x, e.height);

            if (marker.label != null)
            {
                Point textExtent = e.gc.textExtent(marker.label);
                boolean flip = x + 5 + textExtent.x > e.width;
                int textX = flip ? x - 5 - textExtent.x : x + 5;
                labelStackY = labelExtentX > textX ? labelStackY + textExtent.y : 0;
                labelExtentX = x + 5 + textExtent.x;

                e.gc.drawText(marker.label, textX, e.height - 20 - labelStackY, true);
            }

            if (marker.value != null)
            {
                int y = yAxis.getPixelCoordinate(marker.value);
                e.gc.drawLine(x - 5, y, x + 5, y);
            }
        }
    }

    private void paintNonTradingDayMarker(PaintEvent eventNonTradingDay) // NOSONAR
    {
        if (nonTradingDayMarkers.isEmpty())
            return;
        IAxis xAxis = getAxisSet().getXAxis(0);
        Range range = xAxis.getRange();
        LocalDate start = LocalDate.ofEpochDay((long) range.lower);
        LocalDate end = LocalDate.ofEpochDay((long) range.upper);
        long days = ChronoUnit.DAYS.between(start, end);
        double dayWidth = Math.ceil((eventNonTradingDay.width) / (days - 1d));
        int markerWidthXLeft = (int) (dayWidth / 2);
        ArrayList<LocalDate> nonTradingDayDates = new ArrayList<>();
        for (NonTradingDayMarker marker : nonTradingDayMarkers)
        {
            nonTradingDayDates.add(marker.date);
        }
        for (NonTradingDayMarker marker : nonTradingDayMarkers)
        {
            int x = xAxis.getPixelCoordinate(marker.getEpochDay());
            double barWidth = 0;
            for (LocalDate date = marker.date; date.isBefore(end); date = date.plusDays(1))
            {
                if (!nonTradingDayDates.contains(date))
                    break;
                barWidth = barWidth + dayWidth;
            }
            if (nonTradingDayDates.contains(marker.date.minusDays(1)))
                continue;

            if (barWidth < 3)
                barWidth = 3;
            eventNonTradingDay.gc.setBackground(marker.color);
            eventNonTradingDay.gc.setLineWidth(0);
            eventNonTradingDay.gc.setAlpha(100);
            eventNonTradingDay.gc.fillRectangle(x - markerWidthXLeft, 25, (int) barWidth,
                            eventNonTradingDay.height - 25);
            eventNonTradingDay.gc.setBackgroundPattern(null);
            eventNonTradingDay.gc.setAlpha(255); // Dirty fix to avoid that the
                                                 // whole chart is adjusted
        }
    }

    public void exportMenuAboutToShow(IMenuManager manager, String label)
    {
        this.contextMenu.exportMenuAboutToShow(manager, label);
    }

    public void resetAxes()
    {
        for (IAxis axis : getAxisSet().getAxes())
            axis.setRange(new Range(0, 1));
    }

    public void adjustRange()
    {
        try
        {
            setRedraw(false);

            getAxisSet().adjustRange();
            ChartUtil.addYMargins(this, 0.08);
        }
        finally
        {
            setRedraw(true);
        }
    }

    @Override
    public void save(String filename, int format)
    {
        // the image shows the series in their own colors
        removeHighlight();
        try
        {
            ChartUtil.save(this, filename, format);
        }
        finally
        {
            applyHighlight();
        }
    }

    @Override
    public boolean setFocus()
    {
        return getPlotArea().getControl().setFocus();
    }

    public IAxis getOrCreateAxis(Object key, Supplier<IAxis> axisFactory)
    {
        return addedAxis.computeIfAbsent(key, x -> {
            IAxis axis = axisFactory.get();

            // As we are dynamically adding the series, we have to check whether
            // the updates on the chart are suspended. Otherwise, the layout
            // information is not available for the axis and then #adjustRange
            // will fail

            if (isUpdateSuspended())
            {
                // resuming updates will trigger #updateLayout
                suspendUpdate(false);
                suspendUpdate(true);
            }

            return axis;
        });
    }
}
