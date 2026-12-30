package name.abuchen.portfolio.ui.util.viewers;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.swt.SWT;
import org.junit.Test;

public class ColumnViewerSorterTest
{
    @Test
    public void testNaNSortsLastInBothDirections()
    {
        ColumnViewerSorter.create(e -> (Double) e).wrap(comparator -> {
            var values = new ArrayList<>(List.of(Double.NaN, 0.1, -0.2, Double.NaN));
            try
            {
                ColumnViewerSorter.SortingContext.setSortDirection(SWT.UP);
                values.sort(comparator);
                assertThat(values, is(List.of(-0.2, 0.1, Double.NaN, Double.NaN)));

                ColumnViewerSorter.SortingContext.setSortDirection(SWT.DOWN);
                values.sort(comparator.reversed());
                assertThat(values, is(List.of(0.1, -0.2, Double.NaN, Double.NaN)));
            }
            finally
            {
                ColumnViewerSorter.SortingContext.clear();
            }
            return comparator;
        });
    }
}
