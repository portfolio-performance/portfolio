package name.abuchen.portfolio.util;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

import java.time.Duration;

import org.junit.Test;

public class WindowRateLimiterTest
{
    // nanoTime can be negative and can overflow
    private long now = Long.MAX_VALUE - Duration.ofSeconds(5).toNanos();

    private final WindowRateLimiter limiter = new WindowRateLimiter(2, Duration.ofSeconds(60), () -> now);

    private void advance(Duration duration)
    {
        now += duration.toNanos();
    }

    @Test
    public void testPermitsAreGrantedAtOnce()
    {
        assertThat(limiter.tryAcquire(), is(Duration.ZERO));
        assertThat(limiter.tryAcquire(), is(Duration.ZERO));
        assertThat(limiter.tryAcquire(), is(Duration.ofSeconds(60)));
    }

    @Test
    public void testPermitIsAvailableAfterReturnedWait()
    {
        limiter.tryAcquire();
        advance(Duration.ofSeconds(10));
        limiter.tryAcquire();
        advance(Duration.ofSeconds(10));

        // rejected attempts do not count
        assertThat(limiter.tryAcquire(), is(Duration.ofSeconds(40)));
        assertThat(limiter.tryAcquire(), is(Duration.ofSeconds(40)));

        advance(Duration.ofSeconds(40));
        assertThat(limiter.tryAcquire(), is(Duration.ZERO));
        assertThat(limiter.tryAcquire(), is(Duration.ofSeconds(10)));
    }

    @Test
    public void testWaitIsRoundedUpToMilliseconds()
    {
        limiter.tryAcquire();
        limiter.tryAcquire();
        advance(Duration.ofSeconds(60).minusNanos(1));

        assertThat(limiter.tryAcquire(), is(Duration.ofMillis(1)));
    }

    @Test
    public void testRecordedRequestsCanExceedPermits()
    {
        for (int i = 0; i < 3; i++)
        {
            limiter.record();
            advance(Duration.ofSeconds(10));
        }

        // the first two requests must expire
        assertThat(limiter.tryAcquire(), is(Duration.ofSeconds(40)));
        advance(Duration.ofSeconds(40));
        assertThat(limiter.tryAcquire(), is(Duration.ZERO));
    }
}
