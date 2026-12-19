package name.abuchen.portfolio.ui.util.chart;

import java.time.LocalDate;

import org.eclipse.swtchart.model.DoubleArraySeriesModel;

public class TimelineSeriesModel extends DoubleArraySeriesModel
{
    private final LocalDate[] xdata;
    private final double[] xValues;
    private final double[] yValues;

    public TimelineSeriesModel(LocalDate[] xSeries, double[] ySeries)
    {
        this(xSeries, toEpochDay(xSeries), ySeries);
    }

    private TimelineSeriesModel(LocalDate[] dates, double[] xValues, double[] yValues)
    {
        super(xValues, yValues);

        this.xdata = dates;
        this.xValues = xValues;
        this.yValues = yValues;
    }

    /** The x values (epoch days), not a copy: do not change. */
    public double[] getXValues()
    {
        return xValues;
    }

    /** The y values, not a copy: do not change. */
    public double[] getYValues()
    {
        return yValues;
    }

    public LocalDate[] getXDateSeries()
    {
        return xdata;
    }

    public static double[] toEpochDay(LocalDate[] dates)
    {
        double[] answer = new double[dates.length];
        for (int ii = 0; ii < answer.length; ii++)
            answer[ii] = dates[ii].toEpochDay();
        return answer;
    }
}
