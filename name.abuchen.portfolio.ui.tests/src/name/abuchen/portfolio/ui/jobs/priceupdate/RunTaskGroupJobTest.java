package name.abuchen.portfolio.ui.jobs.priceupdate;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertTrue;

import java.text.MessageFormat;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.jobs.JobGroup;
import org.junit.Test;

import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.LatestSecurityPrice;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.online.FeedConfigurationException;
import name.abuchen.portfolio.online.QuoteFeed;
import name.abuchen.portfolio.online.QuoteFeedData;
import name.abuchen.portfolio.online.QuoteFeedException;
import name.abuchen.portfolio.online.RateLimitExceededException;
import name.abuchen.portfolio.ui.Messages;

@SuppressWarnings("nls")
public class RunTaskGroupJobTest
{
    private static final int MAX_RETRIES = RunTaskGroupJob.MAX_RETRIES;
    private static final Duration WAIT = Duration.ofSeconds(60);

    private static class TestFeed implements QuoteFeed
    {
        @Override
        public String getId()
        {
            return "TEST";
        }

        @Override
        public String getName()
        {
            return "Test Feed";
        }

        @Override
        public Optional<LatestSecurityPrice> getLatestQuote(Security security)
        {
            return Optional.empty();
        }

        @Override
        public QuoteFeedData getHistoricalQuotes(Security security, boolean collectRawResponse)
        {
            return new QuoteFeedData();
        }
    }

    // Exercise rate limits without relying on a server.
    private static class TestTask extends Task
    {
        private final Deque<Duration> failures;
        private int calls = 0;

        TestTask(List<Duration> failures)
        {
            super("group", new TestFeed(), new FeedUpdateStatus(UpdateStatus.WAITING), new Security("Test", "EUR"));
            this.failures = new ArrayDeque<>(failures);
        }

        @Override
        public UpdateStatus update() throws QuoteFeedException
        {
            calls++;
            if (!failures.isEmpty())
                throw new RateLimitExceededException(failures.remove(), "rate limit");
            return UpdateStatus.UNMODIFIED;
        }
    }

    // Keep retry tests independent of wall-clock delays.
    private static class TestJob extends RunTaskGroupJob
    {
        private final List<Duration> pauses = new ArrayList<>();

        TestJob(Task... tasks)
        {
            super("group", List.of(tasks), request());
        }

        @Override
        void pause(Duration duration) throws InterruptedException
        {
            pauses.add(duration);
        }
    }

    private static PriceUpdateRequest request()
    {
        return new PriceUpdateRequest(new Client(), List.of(), true, true);
    }

    private static TestTask task(Duration... failures)
    {
        return new TestTask(List.of(failures));
    }

    private static TestTask failing(int times)
    {
        return new TestTask(Collections.nCopies(times, WAIT));
    }

    @Test
    public void testAttemptsAreResetAfterSuccess()
    {
        var first = failing(MAX_RETRIES);
        var second = failing(MAX_RETRIES);
        var job = new TestJob(first, second);

        var status = job.run(new NullProgressMonitor());

        assertThat(status.getSeverity(), is(IStatus.OK));
        assertThat(first.status.getStatus(), is(UpdateStatus.UNMODIFIED));
        assertThat(second.status.getStatus(), is(UpdateStatus.UNMODIFIED));
        assertThat(job.pauses, is(Collections.nCopies(2 * MAX_RETRIES, WAIT)));
    }

    @Test
    public void testAttemptsAreResetAfterConfigurationError()
    {
        assertAttemptsAreResetAfter(new FeedConfigurationException());
    }

    @Test
    public void testAttemptsAreResetAfterUnexpectedError()
    {
        assertAttemptsAreResetAfter(new QuoteFeedException("error")
        {
            private static final long serialVersionUID = 1L;
        });
    }

    private void assertAttemptsAreResetAfter(QuoteFeedException error)
    {
        var first = new TestTask(Collections.nCopies(MAX_RETRIES, WAIT))
        {
            @Override
            public UpdateStatus update() throws QuoteFeedException
            {
                super.update();
                throw error;
            }
        };
        var second = failing(MAX_RETRIES);
        var job = new TestJob(first, second);

        job.run(new NullProgressMonitor());

        assertThat(first.status.getStatus(), is(UpdateStatus.ERROR));
        assertThat(second.status.getStatus(), is(UpdateStatus.UNMODIFIED));
        assertThat(job.pauses.size(), is(2 * MAX_RETRIES));
    }

    @Test
    public void testGivesUpAfterTooManyConsecutiveFailures()
    {
        var first = failing(MAX_RETRIES + 1);
        var second = task();
        var job = new TestJob(first, second);

        job.run(new NullProgressMonitor());

        assertThat(job.pauses.size(), is(MAX_RETRIES));
        assertThat(first.calls, is(MAX_RETRIES + 1));
        assertThat(first.status.getStatus(), is(UpdateStatus.ERROR));
        assertThat(second.calls, is(0));
        assertThat(second.status.getStatus(), is(UpdateStatus.ERROR));
    }

    @Test
    public void testMessagesNameTheFeed()
    {
        var first = failing(MAX_RETRIES + 1);
        var second = task();
        var messages = new ArrayList<String>();
        var job = new TestJob(first, second)
        {
            @Override
            void pause(Duration duration)
            {
                messages.add(first.status.getMessage());
            }
        };

        job.run(new NullProgressMonitor());

        assertThat(messages.get(0), is(MessageFormat.format(Messages.MsgRateLimitExceededAndRetrying, "Test Feed",
                        MAX_RETRIES - 1)));

        var exceeded = MessageFormat.format(Messages.MsgRateLimitExceeded, "Test Feed");
        assertThat(first.status.getMessage(), is(exceeded));
        assertThat(second.status.getMessage(), is(exceeded));
    }

    @Test
    public void testGivesUpRightAwayIfWaitIsTooLong()
    {
        // 121 seconds requested by the server plus one second margin
        var first = task(Duration.ofSeconds(122));
        var second = task();
        var job = new TestJob(first, second);

        job.run(new NullProgressMonitor());

        assertThat(job.pauses.size(), is(0));
        assertThat(first.calls, is(1));
        assertThat(first.status.getStatus(), is(UpdateStatus.ERROR));
        assertThat(second.calls, is(0));
        assertThat(second.status.getStatus(), is(UpdateStatus.ERROR));
    }

    @Test
    public void testWaitsIfServerRequestsExactlyTwoMinutes()
    {
        // 120 seconds requested by the server plus one second margin
        var task = task(Duration.ofSeconds(121));
        var job = new TestJob(task);

        job.run(new NullProgressMonitor());

        assertThat(job.pauses, is(List.of(Duration.ofSeconds(121))));
        assertThat(task.status.getStatus(), is(UpdateStatus.UNMODIFIED));
    }

    @Test(timeout = 10000)
    public void testCancelEndsWait()
    {
        var monitor = new NullProgressMonitor();
        var second = task();

        // uses the real pause; canceled as soon as the first update is running
        var holder = new RunTaskGroupJob[1];
        var first = new TestTask(List.of(WAIT))
        {
            @Override
            public UpdateStatus update() throws QuoteFeedException
            {
                monitor.setCanceled(true);
                holder[0].canceling();
                return super.update();
            }
        };
        holder[0] = new RunTaskGroupJob("group", List.of(first, second), request());

        var status = holder[0].run(monitor);

        assertThat(status.getSeverity(), is(IStatus.CANCEL));
        assertThat(second.calls, is(0));
    }

    @Test
    public void testParentCancellationStopsWaitingChild() throws InterruptedException
    {
        assertParentCancellationStopsWaitingChild(false);
    }

    @Test
    public void testParentInterruptStopsWaitingChild() throws InterruptedException
    {
        assertParentCancellationStopsWaitingChild(true);
    }

    private void assertParentCancellationStopsWaitingChild(boolean interrupt) throws InterruptedException
    {
        var monitor = new NullProgressMonitor();
        var waiting = new CountDownLatch(1);
        var first = failing(1);
        var second = task();
        var child = new RunTaskGroupJob("parent-cancellation", List.of(first, second), request())
        {
            @Override
            void pause(Duration duration) throws InterruptedException
            {
                waiting.countDown();
                super.pause(duration);
            }
        };
        var group = new JobGroup("parent-cancellation", 1, 1);
        child.setJobGroup(group);
        child.schedule();

        try
        {
            assertTrue(waiting.await(5, TimeUnit.SECONDS));
            if (interrupt)
                Thread.currentThread().interrupt();
            else
                monitor.setCanceled(true);

            var status = UpdatePricesJob.joinTaskGroup(group, monitor);

            assertThat(Thread.interrupted(), is(interrupt));
            assertThat(status.getSeverity(), is(IStatus.CANCEL));
            assertThat(child.getState(), is(Job.NONE));
            assertThat(child.getResult().getSeverity(), is(IStatus.CANCEL));
            assertThat(first.calls, is(1));
            assertThat(second.calls, is(0));
        }
        finally
        {
            Thread.interrupted();
            group.cancel();
            group.join(0, null);
        }
    }

    @Test
    public void testInterruptStopsProcessing()
    {
        var task = failing(1);
        var job = new TestJob(task)
        {
            @Override
            void pause(Duration duration) throws InterruptedException
            {
                throw new InterruptedException();
            }
        };

        var status = job.run(new NullProgressMonitor());

        // also clears the flag for the following tests
        assertThat(Thread.interrupted(), is(true));
        assertThat(status.getSeverity(), is(IStatus.CANCEL));
        assertThat(task.calls, is(1));
    }
}
