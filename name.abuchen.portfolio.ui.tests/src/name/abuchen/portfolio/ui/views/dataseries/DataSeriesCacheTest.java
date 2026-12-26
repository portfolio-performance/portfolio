package name.abuchen.portfolio.ui.views.dataseries;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.sameInstance;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.swt.graphics.RGB;
import org.junit.Test;

import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.money.ExchangeRateProviderFactory;
import name.abuchen.portfolio.snapshot.filter.ClientFilter;
import name.abuchen.portfolio.ui.util.ClientFilterMenu;
import name.abuchen.portfolio.util.Interval;

@SuppressWarnings("nls")
public class DataSeriesCacheTest
{
    private final Client client = new Client();
    private final DataSeriesCache cache = new DataSeriesCache(client, new ExchangeRateProviderFactory(client));
    private final Interval interval = Interval.of(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31));

    @Test
    public void testResultIsReusedUntilCacheIsCleared()
    {
        var series = createSeries(c -> c);

        var first = cache.lookup(series, interval);
        assertThat(cache.lookup(series, interval), is(sameInstance(first)));

        cache.clear();
        assertThat(cache.lookup(series, interval), is(not(sameInstance(first))));
    }

    @Test
    public void testResultIsNotKeptIfCacheIsClearedDuringCalculation()
    {
        var calculations = new AtomicInteger();

        // the filter is applied as part of the calculation
        var series = createSeries(c -> {
            if (calculations.incrementAndGet() == 1)
                cache.clear();
            return c;
        });

        var outdated = cache.lookup(series, interval);
        var current = cache.lookup(series, interval);

        assertThat(current, is(not(sameInstance(outdated))));
        assertThat(cache.lookup(series, interval), is(sameInstance(current)));
        assertThat(calculations.get(), is(2));
    }

    private DataSeries createSeries(ClientFilter filter)
    {
        var item = new ClientFilterMenu.Item("id", "label", "", filter);
        return new DataSeries(DataSeries.Type.CLIENT_FILTER, item, "label", new RGB(0, 0, 0));
    }
}
