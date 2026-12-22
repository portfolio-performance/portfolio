package name.abuchen.portfolio.money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;

/**
 * Subunits that exchanges and data vendors quote in, e.g. LSE prices in pence.
 * The codes are not ISO 4217; the rate is fixed by definition and does not
 * depend on a date.
 */
@SuppressWarnings("nls")
public final class CurrencySubunits
{
    public record Subunit(String code, String parent)
    {
    }

    private static final List<Subunit> SUBUNITS = List.of( //
                    new Subunit("GBX", "GBP"), //
                    new Subunit("ILA", "ILS"), //
                    new Subunit("ZAC", "ZAR"));

    public static final BigDecimal RATE_TO_PARENT = new BigDecimal("0.01");

    private static final BigDecimal RATE_FROM_PARENT = BigDecimal.ONE.divide(RATE_TO_PARENT, 10,
                    RoundingMode.HALF_UP);

    private CurrencySubunits()
    {
    }

    public static List<Subunit> getSubunits()
    {
        return SUBUNITS;
    }

    /**
     * Returns the parent of a subunit, e.g. GBP for GBX; empty for any other
     * currency code.
     */
    public static Optional<String> getParent(String code)
    {
        return SUBUNITS.stream().filter(s -> s.code().equals(code)).map(Subunit::parent).findFirst();
    }

    /**
     * Returns 0.01 from a subunit to its parent and 100 from a parent to its
     * subunit; empty for any other pair.
     */
    public static Optional<BigDecimal> getExchangeRate(String fromCurrency, String toCurrency)
    {
        for (Subunit subunit : SUBUNITS)
        {
            if (subunit.code().equals(fromCurrency) && subunit.parent().equals(toCurrency))
                return Optional.of(RATE_TO_PARENT);
            if (subunit.parent().equals(fromCurrency) && subunit.code().equals(toCurrency))
                return Optional.of(RATE_FROM_PARENT);
        }
        return Optional.empty();
    }
}
