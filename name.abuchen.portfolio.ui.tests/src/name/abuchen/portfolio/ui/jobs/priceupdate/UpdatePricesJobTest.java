package name.abuchen.portfolio.ui.jobs.priceupdate;

import static org.hamcrest.CoreMatchers.instanceOf;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.sameInstance;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.stream.IntStream;

import org.junit.Test;

import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.online.QuoteFeed;
import name.abuchen.portfolio.online.impl.CoinGeckoQuoteFeed;
import name.abuchen.portfolio.ui.jobs.priceupdate.Task.HistoricalTask;
import name.abuchen.portfolio.ui.jobs.priceupdate.Task.LatestTask;

@SuppressWarnings("nls")
public class UpdatePricesJobTest
{
    private static Security security(String name, String feed)
    {
        var security = new Security(name, "EUR");
        security.setFeed(feed);
        return security;
    }

    private static List<Task> prepare(List<Security> securities, boolean includeLatest, boolean includeHistorical)
    {
        var request = new PriceUpdateRequest(new Client(), securities, includeLatest, includeHistorical);
        return UpdatePricesJob.prepareTasks(request, securities);
    }

    @Test
    public void testLatestTaskFollowsHistoricalTaskOfSameSecurity()
    {
        var securities = IntStream.range(0, 20).mapToObj(i -> security("Coin " + i, CoinGeckoQuoteFeed.ID)).toList();

        var tasks = prepare(securities, true, true);

        assertThat(tasks.size(), is(40));
        for (int i = 0; i < securities.size(); i++)
        {
            assertThat(tasks.get(2 * i), instanceOf(HistoricalTask.class));
            assertThat(tasks.get(2 * i).security, sameInstance(securities.get(i)));
            assertThat(tasks.get(2 * i + 1), instanceOf(LatestTask.class));
            assertThat(tasks.get(2 * i + 1).security, sameInstance(securities.get(i)));
        }
    }

    @Test
    public void testOnlyRequestedTasksAreCreated()
    {
        var securities = List.of(security("Coin", CoinGeckoQuoteFeed.ID));

        var latest = prepare(securities, true, false);
        assertThat(latest.size(), is(1));
        assertThat(latest.get(0), instanceOf(LatestTask.class));

        var historical = prepare(securities, false, true);
        assertThat(historical.size(), is(1));
        assertThat(historical.get(0), instanceOf(HistoricalTask.class));
    }

    @Test
    public void testUnfinishedTasksAreMarkedAsSkipped()
    {
        var securities = List.of(security("A", CoinGeckoQuoteFeed.ID), security("B", CoinGeckoQuoteFeed.ID));
        var tasks = prepare(securities, true, true);
        tasks.get(0).status.setStatus(UpdateStatus.MODIFIED, null);
        tasks.get(1).status.setStatus(UpdateStatus.ERROR, "error");
        tasks.get(2).status.setStatus(UpdateStatus.LOADING, null);
        tasks.get(3).status.setStatus(UpdateStatus.WAITING, "retrying");

        UpdatePricesJob.markUnfinishedAsSkipped(tasks);

        assertThat(tasks.stream().map(t -> t.status.getStatus()).toList(), is(List.of(UpdateStatus.MODIFIED,
                        UpdateStatus.ERROR, UpdateStatus.SKIPPED, UpdateStatus.SKIPPED)));
    }

    @Test
    public void testSkippedSecurities()
    {
        var manual = security("Manual", QuoteFeed.MANUAL);
        var broken = security("Broken", CoinGeckoQuoteFeed.ID);
        broken.getEphemeralData().setHasPermanentError();
        var securities = List.of(manual, broken);

        var request = new PriceUpdateRequest(new Client(), securities, true, true);

        assertTrue(UpdatePricesJob.prepareTasks(request, securities).isEmpty());
        for (var security : securities)
        {
            assertThat(request.getStatus(security).getHistoricStatus().getStatus(), is(UpdateStatus.SKIPPED));
            assertThat(request.getStatus(security).getLatestStatus().getStatus(), is(UpdateStatus.SKIPPED));
        }
    }
}
