package name.abuchen.portfolio.money;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;
import static org.hamcrest.number.OrderingComparison.comparesEqualTo;

import java.math.BigDecimal;
import java.util.Optional;

import org.junit.Test;

@SuppressWarnings("nls")
public class CurrencySubunitsTest
{
    @Test
    public void testParentOfSubunit()
    {
        assertThat(CurrencySubunits.getParent("GBX"), is(Optional.of("GBP")));
        assertThat(CurrencySubunits.getParent("ILA"), is(Optional.of("ILS")));
        assertThat(CurrencySubunits.getParent("ZAC"), is(Optional.of("ZAR")));
    }

    @Test
    public void testNoParentOfOtherCurrencies()
    {
        assertThat(CurrencySubunits.getParent("GBP"), is(Optional.empty()));
        assertThat(CurrencySubunits.getParent("EUR"), is(Optional.empty()));
    }

    @Test
    public void testExchangeRateFromSubunitToParent()
    {
        for (var subunit : CurrencySubunits.getSubunits())
            assertThat(CurrencySubunits.getExchangeRate(subunit.code(), subunit.parent()).orElseThrow(),
                            comparesEqualTo(new BigDecimal("0.01")));
    }

    @Test
    public void testExchangeRateFromParentToSubunit()
    {
        for (var subunit : CurrencySubunits.getSubunits())
            assertThat(CurrencySubunits.getExchangeRate(subunit.parent(), subunit.code()).orElseThrow(),
                            comparesEqualTo(new BigDecimal("100")));
    }

    @Test
    public void testNoExchangeRateForOtherPairs()
    {
        assertThat(CurrencySubunits.getExchangeRate("EUR", "USD"), is(Optional.empty()));
        assertThat(CurrencySubunits.getExchangeRate("GBX", "ZAR"), is(Optional.empty()));
        assertThat(CurrencySubunits.getExchangeRate("GBP", "GBP"), is(Optional.empty()));
    }
}
