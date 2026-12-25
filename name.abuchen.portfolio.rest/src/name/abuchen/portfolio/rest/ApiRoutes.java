package name.abuchen.portfolio.rest;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import name.abuchen.portfolio.PortfolioLog;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.money.ExchangeRateProviderFactory;
import name.abuchen.portfolio.rest.internal.AccountsHandler;
import name.abuchen.portfolio.rest.internal.ApiException;
import name.abuchen.portfolio.rest.internal.FileResolver;
import name.abuchen.portfolio.rest.internal.FilesHandler;
import name.abuchen.portfolio.rest.internal.HoldingsHandler;
import name.abuchen.portfolio.rest.internal.InstrumentChangeLog;
import name.abuchen.portfolio.rest.internal.InstrumentPerformanceHandler;
import name.abuchen.portfolio.rest.internal.OpenApiHandler;
import name.abuchen.portfolio.rest.internal.PairingHandler;
import name.abuchen.portfolio.rest.internal.PerformanceHandler;
import name.abuchen.portfolio.rest.internal.PortfoliosHandler;
import name.abuchen.portfolio.rest.internal.Request;
import name.abuchen.portfolio.rest.internal.Response;
import name.abuchen.portfolio.rest.internal.Router;
import name.abuchen.portfolio.rest.internal.SecuritiesHandler;
import name.abuchen.portfolio.rest.internal.TradesHandler;
import name.abuchen.portfolio.rest.internal.VersionHandler;
import name.abuchen.portfolio.rest.internal.mcp.McpEndpoint;
import name.abuchen.portfolio.rest.spi.HostApplication;
import name.abuchen.portfolio.rest.spi.OpenFile;

/**
 * Registers all v1 routes, and the MCP endpoint that dispatches into them.
 * Reads and writes are marshalled to the UI thread, with a deadline; writes
 * are additionally rejected with 423 while an application-modal dialog is open
 * or the user edits a table cell. Calculation endpoints only resolve the
 * {file} scope on the UI thread and compute off it.
 */
public final class ApiRoutes
{
    /** Shared query parameters for the instrument performance list and item routes. */
    private static final String[] INSTRUMENT_PERFORMANCE_PARAMS = { "openingDate", "closingDate", //$NON-NLS-1$ //$NON-NLS-2$
                    "reportingCurrency", "costMethod", "taxesAndFees", "metrics" }; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$

    /** Query parameters shared by both trade routes. */
    private static final String[] TRADE_PARAMS = { "status", "grouping", "costMethod", "taxesAndFees", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
                    "reportingCurrency" }; //$NON-NLS-1$

    /**
     * How long a request may wait for the UI thread. It ends in a refusal the
     * client can act on rather than in a worker parked indefinitely.
     *
     * @param uiThread
     *            the wait for the UI thread to take a request on. While the UI
     *            is busy an unbounded {@code syncExec} parks the worker and the
     *            API looks dead.
     */
    public record Deadlines(Duration uiThread)
    {
        public static final Deadlines DEFAULT = new Deadlines(Duration.ofSeconds(10));
    }

    /** the host plus how long to wait for its UI thread - everything a marshalled handler needs */
    private record UiThread(HostApplication host, Duration deadline)
    {
    }

    private ApiRoutes()
    {
    }

    public static Router create(FileAccessRegistry registry, HostApplication host, PairingService pairing)
    {
        return create(registry, host, pairing, Deadlines.DEFAULT);
    }

    public static Router create(FileAccessRegistry registry, HostApplication host, PairingService pairing,
                    Deadlines deadlines)
    {
        var ui = new UiThread(host, deadlines.uiThread());
        var router = new Router();
        var resolver = new FileResolver(registry, host);
        var files = new FilesHandler(registry, host);

        // the MCP front door: registered on this same table and dispatching
        // back into it, so the sixteen tools cannot drift from the routes they
        // are - and GET and DELETE get the router's own 405
        McpEndpoint.register(router);

        // the API's own description: a static resource, no UI thread, no auth
        router.add("GET", RestApiConstants.OPENAPI_ENDPOINT, request -> OpenApiHandler.serve()); //$NON-NLS-1$

        // the contract version: likewise static, and cheap enough to poll
        router.add("GET", RestApiConstants.VERSION_ENDPOINT, request -> VersionHandler.serve()); //$NON-NLS-1$

        // pairing endpoints run on the HTTP worker thread: the service is
        // thread-safe and prompting the user is asynchronous by contract
        router.add("POST", "/v1/auth/requests", //$NON-NLS-1$ //$NON-NLS-2$
                        request -> PairingHandler.create(pairing, parseObject(request)));
        router.add("GET", "/v1/auth/requests/{id}", //$NON-NLS-1$ //$NON-NLS-2$
                        request -> PairingHandler.poll(pairing, request.pathParam("id"))); //$NON-NLS-1$

        router.add("GET", "/v1/files", onUiThread(ui, true, files::list)); //$NON-NLS-1$ //$NON-NLS-2$

        router.add("GET", "/v1/files/{file}/instruments", read(resolver, ui, //$NON-NLS-1$ //$NON-NLS-2$
                        (client, req) -> SecuritiesHandler.list(client)));
        // literal sub-collection: the Router prefers it over the {uuid} route
        // because it has fewer placeholders, whatever the registration order
        router.add("GET", "/v1/files/{file}/instruments/attribute-types", read(resolver, ui, //$NON-NLS-1$ //$NON-NLS-2$
                        (client, req) -> SecuritiesHandler.attributeTypes(client)));
        router.add("GET", "/v1/files/{file}/instruments/{uuid}", read(resolver, ui, //$NON-NLS-1$ //$NON-NLS-2$
                        (client, req) -> SecuritiesHandler.get(client, req.pathParam("uuid")))); //$NON-NLS-1$
        router.add("PATCH", "/v1/files/{file}/instruments/{uuid}", write(resolver, ui, //$NON-NLS-1$ //$NON-NLS-2$
                        (file, req) -> {
                            var result = SecuritiesHandler.patch(file.getClient(), req.pathParam("uuid"), //$NON-NLS-1$
                                            parseObject(req));
                            InstrumentChangeLog.record(file.getLabel(), result.instrumentName(), result.changes());
                            return Response.json(200, result.entity());
                        }));
        router.add("DELETE", "/v1/files/{file}/instruments/{uuid}", write(resolver, ui, //$NON-NLS-1$ //$NON-NLS-2$
                        (file, req) -> {
                            var name = SecuritiesHandler.delete(file.getClient(), req.pathParam("uuid")); //$NON-NLS-1$
                            InstrumentChangeLog.recordDeletion(file.getLabel(), name);
                            return Response.noContent();
                        }));

        router.add("GET", "/v1/files/{file}/cash-accounts", read(resolver, ui, //$NON-NLS-1$ //$NON-NLS-2$
                        (client, req) -> AccountsHandler.list(client)));
        router.add("GET", "/v1/files/{file}/cash-accounts/{uuid}", read(resolver, ui, //$NON-NLS-1$ //$NON-NLS-2$
                        (client, req) -> AccountsHandler.get(client, req.pathParam("uuid")))); //$NON-NLS-1$

        router.add("GET", "/v1/files/{file}/investment-accounts", read(resolver, ui, //$NON-NLS-1$ //$NON-NLS-2$
                        (client, req) -> PortfoliosHandler.list(client)));
        router.add("GET", "/v1/files/{file}/investment-accounts/{uuid}", read(resolver, ui, //$NON-NLS-1$ //$NON-NLS-2$
                        (client, req) -> PortfoliosHandler.get(client, req.pathParam("uuid")))); //$NON-NLS-1$

        router.add("GET", "/v1/files/{file}/holdings", calc(resolver, ui, //$NON-NLS-1$ //$NON-NLS-2$
                        (context, req) -> Response.json(200, HoldingsHandler.list(context.client(), context.factory(),
                                        req.queryParam("date"), req.queryParam("reportingCurrency")))), //$NON-NLS-1$ //$NON-NLS-2$
                        "date", "reportingCurrency"); //$NON-NLS-1$ //$NON-NLS-2$

        router.add("GET", "/v1/files/{file}/performance", calc(resolver, ui, //$NON-NLS-1$ //$NON-NLS-2$
                        (context, req) -> Response.json(200, PerformanceHandler.list(context.client(),
                                        context.factory(), req.queryParam("openingDate"), //$NON-NLS-1$
                                        req.queryParam("closingDate"), req.queryParam("reportingCurrency"), //$NON-NLS-1$ //$NON-NLS-2$
                                        req.queryParam("costMethod")))), //$NON-NLS-1$
                        "openingDate", "closingDate", "reportingCurrency", "costMethod"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$

        // the performance report broken down by instrument. Five segments like
        // /files/{file}/instruments/{uuid}, but segment 4 is a literal in both
        // and they differ, so first-match routing cannot confuse the two and no
        // registration-order guard is needed
        router.add("GET", "/v1/files/{file}/performance/instruments", calc(resolver, ui, //$NON-NLS-1$ //$NON-NLS-2$
                        (context, req) -> Response.json(200, InstrumentPerformanceHandler.list(context.client(),
                                        context.factory(), req.queryParam("openingDate"), //$NON-NLS-1$
                                        req.queryParam("closingDate"), req.queryParam("reportingCurrency"), //$NON-NLS-1$ //$NON-NLS-2$
                                        req.queryParam("costMethod"), req.queryParam("taxesAndFees"), //$NON-NLS-1$ //$NON-NLS-2$
                                        req.queryParam("metrics")))), //$NON-NLS-1$
                        INSTRUMENT_PERFORMANCE_PARAMS);
        router.add("GET", "/v1/files/{file}/performance/instruments/{uuid}", calc(resolver, ui, //$NON-NLS-1$ //$NON-NLS-2$
                        (context, req) -> Response.json(200, InstrumentPerformanceHandler.get(context.client(),
                                        context.factory(), req.pathParam("uuid"), req.queryParam("openingDate"), //$NON-NLS-1$ //$NON-NLS-2$
                                        req.queryParam("closingDate"), req.queryParam("reportingCurrency"), //$NON-NLS-1$ //$NON-NLS-2$
                                        req.queryParam("costMethod"), req.queryParam("taxesAndFees"), //$NON-NLS-1$ //$NON-NLS-2$
                                        req.queryParam("metrics")))), //$NON-NLS-1$
                        INSTRUMENT_PERFORMANCE_PARAMS);

        // matched trades for the whole file or one instrument sub-collection
        router.add("GET", "/v1/files/{file}/trades", calc(resolver, ui, //$NON-NLS-1$ //$NON-NLS-2$
                        (context, req) -> Response.json(200, TradesHandler.list(context.client(), context.factory(),
                                        req.queryParam("status"), req.queryParam("grouping"), //$NON-NLS-1$ //$NON-NLS-2$
                                        req.queryParam("costMethod"), req.queryParam("taxesAndFees"), //$NON-NLS-1$ //$NON-NLS-2$
                                        req.queryParam("reportingCurrency")))), //$NON-NLS-1$
                        TRADE_PARAMS);
        router.add("GET", "/v1/files/{file}/instruments/{uuid}/trades", calc(resolver, ui, //$NON-NLS-1$ //$NON-NLS-2$
                        (context, req) -> Response.json(200, TradesHandler.forInstrument(context.client(),
                                        context.factory(), req.pathParam("uuid"), req.queryParam("status"), //$NON-NLS-1$ //$NON-NLS-2$
                                        req.queryParam("grouping"), req.queryParam("costMethod"), //$NON-NLS-1$ //$NON-NLS-2$
                                        req.queryParam("taxesAndFees"), req.queryParam("reportingCurrency")))), //$NON-NLS-1$ //$NON-NLS-2$
                        TRADE_PARAMS);

        return router;
    }

    /**
     * Runs the handler on the UI thread. Everything that touches the open files
     * or the model must go through here - including resolving the {file}
     * segment, which reads the list of open files.
     */
    private static Router.Handler onUiThread(UiThread ui, boolean idempotent, Router.Handler handler)
    {
        return request -> uiExecBounded(ui.host(), () -> handler.handle(request), ui.deadline(), idempotent);
    }

    private static final int NOT_STARTED = 0;
    private static final int STARTED = 1;
    private static final int ABANDONED = 2;

    /**
     * How many tasks may wait for the UI thread at once - more than requests
     * are served at once (at most 30), so that only tasks left behind by
     * requests that gave up on a blocked UI thread run into it.
     */
    private static final int MAX_QUEUED_UI_TASKS = 32;

    /** the tasks handed to the UI thread that it has not taken up yet */
    private static final AtomicInteger QUEUED_UI_TASKS = new AtomicInteger();

    /** how many tasks wait for the UI thread; not private: the bound is process-wide, and a test waits for it to drain */
    /* package */ static int queuedUiTasks()
    {
        return QUEUED_UI_TASKS.get();
    }

    /**
     * {@link HostApplication#asyncExec} with a deadline, and with exactly two
     * outcomes when it passes.
     * <p/>
     * The caller parks on the future, which holds no thread: a request given
     * up on leaves only the queued callable behind, which does nothing once the
     * UI thread reaches it.
     * <p/>
     * Whether the request ran is decided on the UI thread itself, by one
     * compare-and-set against the caller's: the callable starts only if the
     * caller has not given up yet, and the caller gives up only if the callable
     * has not started. So a request the UI thread never took on is refused as
     * {@code ui-busy} and is guaranteed never to run - the client may send it
     * again - while one that had started is reported as
     * {@code ui-request-underway}, because it will finish and a second write
     * would apply the same change twice.
     * <p/>
     * A read changes nothing, so sending it again is safe even when it had
     * started - and it is the only way to get the answer that was thrown away.
     * An {@code idempotent} request is therefore always refused as retryable.
     * <p/>
     * Not private: a test in this package drives all outcomes directly.
     */
    /* package */ static <T> T uiExecBounded(HostApplication host, Callable<T> callable, Duration deadline)
                    throws Exception
    {
        return uiExecBounded(host, callable, deadline, false);
    }

    /* package */ static <T> T uiExecBounded(HostApplication host, Callable<T> callable, Duration deadline,
                    boolean idempotent) throws Exception
    {
        // a UI thread that takes nothing on would collect one task per request
        // that gave up on it: beyond the bound, the answer is ui-busy at once
        if (QUEUED_UI_TASKS.incrementAndGet() > MAX_QUEUED_UI_TASKS)
        {
            QUEUED_UI_TASKS.decrementAndGet();
            throw ApiException.uiBusy(deadline.toMillis());
        }

        var state = new AtomicInteger(NOT_STARTED);
        // the task holds the request - its body among it - only until it is
        // given up on: a task left in the queue then holds nothing
        var work = new AtomicReference<Callable<T>>(callable);

        CompletableFuture<T> future;
        try
        {
            future = host.asyncExec(() -> {
                QUEUED_UI_TASKS.decrementAndGet();
                var task = work.getAndSet(null);
                if (task == null || !state.compareAndSet(NOT_STARTED, STARTED))
                    // the caller gave up before the UI thread got here; the model
                    // is not touched
                    return null;
                return task.call();
            });
        }
        catch (RuntimeException e)
        {
            // never queued, so never counted down
            QUEUED_UI_TASKS.decrementAndGet();
            throw e;
        }

        try
        {
            return future.get(deadline.toMillis(), TimeUnit.MILLISECONDS);
        }
        catch (TimeoutException e)
        {
            if (state.compareAndSet(NOT_STARTED, ABANDONED))
            {
                work.set(null);
                throw ApiException.uiBusy(deadline.toMillis());
            }

            if (idempotent)
                throw ApiException.uiReadTimedOut(deadline.toMillis());

            logFailureLater(future);
            throw ApiException.uiRequestUnderway(deadline.toMillis());
        }
        catch (InterruptedException e)
        {
            // the server is stopping: given up on like a timeout, so that work
            // still queued for the UI thread never runs for nobody
            if (state.compareAndSet(NOT_STARTED, ABANDONED))
                work.set(null);
            else if (!idempotent)
                logFailureLater(future);
            Thread.currentThread().interrupt();
            throw e;
        }
        catch (ExecutionException e)
        {
            throw unwrap(e);
        }
    }

    /**
     * A write that runs on after nobody waits for it any more: if it fails,
     * the log is the only place that can say so.
     */
    private static void logFailureLater(CompletableFuture<?> future)
    {
        future.whenComplete((result, failure) -> {
            if (failure != null)
                PortfolioLog.error(failure);
        });
    }

    private static Exception unwrap(ExecutionException e)
    {
        var cause = e.getCause();
        if (cause instanceof Exception exception)
            return exception;
        if (cause instanceof Error error)
            throw error;
        return e;
    }

    /**
     * For reads of the model: the JSON tree is built on the UI thread, which is
     * where the model may be read, and written out as text after it - a tree of
     * strings and numbers is detached from the model, and serializing a large
     * file's instruments is time the UI thread does not need to spend.
     */
    private static Router.Handler read(FileResolver resolver, UiThread ui,
                    BiFunction<Client, Request, JsonElement> body)
    {
        return request -> Response.json(200, uiExecBounded(ui.host(), () -> {
            var resolved = resolver.resolve(request.pathParam("file")); //$NON-NLS-1$
            return body.apply(resolved.file().getClient(), request);
        }, ui.deadline(), true));
    }

    /** what a calculation endpoint needs, fetched from the host on the UI thread */
    /* package */ record CalcContext(Client client, ExchangeRateProviderFactory factory)
    {
    }

    /**
     * For read-only calculation endpoints: resolves the {file} scope on the UI
     * thread, but runs the calculation itself off it so that an expensive
     * computation cannot freeze the UI. Deliberately without a consistency guard: a
     * concurrent user edit may - rarely - yield a transiently inconsistent
     * response or an internal error; retrying is cheap for the client, blocking
     * the UI is not.
     */
    private static Router.Handler calc(FileResolver resolver, UiThread ui,
                    BiFunction<CalcContext, Request, Response> body)
    {
        return request -> {
            var context = uiExecBounded(ui.host(), () -> {
                var file = resolver.resolve(request.pathParam("file")).file(); //$NON-NLS-1$
                return new CalcContext(file.getClient(), file.getExchangeRateProviderFactory());
            }, ui.deadline(), true);
            return body.apply(context, request);
        };
    }

    private static Router.Handler write(FileResolver resolver, UiThread ui,
                    BiFunction<OpenFile, Request, Response> body)
    {
        return onUiThread(ui, false, request -> {
            // resolve first: an unknown file is a 404 even while the user edits
            var resolved = resolver.resolve(request.pathParam("file")); //$NON-NLS-1$

            if (ui.host().isUserEditing())
                throw ApiException.locked();

            return body.apply(resolved.file(), request);
        });
    }

    private static JsonObject parseObject(Request request)
    {
        try
        {
            var element = JsonParser.parseString(new String(request.body(), StandardCharsets.UTF_8));
            if (!element.isJsonObject())
                throw ApiException.badRequest("request body must be a JSON object"); //$NON-NLS-1$
            return element.getAsJsonObject();
        }
        catch (JsonSyntaxException e)
        {
            throw ApiException.badRequest("request body is not valid JSON"); //$NON-NLS-1$
        }
    }
}
