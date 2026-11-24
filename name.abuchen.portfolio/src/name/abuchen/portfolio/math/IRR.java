package name.abuchen.portfolio.math;

import java.time.LocalDate;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.Collectors;

import name.abuchen.portfolio.math.NewtonGoalSeek.Function;

public final class IRR
{
    private IRR()
    {
    }

    @SuppressWarnings("nls")
    private static double halving(Function f, double left, double right, double fLeft, double fRight,
                    double precision)
    {
        if (Math.signum(fLeft) == Math.signum(fRight))
            throw new UnsupportedOperationException("Endpoints of interval must have different sign in f");

        double center = (left + right) / 2;

        if (right - left < precision)
            return center;

        double fCenter = f.compute(center);
        if (fCenter == 0)
            return center;
        else if (Math.signum(fCenter) == Math.signum(fRight))
            return halving(f, left, center, fLeft, fCenter, precision);
        else
            return halving(f, center, right, fCenter, fRight, precision);
    }

    public static double calculate(List<LocalDate> dates, List<Double> values)
    {
        // without any inflow (nothing paid out and no valuation left at the
        // end), everything is lost
        if (values.stream().noneMatch(v -> v > 0) && values.stream().anyMatch(v -> v < 0))
            return -1;

        Function npv = new NPVFunction(dates, values);
        Function derivative = new PseudoDerivativeFunction(npv);

        // find a crude initial guess in interval (0,1)

        // npv(0) is undefined, but the limit diverges with sign given by most discounted cashflow
        // we only care about the sign, so we can use the last term
        double fLeft = values.get(values.size() - 1);
        // npv(1) is the sum of undiscounted flows
        double fRight = values.stream().collect(Collectors.summingDouble(f -> f));

        double guess;
        // if they have the same sign, let's hope the zero is reasonable, so just guess 5%
        if (Math.signum(fLeft) == Math.signum(fRight))
            guess = 1.05;
        else
            guess = halving(npv, 0, 1, fLeft, fRight, 0.001d);

        double rate = NewtonGoalSeek.seek(npv, derivative, guess);

        // after a large loss within a few days, the rate is close to 0 and the
        // Newton method can miss it (NaN or a huge number). If there is exactly
        // one solution, it is in the interval (0,1) for a loss: search there
        boolean isLossRate = rate > 0 && rate < 1;
        if (fRight < 0 && !isLossRate && hasOutflowsBeforeInflows(dates, values))
            rate = halving(npv, 0, 1, 1, fRight, 0.0000001d);

        return rate - 1;
    }

    /**
     * Returns true if there are outflows first and only inflows afterwards,
     * based on the sum per day. Then the npv has exactly one zero. Otherwise,
     * for example with a fee after the sale, there might be none or several.
     */
    private static boolean hasOutflowsBeforeInflows(List<LocalDate> dates, List<Double> values)
    {
        var flows = new TreeMap<LocalDate, Double>();
        for (int ii = 0; ii < dates.size(); ii++)
            flows.merge(dates.get(ii), values.get(ii), Double::sum);

        // ignore days without cash flow, for example a valuation of 0
        flows.values().removeIf(v -> Math.abs(v) < 0.000001d);

        if (flows.isEmpty() || flows.firstEntry().getValue() > 0)
            return false;

        boolean hasInflow = false;
        for (double flow : flows.values())
        {
            if (flow > 0)
                hasInflow = true;
            else if (hasInflow)
                return false;
        }
        return hasInflow;
    }
}
