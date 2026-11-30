package name.abuchen.portfolio.ui.views.payments;

import org.eclipse.swt.graphics.Color;

import name.abuchen.portfolio.ui.util.Colors;

public class PaymentsColors
{
    private PaymentsColors()
    {
    }

    public static Color getColor(int year)
    {
        return PaymentsPalette.instance().getCyclic(year);
    }

    public static Color getExpectedColor(int year)
    {
        return Colors.brighter(getColor(year));
    }
}
