package name.abuchen.portfolio.model;

import java.util.Arrays;
import java.util.Locale;

import name.abuchen.portfolio.Messages;
import name.abuchen.portfolio.money.Values;

/**
 * Partial exemption (Teilfreistellung) of an investment fund held by a private
 * investor according to § 20 InvStG. The value is the fraction of the gains
 * that is exempt from tax, for example 0.30 for equity funds.
 */
public enum PartialExemption
{
    NONE(0.00, Messages.PartialExemptionNone), //
    MIXED_FUND(0.15, Messages.PartialExemptionMixedFund), //
    EQUITY_FUND(0.30, Messages.PartialExemptionEquityFund), //
    REAL_ESTATE_FUND(0.60, Messages.PartialExemptionRealEstateFund), //
    FOREIGN_REAL_ESTATE_FUND(0.80, Messages.PartialExemptionForeignRealEstateFund);

    private static final double PRECISION = 1E-9;

    private final double value;
    private final String description;

    private PartialExemption(double value, String description)
    {
        this.value = value;
        this.description = description;
    }

    /**
     * German language without a country also counts as Germany because the
     * language preference offers a plain German entry.
     */
    public static boolean isRelevantFor(Locale locale)
    {
        var country = locale.getCountry();
        return country.isEmpty() ? Locale.GERMAN.getLanguage().equals(locale.getLanguage())
                        : Locale.GERMANY.getCountry().equals(country);
    }

    public static String[] getLabels()
    {
        return Arrays.stream(values()).map(e -> Values.Percent2.format(e.value) + " - " + e.description) //$NON-NLS-1$
                        .toArray(String[]::new);
    }

    /** Returns null if the index does not denote an option. */
    public static Double valueAt(int index)
    {
        return index >= 0 && index < values().length ? values()[index].value : null;
    }

    /** Returns -1 if the value is not one of the statutory rates. */
    public static int indexOf(Double value)
    {
        for (var candidate : values())
            if (value != null && Math.abs(candidate.value - value) < PRECISION)
                return candidate.ordinal();

        return -1;
    }
}
