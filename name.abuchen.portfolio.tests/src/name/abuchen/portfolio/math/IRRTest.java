package name.abuchen.portfolio.math;

import static org.hamcrest.core.Is.is;
import static org.hamcrest.MatcherAssert.assertThat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Month;
import java.util.Arrays;
import java.util.List;

import org.hamcrest.number.IsCloseTo;
import org.junit.Test;

public class IRRTest
{

    @Test
    public void testSimpleExcelTestCase()
    {
        double result = IRR.calculate(Arrays.asList( //
                        LocalDate.of(2010, Month.JANUARY, 1), //
                        LocalDate.of(2010, Month.DECEMBER, 31)), //
                        Arrays.asList(-200d, 210d));

        result = new BigDecimal(result).setScale(8, RoundingMode.HALF_UP).doubleValue();
        double excel = new BigDecimal(0.050140747d).setScale(8, RoundingMode.HALF_UP).doubleValue();

        assertThat(result, is(excel));
    }

    @Test
    public void testComplexExcelTestCaseWithSlowCurve()
    {
        double result = IRR.calculate(Arrays.asList( //
                        LocalDate.of(2002, Month.NOVEMBER, 30), //
                        LocalDate.of(2007, Month.JUNE, 11), //
                        LocalDate.of(2008, Month.MAY, 11), //
                        LocalDate.of(2009, Month.MAY, 1), //
                        LocalDate.of(2010, Month.JUNE, 1), //
                        LocalDate.of(2011, Month.MAY, 2), //
                        LocalDate.of(2012, Month.APRIL, 30), //
                        LocalDate.of(2012, Month.DECEMBER, 6)), //
                        Arrays.asList(-4398d, 200d, 270d, 280d, 280d, 300d, 330d, 14508d));

        double excel = 0.1444629967d;

        assertThat(result, IsCloseTo.closeTo(excel, 0.0001d));
    }

    // issue #1904
    @Test
    public void testSmallConvergenceInterval()
    {
        double result = IRR.calculate(Arrays.asList(
                        LocalDate.of(2019, Month.MAY, 24),
                        LocalDate.of(2020, Month.JANUARY, 13),
                        LocalDate.of(2020, Month.JUNE, 29)),
                        Arrays.asList(-1560.94, -1160d, 42.80));

        double excel = -0.999251643;

        assertThat(result, IsCloseTo.closeTo(excel, 0.0001d));
    }

    /**
     * Without any inflow (for example a total loss with no valuation left at
     * the end), the IRR is -100 %.
     */
    @Test
    public void testTotalLoss()
    {
        assertThat(IRR.calculate(Arrays.asList(LocalDate.of(2020, Month.JANUARY, 1),
                        LocalDate.of(2020, Month.DECEMBER, 31)), Arrays.asList(-1000d, 0d)), is(-1d));

        assertThat(IRR.calculate(Arrays.asList(LocalDate.of(2020, Month.JANUARY, 1)), Arrays.asList(-1000d)),
                        is(-1d));
    }

    /**
     * A large loss within a few days results in an IRR close to -100 %. The
     * Newton method must not step to a rate below 0 (NaN).
     */
    @Test
    public void testLargeLossWithinOneDay()
    {
        double result = IRR.calculate(Arrays.asList(LocalDate.of(2020, Month.JANUARY, 1),
                        LocalDate.of(2020, Month.JANUARY, 2)), Arrays.asList(-1000d, 500d));

        assertThat(result, IsCloseTo.closeTo(Math.pow(0.5, 365) - 1, 0.0001d));
    }

    /**
     * There is no rate for a gain within the same day. It must not be reported
     * as a loss.
     */
    @Test
    public void testGainWithinSameDayIsNoLoss()
    {
        var day = LocalDate.of(2020, Month.JANUARY, 1);

        assertNoRate(Arrays.asList(day, day), Arrays.asList(-1000d, 1100d));

        // with a fee booked later
        assertNoRate(Arrays.asList(day, day, day.plusDays(30)), Arrays.asList(-1000d, 1100d, -5d));
    }

    /**
     * With a fee after a sale at a loss, there might be no rate at all. The
     * result must not be an arbitrary number.
     */
    @Test
    public void testLossWithLaterFeeHasNoRate()
    {
        var day = LocalDate.of(2020, Month.JANUARY, 1);

        assertNoRate(Arrays.asList(day, day.plusDays(1), day.plusDays(2)), Arrays.asList(-200d, 50d, -5d));
        assertNoRate(Arrays.asList(day, day.plusDays(365), day.plusDays(1825)), Arrays.asList(-1000d, 300d, -5d));

        // with a valuation of 0 at the end
        assertNoRate(Arrays.asList(day, day.plusDays(365), day.plusDays(1825), day.plusDays(1900)),
                        Arrays.asList(-1000d, 300d, -5d, 0d));
    }

    private void assertNoRate(List<LocalDate> dates, List<Double> values)
    {
        assertThat(Double.isFinite(IRR.calculate(dates, values)), is(false));
    }

    @Test
    public void testLargeLossWithFeeAndWithoutValuation()
    {
        var day = LocalDate.of(2020, Month.JANUARY, 1);

        // fee on the day of the sale, valuation of 0 at the end
        double result = IRR.calculate(Arrays.asList(day, day.plusDays(10), day.plusDays(10), day.plusDays(30)),
                        Arrays.asList(-1000d, 505d, -5d, 0d));

        assertThat(result, IsCloseTo.closeTo(Math.pow(0.5, 365 / 10d) - 1, 0.000001d));
    }

    @Test
    public void testLargeLossIsNotReportedAsGain()
    {
        // the Newton method alone returns a huge positive number
        double result = IRR.calculate(Arrays.asList(LocalDate.of(2020, Month.JANUARY, 1),
                        LocalDate.of(2020, Month.JANUARY, 2)), Arrays.asList(-547.2d, 15.81d));

        assertThat(result, IsCloseTo.closeTo(-1d, 0.000001d));
    }
}
