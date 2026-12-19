package name.abuchen.portfolio.model;

import java.text.DecimalFormat;

/**
 * A limit price expressed as a percentage of a reference price (FIFO purchase
 * price) rather than an absolute quote. Stored in hundredths of a percent
 * ({@code 5000} = {@code 50%}, {@code 15040} = {@code 150.4%}).
 */
public class LimitPriceRelative extends LimitPrice
{
    public LimitPriceRelative(RelationalOperator operator, long value)
    {
        super(operator, value);
    }

    @Override
    public String toString()
    {
        return getRelationalOperator().getOperatorString() + " " + formatPercent(getValue()) + "%"; //$NON-NLS-1$ //$NON-NLS-2$
    }

    private static String formatPercent(long valueInHundredths)
    {
        return new DecimalFormat("0.##").format(valueInHundredths / 100d); //$NON-NLS-1$
    }
}
