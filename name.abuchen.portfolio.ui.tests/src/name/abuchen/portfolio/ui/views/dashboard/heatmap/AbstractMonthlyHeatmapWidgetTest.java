package name.abuchen.portfolio.ui.views.dashboard.heatmap;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.time.LocalDate;
import java.util.List;

import org.junit.Test;

import name.abuchen.portfolio.snapshot.ReportingPeriod;
import name.abuchen.portfolio.util.Interval;

public class AbstractMonthlyHeatmapWidgetTest
{
    @Test
    public void testStartYearOfFullYear()
    {
        var today = LocalDate.of(2026, 6, 15);
        var interval = new ReportingPeriod.YearX(2024).toInterval(today);

        assertThat(AbstractMonthlyHeatmapWidget.getStartYear(interval, today), is(2024));
    }

    @Test
    public void testStartYearIsNotInTheFuture()
    {
        var today = LocalDate.of(2026, 6, 15);

        var currentYear = new ReportingPeriod.YearX(2026).toInterval(today);
        assertThat(AbstractMonthlyHeatmapWidget.getStartYear(currentYear, today), is(2026));

        var nextYear = new ReportingPeriod.YearX(2027).toInterval(today);
        assertThat(AbstractMonthlyHeatmapWidget.getStartYear(nextYear, today), is(2026));
    }

    @Test
    public void testStartYearIfPeriodStartsWithinYear()
    {
        var today = LocalDate.of(2026, 6, 15);

        for (var start : List.of(LocalDate.of(2024, 6, 15), LocalDate.of(2024, 12, 30), LocalDate.of(2024, 1, 1)))
            assertThat(AbstractMonthlyHeatmapWidget.getStartYear(Interval.of(start, today), today), is(2024));
    }
}
