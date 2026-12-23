package name.abuchen.portfolio.ui.theme;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.eclipse.e4.ui.css.core.engine.CSSEngine;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swtchart.Chart;
import org.eclipse.swtchart.IPlotArea;
import org.junit.Before;
import org.junit.Test;
import org.w3c.dom.css.CSSValue;

@SuppressWarnings({ "nls", "restriction" })
public class ChartCSSHandlerTest
{
    private final Color color = new Color(1, 2, 3);

    private final Chart chart = mock(Chart.class);
    private final IPlotArea plotArea = mock(IPlotArea.class);
    private final Control plotAreaControl = mock(Control.class);
    private final CSSValue value = mock(CSSValue.class);
    private final CSSEngine engine = mock(CSSEngine.class);

    @Before
    public void setup() throws Exception
    {
        when(chart.getPlotArea()).thenReturn(plotArea);
        when(plotArea.getControl()).thenReturn(plotAreaControl);
        when(value.getCssValueType()).thenReturn(CSSValue.CSS_PRIMITIVE_VALUE);
        when(engine.convert(any(), any(), any())).thenReturn(color);
    }

    @Test
    public void testBackgroundColorIsApplied() throws Exception
    {
        applyBackgroundColor();

        verify(chart).setBackground(color);
        verify(plotArea).setBackground(color);
    }

    @Test
    public void testChartWithDisposedPlotAreaIsSkipped() throws Exception
    {
        when(plotAreaControl.isDisposed()).thenReturn(true);

        applyBackgroundColor();

        verify(chart, never()).setBackground(any());
        verify(plotArea, never()).setBackground(any());
    }

    private void applyBackgroundColor() throws Exception
    {
        new ChartCSSHandler().applyCSSProperty(chart, "background-color", value, null, engine);
    }
}
