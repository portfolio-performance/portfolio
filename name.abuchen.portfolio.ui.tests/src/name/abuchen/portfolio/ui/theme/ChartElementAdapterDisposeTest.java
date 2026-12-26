package name.abuchen.portfolio.ui.theme;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.eclipse.e4.ui.css.core.engine.CSSEngine;
import org.eclipse.swt.events.DisposeListener;
import org.eclipse.swt.widgets.Control;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import name.abuchen.portfolio.ui.views.PortfolioBalanceChart;
import name.abuchen.portfolio.ui.views.SecuritiesChart;

/**
 * The charts are not SWT widgets. If the engine is not told about the disposal,
 * it keeps the chart and therefore the file after it has been closed.
 */
@SuppressWarnings("restriction")
public class ChartElementAdapterDisposeTest
{
    private final Control control = mock(Control.class);
    private final CSSEngine engine = mock(CSSEngine.class);

    @Test
    public void testSecuritiesChartIsReleased()
    {
        var chart = mock(SecuritiesChart.class);
        when(chart.getControl()).thenReturn(control);

        new SecuritiesChartCSS.ElementAdapter(chart, engine);

        assertReleasedOnDispose(chart);
    }

    @Test
    public void testPortfolioBalanceChartIsReleased()
    {
        var chart = mock(PortfolioBalanceChart.class);
        when(chart.getControl()).thenReturn(control);

        new PortfolioBalanceChartCSS.ElementAdapter(chart, engine);

        assertReleasedOnDispose(chart);
    }

    private void assertReleasedOnDispose(Object chart)
    {
        var listener = ArgumentCaptor.forClass(DisposeListener.class);
        verify(control).addDisposeListener(listener.capture());
        verify(engine, never()).handleWidgetDisposed(any());

        listener.getValue().widgetDisposed(null);

        verify(engine).handleWidgetDisposed(chart);
    }
}
