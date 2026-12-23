package name.abuchen.portfolio.ui.jobs.priceupdate;

import java.text.MessageFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;

import name.abuchen.portfolio.online.AuthenticationExpiredException;
import name.abuchen.portfolio.online.FeedConfigurationException;
import name.abuchen.portfolio.online.RateLimitExceededException;
import name.abuchen.portfolio.ui.Messages;
import name.abuchen.portfolio.ui.PortfolioPlugin;
import name.abuchen.portfolio.util.RetryAfter;

/* package */ class RunTaskGroupJob extends Job
{
    /**
     * Number of consecutive retries before failing permanently.
     */
    /* package */ static final int MAX_RETRIES = 3;

    /**
     * Give up if the server asks to wait for more than two minutes, for example
     * because a daily quota is used up. Includes the margin that is added to
     * the time requested by the server.
     */
    private static final Duration MAX_RETRY_AFTER = Duration.ofMinutes(2).plus(RetryAfter.MARGIN);

    private final CountDownLatch canceled = new CountDownLatch(1);

    private final List<Task> tasks;
    private final PriceUpdateRequest request;

    RunTaskGroupJob(String groupingCriterion, List<Task> tasks, PriceUpdateRequest request)
    {
        super(groupingCriterion);
        this.tasks = tasks;
        this.request = request;

        setRule(new GroupingCriterionSchedulingRule(groupingCriterion));
    }

    @Override
    protected void canceling()
    {
        canceled.countDown();
    }

    /**
     * Waits for the given duration. Returns early if the job is canceled.
     */
    /* package */ void pause(Duration duration) throws InterruptedException
    {
        canceled.await(duration.toMillis(), TimeUnit.MILLISECONDS); // NOSONAR
    }

    @Override
    protected IStatus run(IProgressMonitor monitor)
    {
        // create a mutable copy
        var candidates = new ArrayList<Task>(tasks);

        int retriesLeft = MAX_RETRIES;

        while (!candidates.isEmpty())
        {
            if (monitor.isCanceled())
                return Status.CANCEL_STATUS;

            var task = candidates.removeFirst();

            task.status.setStatus(UpdateStatus.LOADING, null);

            try
            {
                var status = task.update();

                retriesLeft = MAX_RETRIES;

                task.status.setStatus(status, null);

                task.security.getEphemeralData().touchFeedLastUpdate();

                if (status == UpdateStatus.MODIFIED)
                    request.markDirty();
            }
            catch (AuthenticationExpiredException e)
            {
                task.status.setStatus(UpdateStatus.ERROR, Messages.MsgAuthenticationExpired);
                for (var c : candidates)
                    c.status.setStatus(UpdateStatus.ERROR, Messages.MsgAuthenticationExpired);

                // stop processing further tasks
                return Status.OK_STATUS;
            }
            catch (FeedConfigurationException e)
            {
                // the server did respond, hence the limit is not exceeded
                retriesLeft = MAX_RETRIES;

                task.security.getEphemeralData().setHasPermanentError();
                task.status.setStatus(UpdateStatus.ERROR, e.getMessage());

                PortfolioPlugin.log(MessageFormat.format(Messages.MsgInstrumentWithConfigurationIssue,
                                task.security.getName()), e);
            }
            catch (RateLimitExceededException e)
            {
                var retryAfter = e.getRetryAfter();

                if (retriesLeft > 0 && retryAfter.isPositive() && retryAfter.compareTo(MAX_RETRY_AFTER) <= 0)
                {
                    retriesLeft--;

                    // add candidate back to the list to retry later
                    candidates.addFirst(task);

                    task.status.setStatus(UpdateStatus.WAITING, MessageFormat.format(
                                    Messages.MsgRateLimitExceededAndRetrying, task.security.getName(), retriesLeft));

                    try
                    {
                        pause(retryAfter);
                    }
                    catch (InterruptedException ie)
                    {
                        Thread.currentThread().interrupt();
                        return Status.CANCEL_STATUS;
                    }
                }
                else
                {
                    task.status.setStatus(UpdateStatus.ERROR,
                                    MessageFormat.format(Messages.MsgRateLimitExceeded, task.security.getName()));
                    for (var c : candidates)
                        c.status.setStatus(UpdateStatus.ERROR,
                                        MessageFormat.format(Messages.MsgRateLimitExceeded, c.security.getName()));

                    // stop processing further tasks
                    return Status.OK_STATUS;
                }
            }
            catch (Exception e)
            {
                retriesLeft = MAX_RETRIES;

                task.status.setStatus(UpdateStatus.ERROR, e.getMessage());
                PortfolioPlugin.log(e);
            }
        }

        return Status.OK_STATUS;
    }
}
