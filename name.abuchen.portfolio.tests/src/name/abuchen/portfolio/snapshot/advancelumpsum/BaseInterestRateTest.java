package name.abuchen.portfolio.snapshot.advancelumpsum;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.math.BigDecimal;
import java.util.Optional;

import org.junit.Test;

import name.abuchen.portfolio.snapshot.advancelumpsum.BaseInterestRate.Source;

@SuppressWarnings("nls")
public class BaseInterestRateTest
{
    @Test
    public void testManualRateTakesPrecedenceOverOfficialRate()
    {
        var official = new BigDecimal("2.29");
        var manual = new BigDecimal("1.00");

        assertThat(BaseInterestRate.resolve(2024, Optional.of(manual)),
                        is(Optional.of(new BaseInterestRate(2024, manual, Source.MANUAL))));
        assertThat(BaseInterestRate.resolve(2024, Optional.empty()),
                        is(Optional.of(new BaseInterestRate(2024, official, Source.OFFICIAL))));
        assertThat(BaseInterestRate.resolve(2099, Optional.empty()), is(Optional.empty()));
    }
}
