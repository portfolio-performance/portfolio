package name.abuchen.portfolio.util;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

import org.apache.hc.core5.http.HttpHeaders;

import name.abuchen.portfolio.util.WebAccess.WebAccessException;

/**
 * Determines how long to wait before repeating a request that the server
 * rejected, for example because the rate limit is exceeded.
 */
public final class RetryAfter
{
    /**
     * Added to the time requested by the server because servers round to full
     * seconds.
     */
    public static final Duration MARGIN = Duration.ofSeconds(1);

    private RetryAfter()
    {
    }

    /**
     * Returns the time to wait according to the Retry-After header, including
     * the {@link #MARGIN}. Empty if the header is missing or not usable. Never
     * throws an exception.
     */
    public static Optional<Duration> from(WebAccessException e)
    {
        return parse(firstHeader(e, HttpHeaders.RETRY_AFTER), firstHeader(e, HttpHeaders.DATE), Instant.now());
    }

    /**
     * Returns the time to wait for the given number of seconds requested by the
     * server, including the {@link #MARGIN}. Empty if negative.
     */
    public static Optional<Duration> ofSeconds(long seconds)
    {
        if (seconds < 0)
            return Optional.empty();

        // avoid an overflow when adding the margin
        return Optional.of(Duration.ofSeconds(Math.min(seconds, Integer.MAX_VALUE)).plus(MARGIN));
    }

    /* package */ static Optional<Duration> parse(String retryAfter, String responseDate, Instant localTime)
    {
        if (retryAfter == null)
            return Optional.empty();

        try
        {
            return ofSeconds(Long.parseLong(retryAfter.trim()));
        }
        catch (NumberFormatException ignore)
        {
            // not a number of seconds -> try the date format
        }

        // prefer the clock of the server because the local clock can be wrong
        return parseDate(retryAfter).map(
                        retryAt -> Duration.between(parseDate(responseDate).orElse(localTime), retryAt))
                        .filter(duration -> !duration.isNegative()) //
                        .map(duration -> duration.plus(MARGIN));
    }

    private static Optional<Instant> parseDate(String value)
    {
        if (value == null)
            return Optional.empty();

        try
        {
            return Optional.of(Instant.from(DateTimeFormatter.RFC_1123_DATE_TIME.parse(value.trim())));
        }
        catch (DateTimeException e)
        {
            return Optional.empty();
        }
    }

    private static String firstHeader(WebAccessException e, String name)
    {
        return e.getHeader(name).stream().findFirst().orElse(null);
    }
}
