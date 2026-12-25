package name.abuchen.portfolio.rest;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.junit.Test;

import name.abuchen.portfolio.rest.internal.ApiException;
import name.abuchen.portfolio.rest.internal.Progress;
import name.abuchen.portfolio.rest.spi.WriteConfirmation;
import name.abuchen.portfolio.rest.spi.WriteDetail;
import name.abuchen.portfolio.rest.testsupport.FakeHost;

/**
 * Asking the user before a file is changed.
 *
 * The distinction the whole class hangs on is between two ways a change does not
 * happen: the user said no, and nobody said anything. The first is an answer and
 * it stands - asking again would be arguing with it. The second is an absence,
 * and the caller is pointed at a retry. Either of them tested without the other
 * proves little, so the two sit next to each other here.
 */
@SuppressWarnings("nls")
public class WriteApprovalsTest
{
    private static final WriteApprovals.Facts ASSIGNMENT = new WriteApprovals.Facts("pp_assign_vehicle",
                    "Richard.portfolio", "cash-account", "Bevi", "W\u00e4hrung", List.of(aField("weight", "60 %")));

    @Test
    public void aYesLetsTheChangeThroughAndThePromptNamesIt()
    {
        var host = new FakeHost(List.of());
        var approvals = new WriteApprovals(host);

        approvals.await(ASSIGNMENT);

        // the facts travel untouched, because the prompt is written by the
        // application and not by whoever is asking
        var prompt = host.lastWriteRequest();
        assertThat(prompt, notNullValue());
        assertThat(prompt.getOperation(), is("pp_assign_vehicle"));
        assertThat(prompt.getFileLabel(), is("Richard.portfolio"));
        assertThat(prompt.getSubjectType(), is("cash-account"));
        assertThat(prompt.getSubjectName(), is("Bevi"));
        assertThat(prompt.getTargetName(), is("W\u00e4hrung"));
        assertThat(prompt.getDetails(), is(List.of(aField("weight", "60 %"))));
        assertThat(prompt.getExpiresAt(), is(notNullValue()));

        // and no question is left open behind a change that went through
        assertThat(host.writeRequests(), is(1));
        assertThat(approvals.pendingOperation(), is(nullValue()));
    }

    @Test
    public void grantingForTheSessionAsksAboutThatOperationOnlyOnce()
    {
        var host = new FakeHost(List.of());
        host.setWriteApprovalAutoAllows(false);
        var approvals = new WriteApprovals(host);

        // the first answer grants the operation for the rest of the session
        assertThat(new Running(approvals, ASSIGNMENT).answer(host, WriteConfirmation::allowForSession),
                        is(nullValue()));
        assertThat(approvals.isGrantedForSession(WriteApprovals.Requester.UNNAMED, "pp_assign_vehicle"), is(true));

        // the same operation again, and no second question
        approvals.await(ASSIGNMENT);
        assertThat(host.writeRequests(), is(1));

        // a different operation is still asked about: a session grant is not a
        // blanket yes, and deleting is not placing
        var other = new Running(approvals, new WriteApprovals.Facts("pp_delete_instrument", "Richard.portfolio",
                        "instrument", "Apple", null, null));
        waitUntil(() -> host.writeRequests() == 2);
        other.answer(host, WriteConfirmation::decline);
    }

    @Test
    public void aDenialStandsAndIsNotOfferedAgain()
    {
        var host = new FakeHost(List.of());
        host.setWriteApprovalAutoAllows(false);
        var approvals = new WriteApprovals(host);

        var refused = asApiException(new Running(approvals, ASSIGNMENT).answer(host, WriteConfirmation::decline));

        assertThat(refused.getStatus(), is(403));
        assertThat(refused.getType(), is("write-declined"));
        assertThat(refused.getDetail(), containsString("pp_assign_vehicle"));
        assertThat(approvals.pendingOperation(), is(nullValue()));
        assertThat(approvals.isGrantedForSession(WriteApprovals.Requester.UNNAMED, "pp_assign_vehicle"), is(false));
    }

    @Test
    public void nobodyAnsweringIsNotADenial()
    {
        var host = new FakeHost(List.of());
        host.setWriteApprovalAutoAllows(false);
        var approvals = new WriteApprovals(host, Duration.ofMillis(300));

        // nobody is there to answer, and the window closes on its own
        var unanswered = asApiException(new Running(approvals, ASSIGNMENT).answer(host, request ->
        {
            /* the user stays away */
        }));

        // nothing was changed and nobody said no, so this one may be asked again
        assertThat(unanswered.getStatus(), is(423));
        assertThat(unanswered.getType(), is("write-unanswered"));
        assertThat(approvals.pendingOperation(), is(nullValue()));

        // and the prompt that was never answered does not block the next one
        host.setWriteApprovalAutoAllows(true);
        approvals.await(ASSIGNMENT);
        assertThat(host.writeRequests(), is(2));
    }

    @Test
    public void whileOneChangeAwaitsAnAnswerAnotherIsTurnedAway()
    {
        var host = new FakeHost(List.of());
        host.setWriteApprovalAutoAllows(false);
        // long enough that a busy machine cannot answer by timing out first, and
        // short enough to stay a test rather than a wait
        var approvals = new WriteApprovals(host, Duration.ofMillis(2500));

        // parked on purpose: the first request stays open so that the second
        // arrives while it is open
        var parked = new Running(approvals, ASSIGNMENT);
        waitUntil(() -> host.writeRequests() == 1);
        assertThat(approvals.pendingOperation(), is("pp_assign_vehicle"));

        var turnedAway = asApiException(capture(() -> approvals.await(ASSIGNMENT)));
        assertThat(turnedAway.getStatus(), is(429));
        assertThat(turnedAway.getType(), is("write-pending"));

        // only one prompt is ever shown: a second would have the user answer a
        // question whose change is already gone
        assertThat(host.writeRequests(), is(1));

        // left to expire: answer() waits for the end, and the end is unanswered -
        // which is also what guarantees that no thread of this test outlives it
        assertThat(asApiException(parked.answer(host, request ->
        {
            /* nothing: nobody answers */
        })).getStatus(), is(423));
    }

    /** however often a prompt tries to answer, the first answer is the decision */
    @Test
    public void theFirstAnswerWins()
    {
        var host = new FakeHost(List.of());
        host.setWriteApprovalAutoAllows(false);
        var approvals = new WriteApprovals(host);

        var running = new Running(approvals, ASSIGNMENT);
        waitUntil(() -> host.writeRequests() == 1);

        var prompt = host.lastWriteRequest();
        prompt.decline();
        prompt.allowOnce(); // a second answer, which must not undo the first

        assertThat(asApiException(running.join()).getType(), is("write-declined"));
        assertThat(approvals.isGrantedForSession(WriteApprovals.Requester.UNNAMED, "pp_assign_vehicle"), is(false));
    }

    /**
     * A session grant is a yes to one client, for one file and one operation.
     * Anything else - another program holding a token, the same operation on
     * another file - is asked about again.
     */
    @Test
    public void aSessionGrantHoldsForOneClientAndOneFileOnly()
    {
        var host = new FakeHost(List.of());
        var approvals = new WriteApprovals(host);
        var agent = new WriteApprovals.Requester("client-a", "Agent A", "file-1");

        host.setWriteApprovalAutoAllows(false);
        var first = new Running(approvals, ASSIGNMENT, agent);
        assertThat(first.answer(host, WriteConfirmation::allowForSession), is(nullValue()));
        assertThat(host.lastWriteRequest().getClientName(), is("Agent A"));
        assertThat(approvals.isGrantedForSession(agent, "pp_assign_vehicle"), is(true));

        // the same client, file and operation: no second question
        approvals.await(ASSIGNMENT, agent, Progress.NONE);
        assertThat(host.writeRequests(), is(1));

        // another client with its own token is asked, and so is the same client
        // on another file
        host.setWriteApprovalAutoAllows(true);
        approvals.await(ASSIGNMENT, new WriteApprovals.Requester("client-b", "Agent B", "file-1"), Progress.NONE);
        assertThat(host.writeRequests(), is(2));
        assertThat(host.lastWriteRequest().getClientName(), is("Agent B"));

        approvals.await(ASSIGNMENT, new WriteApprovals.Requester("client-a", "Agent A", "file-2"), Progress.NONE);
        assertThat(host.writeRequests(), is(3));
    }

    /**
     * After a no, the same client is turned away for a while without a prompt:
     * asking until the user gives in is exactly what an injected agent would do.
     * Another client is not held to that answer.
     */
    @Test
    public void aRefusalKeepsThatClientAwayForAWhile()
    {
        var host = new FakeHost(List.of());
        host.setWriteApprovalAutoAllows(false);
        var approvals = new WriteApprovals(host, WriteApprovals.PENDING_TTL, Duration.ofMillis(400));
        var agent = new WriteApprovals.Requester("client-a", "Agent A", "file-1");

        var refused = asApiException(new Running(approvals, ASSIGNMENT, agent).answer(host,
                        WriteConfirmation::decline));
        assertThat(refused.getType(), is("write-declined"));

        // at once again: refused without a prompt, with a time to come back
        var cooling = asApiException(capture(() -> approvals.await(ASSIGNMENT, agent, Progress.NONE)));
        assertThat(cooling.getStatus(), is(429));
        assertThat(cooling.getType(), is("write-cooldown"));
        assertThat(cooling.getHeaders().get("Retry-After"), is(notNullValue()));
        assertThat(host.writeRequests(), is(1));

        // another client is still asked
        host.setWriteApprovalAutoAllows(true);
        approvals.await(ASSIGNMENT, new WriteApprovals.Requester("client-b", "Agent B", "file-1"), Progress.NONE);
        assertThat(host.writeRequests(), is(2));

        // and once the cool-down is over, the first client may ask again
        waitUntil(() -> capture(() -> approvals.await(ASSIGNMENT, agent, Progress.NONE)) == null);
        assertThat(host.writeRequests(), is(3));
    }

    /**
     * A prompt the host could not even put up must not leave the slot taken:
     * every later write would otherwise be turned away as pending until the
     * application restarts.
     */
    @Test
    public void aPromptThatCannotBeShownLeavesNothingPending()
    {
        var host = new FakeHost(List.of())
        {
            @Override
            public void requestModelWriteApproval(WriteConfirmation request)
            {
                throw new IllegalStateException("display is gone");
            }
        };
        var approvals = new WriteApprovals(host);

        var failed = asApiException(capture(() -> approvals.await(ASSIGNMENT)));
        assertThat(failed.getType(), is("write-unanswered"));
        assertThat(approvals.pendingOperation(), is(nullValue()));
    }

    /**
     * Names come from the model, and a client that was allowed to create
     * something chose them: control and bidi characters are dropped, and a
     * wall of text is cut, so that neither decides what the prompt shows.
     */
    @Test
    public void thePromptShowsNamesCleanedAndCut()
    {
        var host = new FakeHost(List.of());
        var approvals = new WriteApprovals(host);

        var tricky = "Bevi\u202E\u200Bgnirts\nline";
        var longName = "x".repeat(WriteApprovals.MAX_SHOWN_LENGTH + 50);
        approvals.await(new WriteApprovals.Facts("pp_assign_vehicle", "Richard.portfolio", "cash-account", tricky,
                        longName, null), new WriteApprovals.Requester("c", "Agent\u0007", "f"), Progress.NONE);

        var prompt = host.lastWriteRequest();
        assertThat(prompt.getSubjectName(), is("Bevignirtsline"));
        assertThat(prompt.getClientName(), is("Agent"));
        assertThat(prompt.getTargetName().length(), is(WriteApprovals.MAX_SHOWN_LENGTH));
        assertThat(prompt.getTargetName().endsWith("\u2026"), is(true));
        assertThat(prompt.getDetails(), is(List.of()));
    }

    private static WriteDetail aField(String name, String value)
    {
        return new WriteDetail(WriteDetail.Kind.FIELD, name, null, value, null);
    }

    /** a value of its own making must not read as a second field the user approves */
    @Test
    public void aDetailNeverLooksLikeTwo()
    {
        var host = new FakeHost(List.of());
        new WriteApprovals(host).await(new WriteApprovals.Facts("pp_update_instrument", "f", "instrument", "A", null,
                        List.of(aField("note", "x\nisin: y" + " ".repeat(300) + "\u00A0\u00A0\u00A0wkn: z"))));

        assertThat(host.lastWriteRequest().getDetails(), is(List.of(aField("note", "xisin: y  wkn: z"))));
    }

    @Test
    public void aCallerThatGivesUpEndsTheQuestion()
    {
        var host = new FakeHost(List.of());
        host.setWriteApprovalAutoAllows(false);
        var approvals = new WriteApprovals(host);
        var cancelled = new AtomicBoolean();
        var closed = new AtomicBoolean();
        var progress = new Progress()
        {
            @Override
            public void phase(String message)
            {
                // not looked at
            }

            @Override
            public void step(int done, int total, String message)
            {
                // not looked at
            }

            @Override
            public boolean isCancelled()
            {
                return cancelled.get();
            }
        };

        var outcome = new AtomicReference<Throwable>();
        var thread = new Thread(() -> outcome
                        .set(capture(() -> approvals.await(ASSIGNMENT, WriteApprovals.Requester.UNNAMED, progress))));
        thread.start();
        waitUntil(() -> host.writeRequests() == 1);
        host.lastWriteRequest().whenOver(() -> closed.set(true));
        assertThat(host.lastWriteRequest().isOver(), is(false));

        cancelled.set(true);
        waitUntil(() -> outcome.get() != null);

        assertThat(outcome.get() instanceof CancellationException, is(true));
        assertThat(closed.get(), is(true));
        assertThat(host.lastWriteRequest().isOver(), is(true));
        assertThat(approvals.pendingOperation(), is(nullValue()));

        // a yes that comes too late changes nothing
        host.lastWriteRequest().allowForSession();
        assertThat(approvals.isGrantedForSession(WriteApprovals.Requester.UNNAMED, "pp_assign_vehicle"), is(false));
    }

    // ---------------------------------------------------------------- helpers

    /** one request on its own thread, the way a route runs it */
    private static final class Running
    {
        private final Thread thread;
        private volatile Throwable outcome;

        private Running(WriteApprovals approvals, WriteApprovals.Facts facts)
        {
            this(approvals, facts, WriteApprovals.Requester.UNNAMED);
        }

        private Running(WriteApprovals approvals, WriteApprovals.Facts facts, WriteApprovals.Requester requester)
        {
            this.thread = new Thread(() -> this.outcome = capture(() -> approvals.await(facts, requester, Progress.NONE)));
            this.thread.start();
        }

        /** answers the prompt once it appears, waits for the request to end */
        private Throwable answer(FakeHost host, Consumer<WriteConfirmation> answer)
        {
            waitUntil(() -> host.lastWriteRequest() != null);
            answer.accept(host.lastWriteRequest());
            return join();
        }

        private Throwable join()
        {
            try
            {
                thread.join(10000);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
            assertThat("the request was still open after ten seconds", thread.isAlive(), is(false));
            return outcome;
        }
    }

    /** runs a call and hands back what it threw instead of throwing it */
    private static Throwable capture(Call body)
    {
        try
        {
            body.run();
            return null;
        }
        catch (Exception | Error e)
        {
            return e;
        }
    }

    /** a call that may throw, which Runnable will not allow */
    private interface Call
    {
        void run() throws Exception;
    }

    private static ApiException asApiException(Throwable t)
    {
        if (t instanceof ApiException e)
            return e;
        throw new AssertionError("expected an ApiException, got: " + t, t);
    }

    private static void waitUntil(BooleanSupplier condition)
    {
        var deadline = System.currentTimeMillis() + 10000;
        while (!condition.getAsBoolean())
        {
            if (System.currentTimeMillis() > deadline)
                throw new AssertionError("condition not met within ten seconds");
            try
            {
                Thread.sleep(10);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
        }
    }
}
