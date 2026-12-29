package name.abuchen.portfolio.util;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.LongSupplier;

/**
 * Permits a number of requests within a sliding time window. In contrast to the
 * RateLimiter of Guava, the requests are not spread evenly but can be sent at
 * once.
 */
public final class WindowRateLimiter
{
    private final int permits;
    private final long window;
    private final LongSupplier nanoTime;

    /** time of the requests within the window, oldest first */
    private final Deque<Long> requests = new ArrayDeque<>();

    public WindowRateLimiter(int permits, Duration window)
    {
        this(permits, window, System::nanoTime);
    }

    /* package */ WindowRateLimiter(int permits, Duration window, LongSupplier nanoTime)
    {
        this.permits = permits;
        this.window = window.toNanos();
        this.nanoTime = nanoTime;
    }

    /**
     * Acquires a permit without blocking.
     * 
     * @return zero if the permit is granted, otherwise the time to wait before
     *         trying again
     */
    public synchronized Duration tryAcquire()
    {
        long now = nanoTime.getAsLong();
        removeExpired(now);

        if (requests.size() < permits)
        {
            requests.addLast(now);
            return Duration.ZERO;
        }

        // recorded requests can exceed the number of permits
        long blocking = requests.stream().skip((long) requests.size() - permits).findFirst().orElseThrow();

        // round up because callers wait for full milliseconds
        return Duration.ofMillis(Duration.ofNanos(window - (now - blocking)).plusNanos(999_999).toMillis());
    }

    /**
     * Counts a request that is sent regardless of available permits.
     */
    public synchronized void record()
    {
        long now = nanoTime.getAsLong();
        removeExpired(now);
        requests.addLast(now);
    }

    private void removeExpired(long now)
    {
        while (!requests.isEmpty() && now - requests.getFirst() >= window)
            requests.removeFirst();
    }
}
