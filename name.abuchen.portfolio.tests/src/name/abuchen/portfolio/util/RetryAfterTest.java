package name.abuchen.portfolio.util;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.Test;

import name.abuchen.portfolio.util.WebAccess.WebAccessException;

@SuppressWarnings("nls")
public class RetryAfterTest
{
    private static final Instant NOW = Instant.parse("2026-12-22T10:00:00Z");

    private static Optional<Duration> seconds(long seconds)
    {
        return Optional.of(Duration.ofSeconds(seconds));
    }

    private static Optional<Duration> parse(String retryAfter)
    {
        return RetryAfter.parse(retryAfter, null, NOW);
    }

    @Test
    public void testSeconds()
    {
        assertThat(parse("60"), is(seconds(61)));
        assertThat(parse(" 60\t"), is(seconds(61)));
        assertThat(parse("0"), is(seconds(1)));
        assertThat(parse(String.valueOf(Long.MAX_VALUE)), is(seconds(Integer.MAX_VALUE + 1L)));
    }

    @Test
    public void testUnusableValues()
    {
        for (var value : new String[] { null, "", " ", "-1", "abc", "1.5", "60s", "99999999999999999999", "'", "Tue, 22",
                        "Tue, 22 Dec 2026", "Tue, 42 Dec 2026 10:01:00 GMT", "2026-12-22T10:01:00Z" })
            assertThat(value, parse(value), is(Optional.empty()));
    }

    @Test
    public void testDateUsesLocalClockWithoutUsableDateHeader()
    {
        assertThat(parse("Tue, 22 Dec 2026 10:01:00 GMT"), is(seconds(61)));
        assertThat(parse(" Tue, 22 Dec 2026 10:01:00 GMT "), is(seconds(61)));
        assertThat(RetryAfter.parse("Tue, 22 Dec 2026 10:01:00 GMT", "abc", NOW), is(seconds(61)));
    }

    @Test
    public void testDatePrefersDateHeader()
    {
        assertThat(RetryAfter.parse("Tue, 22 Dec 2026 12:00:30 GMT", "Tue, 22 Dec 2026 12:00:00 GMT", NOW),
                        is(seconds(31)));
    }

    @Test
    public void testDateInThePast()
    {
        assertThat(parse("Tue, 22 Dec 2026 09:59:59 GMT"), is(Optional.empty()));
        assertThat(parse("Tue, 22 Dec 2026 10:00:00 GMT"), is(seconds(1)));
        assertThat(RetryAfter.parse("Tue, 22 Dec 2026 10:01:00 GMT", "Tue, 22 Dec 2026 10:02:00 GMT", NOW),
                        is(Optional.empty()));
    }

    @Test
    public void testHeadersOfResponse()
    {
        assertThat(RetryAfter.from(new WebAccessException("", 429, List.of(), null)), is(Optional.empty()));
        assertThat(RetryAfter.from(new WebAccessException("", 429,
                        List.of(new Pair<>("date", "Tue, 22 Dec 2020 10:00:00 GMT"),
                                        new Pair<>("retry-after", "Tue, 22 Dec 2020 10:00:30 GMT")),
                        null)), is(seconds(31)));
    }
}
