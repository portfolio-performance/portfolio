package name.abuchen.portfolio.ui.util.chart;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.number.OrderingComparison.greaterThanOrEqualTo;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.swt.graphics.RGB;
import org.junit.Test;

import name.abuchen.portfolio.util.ColorConversion;

@SuppressWarnings("nls")
public class PieColorsTest
{
    private static List<RGB> colors(int count)
    {
        var colors = new PieColors();
        var result = new ArrayList<RGB>();
        for (int ii = 0; ii < count; ii++)
            result.add(colors.next());
        return result;
    }

    @Test
    public void testFirstElevenSlicesKeepTheirColors()
    {
        var hex = colors(11).stream().map(ColorConversion::toHex).map(String::toLowerCase).toList();

        assertThat(hex, contains("#a079e2", "#da7ae3", "#e47ab3", "#e57c7b", "#e7b77c", "#dde87c", "#a3e97d",
                        "#7dea92", "#7eebce", "#7fceec", "#7f92ee"));
    }

    @Test
    public void testNoTwoOfFirst44SlicesLookAlike()
    {
        var colors = colors(44);

        for (int ii = 0; ii < colors.size(); ii++)
        {
            for (int jj = ii + 1; jj < colors.size(); jj++)
            {
                var a = colors.get(ii);
                var b = colors.get(jj);
                double distance = Math.sqrt(Math.pow(a.red - b.red, 2) + Math.pow(a.green - b.green, 2)
                                + Math.pow(a.blue - b.blue, 2));

                assertThat("slice " + (ii + 1) + " vs. slice " + (jj + 1), distance, greaterThanOrEqualTo(20d));
            }
        }
    }
}
