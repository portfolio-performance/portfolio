package name.abuchen.portfolio.ui.views.payments;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.Test;

import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.ui.views.payments.PaymentsViewModel.Line;

public class PaymentsAccumulatedChartBuilderTest
{
    /**
     * Creates a line with 10 in each of the given months.
     */
    private static Line line(int noOfMonths, int... months)
    {
        var line = mock(Line.class);
        when(line.getNoOfMonths()).thenReturn(noOfMonths);
        when(line.getValueOrZero(anyInt())).thenReturn(0L);
        for (int month : months)
            when(line.getValueOrZero(month)).thenReturn(Values.Amount.factorize(10));
        return line;
    }

    private static PaymentsViewModel model(Line booked, Line expected)
    {
        // create the return values first, Mockito does not support nested
        // stubbing
        int noOfMonths = booked.getNoOfMonths();

        var model = mock(PaymentsViewModel.class);
        when(model.getNoOfMonths()).thenReturn(noOfMonths);
        when(model.getSum()).thenReturn(booked);
        when(model.getExpectedSum()).thenReturn(expected);
        return model;
    }

    @Test
    public void testSeriesEndsWithTheLastExpectedPayment()
    {
        var model = model(line(3, 0, 2), line(6, 3, 5));

        assertThat(PaymentsAccumulatedChartBuilder.accumulateBookedAndExpected(model, 0),
                        is(new double[] { 10, 10, 20, 30, 30, 40 }));
    }

    @Test
    public void testSeriesIncludesPaymentsBookedAfterTheLastExpectedPayment()
    {
        // second year: expected in April, booked in May (the current month)
        var model = model(line(17, 0, 16), line(16, 15));

        assertThat(PaymentsAccumulatedChartBuilder.accumulateBookedAndExpected(model, 12),
                        is(new double[] { 0, 0, 0, 10, 20 }));
    }

    @Test
    public void testSeriesOfTheFollowingYear()
    {
        var model = model(line(12, 11), line(14, 13));

        assertThat(PaymentsAccumulatedChartBuilder.accumulateBookedAndExpected(model, 12),
                        is(new double[] { 0, 10 }));
    }

    @Test
    public void testYearWithoutExpectedPaymentsHasNoSeries()
    {
        var model = model(line(17, 0, 16), line(16, 15));

        assertThat(PaymentsAccumulatedChartBuilder.accumulateBookedAndExpected(model, 0).length, is(0));
    }
}
