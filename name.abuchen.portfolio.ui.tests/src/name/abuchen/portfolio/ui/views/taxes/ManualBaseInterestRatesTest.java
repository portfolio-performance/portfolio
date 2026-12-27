package name.abuchen.portfolio.ui.views.taxes;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.eclipse.jface.preference.PreferenceStore;
import org.junit.Test;

@SuppressWarnings("nls")
public class ManualBaseInterestRatesTest
{
    @Test
    public void testRatesAreStoredAndResetPerYear()
    {
        var rates = new ManualBaseInterestRates(new PreferenceStore());
        rates.put(2024, new BigDecimal("2.00"));
        rates.put(2025, BigDecimal.ZERO);
        assertThat(rates.get(2024), is(Optional.of(new BigDecimal("2.00"))));

        rates.remove(2024);
        assertThat(rates.get(2024), is(Optional.empty()));
        assertThat(rates.get(2025), is(Optional.of(BigDecimal.ZERO)));
    }

    @Test
    public void testOfficialRateIsNotStoredAsManualRate()
    {
        var rates = new ManualBaseInterestRates(new PreferenceStore());

        rates.put(2024, new BigDecimal("2.00"));
        rates.put(2024, new BigDecimal("2.29"));
        assertThat(rates.get(2024), is(Optional.empty()));
    }

    @Test
    public void testParsePercent()
    {
        assertThat(ManualBaseInterestRates.parsePercent("2.53"), is(new BigDecimal("2.53")));
        assertThat(ManualBaseInterestRates.parsePercent(" 2,53 % "), is(new BigDecimal("2.53")));
        assertThat(ManualBaseInterestRates.parsePercent("-0,45"), is(new BigDecimal("-0.45")));
        assertThat(ManualBaseInterestRates.parsePercent("1,005"), is(new BigDecimal("1.01")));

        for (var invalid : List.of("", "%", "2,5x", "1.234,56"))
            assertThat(invalid, ManualBaseInterestRates.parsePercent(invalid), is(nullValue()));
    }
}
