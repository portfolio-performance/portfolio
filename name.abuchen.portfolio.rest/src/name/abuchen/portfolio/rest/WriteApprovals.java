package name.abuchen.portfolio.rest;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import name.abuchen.portfolio.rest.internal.ApiException;
import name.abuchen.portfolio.rest.spi.HostApplication;
import name.abuchen.portfolio.rest.spi.WriteConfirmation;

/**
 * The one place a change asks the user before it is made.
 *
 * Every write route comes through here, and the waiting happens on the HTTP
 * worker thread rather than inside the task the UI thread runs: a dialog shown
 * from a task already on the UI thread would hold that thread for as long as the
 * user reads, and the deadline that keeps a caller from hanging would pass while
 * the answer is still open - a change would then be applied that nobody was told
 * about. So the question is asked first, the answer is waited for while holding
 * no thread, and only a yes queues the change.
 *
 * Three things can come back. A yes applies the change. A no refuses it as
 * {@code write-declined} and leaves the file untouched - that answer is not a
 * failure to reach the application, so it is not retryable. And no answer at all,
 * which is the case the code has to be honest about: after {@link #PENDING_TTL}
 * the request is dead, nothing was changed, and the caller is told
 * {@code write-unanswered} with a retry.
 *
 * "Allow for this session" is remembered for one client, one file and one
 * operation - never for whoever else holds a token, and never for another file
 * the same operation could reach. A client that was told no waits out
 * {@link #DECLINE_COOLDOWN} before it may ask again, so that a refusal cannot be
 * worn down by asking until the user gives in.
 */
public final class WriteApprovals
{
    /** how long the user has to answer before the request is dropped */
    public static final Duration PENDING_TTL = Duration.ofMinutes(2);

    /** how long a client that was refused waits before it may ask again; as long as after a refused pairing */
    public static final Duration DECLINE_COOLDOWN = PairingService.DECLINE_COOLDOWN;

    /** the longest text the prompt shows of one name; a longer one ends in an ellipsis */
    static final int MAX_SHOWN_LENGTH = 200;

    /** what the user answered, or that nothing was answered */
    public enum Decision
    {
        ALLOW_ONCE, ALLOW_SESSION, DECLINED, UNANSWERED
    }

    /** what is about to change, as facts rather than as a sentence */
    public record Facts(String operation, String fileLabel, String subjectType, String subjectName, String targetName,
                    String detail)
    {
    }

    /**
     * Who asks, and about which file: the client's id, which a session grant is
     * remembered under, its name for the prompt, and the uuid of the file.
     */
    public record Requester(String clientId, String clientName, String fileId)
    {
        /** a caller the server could not name, as in the tests that use a fixed token */
        public static final Requester UNNAMED = new Requester("", null, ""); //$NON-NLS-1$ //$NON-NLS-2$

        private String grantFor(String operation)
        {
            // the separator cannot occur in a uuid, an id or an operation name
            return clientId + '\n' + fileId + '\n' + operation;
        }
    }

    private final class Request implements WriteConfirmation
    {
        private final Facts facts;
        private final Requester requester;
        private final Instant expiresAt;
        private final CompletableFuture<Decision> outcome = new CompletableFuture<>();

        private Request(Facts facts, Requester requester, Instant expiresAt)
        {
            this.facts = facts;
            this.requester = requester;
            this.expiresAt = expiresAt;
        }

        @Override
        public String getOperation()
        {
            return facts.operation();
        }

        @Override
        public String getFileLabel()
        {
            return shown(facts.fileLabel());
        }

        @Override
        public String getSubjectType()
        {
            return facts.subjectType();
        }

        @Override
        public String getSubjectName()
        {
            return shown(facts.subjectName());
        }

        @Override
        public String getTargetName()
        {
            return shown(facts.targetName());
        }

        @Override
        public String getDetail()
        {
            return shown(facts.detail());
        }

        @Override
        public String getClientName()
        {
            return shown(requester.clientName());
        }

        @Override
        public Instant getExpiresAt()
        {
            return expiresAt;
        }

        @Override
        public void allowOnce()
        {
            outcome.complete(Decision.ALLOW_ONCE);
        }

        @Override
        public void allowForSession()
        {
            outcome.complete(Decision.ALLOW_SESSION);
        }

        @Override
        public void decline()
        {
            outcome.complete(Decision.DECLINED);
        }
    }

    private final HostApplication host;
    private final Duration ttl;
    private final Duration cooldown;
    private final Set<String> sessionGranted = new HashSet<>();
    private final Map<String, Instant> declinedUntil = new HashMap<>();

    /** the single change awaiting an answer, so that two prompts never stack */
    private Request pending;

    public WriteApprovals(HostApplication host)
    {
        this(host, PENDING_TTL);
    }

    /**
     * A shorter window than {@link #PENDING_TTL}, for the tests that have to sit
     * through one expiring.
     */
    WriteApprovals(HostApplication host, Duration ttl)
    {
        this(host, ttl, DECLINE_COOLDOWN);
    }

    /** shorter windows still, for the tests that sit through a cool-down */
    WriteApprovals(HostApplication host, Duration ttl, Duration cooldown)
    {
        this.host = host;
        this.ttl = ttl;
        this.cooldown = cooldown;
    }

    /** whether this client was granted this operation on this file for the rest of the session */
    public synchronized boolean isGrantedForSession(Requester requester, String operation)
    {
        return sessionGranted.contains(requester.grantFor(operation));
    }

    /** the operation currently awaiting an answer, or null; for the prompt and its tests */
    public synchronized String pendingOperation()
    {
        return pending == null ? null : pending.facts.operation();
    }

    /** {@link #await(Facts, Requester)} for a caller the server could not name */
    public void await(Facts facts) throws ApiException
    {
        await(facts, Requester.UNNAMED);
    }

    /**
     * Asks, and waits for the answer. Returns once the change may be applied;
     * throws when the user refused, when the request went unanswered, when this
     * client was refused a moment ago, or when another change is already
     * awaiting an answer.
     */
    public void await(Facts facts, Requester requester) throws ApiException
    {
        var grant = requester.grantFor(facts.operation());

        Request request;
        synchronized (this)
        {
            if (sessionGranted.contains(grant))
                return;

            var now = Instant.now();
            var until = declinedUntil.get(requester.clientId());
            if (until != null && now.isBefore(until))
                throw ApiException.tooManyRequests("write-cooldown", //$NON-NLS-1$
                                "The user refused a change a moment ago", //$NON-NLS-1$
                                Math.max(1, (Duration.between(now, until).toMillis() + 999) / 1000));

            if (pending != null)
                throw ApiException.tooManyRequests("write-pending", //$NON-NLS-1$
                                "Another change is awaiting the user's decision", //$NON-NLS-1$
                                Math.max(1, Duration.between(now, pending.expiresAt).getSeconds()));

            request = new Request(facts, requester, now.plus(ttl));
            pending = request;
        }

        Decision decision;
        try
        {
            // inside the try, so that a prompt which could not even be put up
            // still clears the slot: left behind, it would turn every later
            // write away as pending until the application restarts
            host.requestModelWriteApproval(request);

            decision = request.outcome.get(ttl.toMillis(), TimeUnit.MILLISECONDS);
        }
        catch (TimeoutException | ExecutionException | RuntimeException e)
        {
            decision = Decision.UNANSWERED;
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            decision = Decision.UNANSWERED;
        }
        finally
        {
            synchronized (this)
            {
                if (pending == request)
                    pending = null;
            }
            // a prompt still open on screen gets an answer it can act on: the
            // request is over, and the window is closed by its own expiry timer
            request.outcome.complete(Decision.UNANSWERED);
        }

        switch (decision)
        {
            case ALLOW_ONCE:
                return;
            case ALLOW_SESSION:
                synchronized (this)
                {
                    sessionGranted.add(grant);
                }
                return;
            case DECLINED:
                synchronized (this)
                {
                    declinedUntil.put(requester.clientId(), Instant.now().plus(cooldown));
                }
                throw ApiException.writeDeclined(
                                facts.operation() + " was refused by the user in the application"); //$NON-NLS-1$
            case UNANSWERED:
            default:
                throw ApiException.writeUnanswered(facts.operation());
        }
    }

    /**
     * A name as the prompt may show it: without control, bidi or zero-width
     * characters, and cut to {@link #MAX_SHOWN_LENGTH}. Names come from the
     * model, and a client that was allowed to create something chose them - a
     * right-to-left override or a wall of text must not decide what the user
     * reads, or push the buttons off the screen.
     */
    static String shown(String text)
    {
        if (text == null)
            return null;

        var clean = ClientStore.sanitizeName(text);
        if (clean.codePointCount(0, clean.length()) <= MAX_SHOWN_LENGTH)
            return clean;

        return clean.substring(0, clean.offsetByCodePoints(0, MAX_SHOWN_LENGTH - 1)) + '\u2026';
    }
}
