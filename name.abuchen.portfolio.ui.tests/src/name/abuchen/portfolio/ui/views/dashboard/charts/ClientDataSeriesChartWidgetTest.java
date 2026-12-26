package name.abuchen.portfolio.ui.views.dashboard.charts;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;

import org.junit.Test;

import name.abuchen.portfolio.ui.views.dashboard.charts.ClientDataSeriesChartWidget.ClientDataSeriesType;

public class ClientDataSeriesChartWidgetTest
{
    @Test
    public void testDrawingOrderContainsAllTypes()
    {
        assertThat(ClientDataSeriesChartWidget.DRAWING_ORDER, containsInAnyOrder(ClientDataSeriesType.values()));
    }
}
