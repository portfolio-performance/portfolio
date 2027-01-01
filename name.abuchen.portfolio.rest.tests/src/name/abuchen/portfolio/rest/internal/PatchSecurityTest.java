package name.abuchen.portfolio.rest.internal;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.eclipse.core.runtime.preferences.InstanceScope;
import org.junit.Assert;
import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.rest.ApiRoutes;
import name.abuchen.portfolio.rest.ClientStore;
import name.abuchen.portfolio.rest.FileAccessRegistry;
import name.abuchen.portfolio.rest.PairingService;
import name.abuchen.portfolio.rest.WriteApprovals;
import name.abuchen.portfolio.rest.spi.WriteConfirmation;
import name.abuchen.portfolio.rest.testsupport.FakeHost;

@SuppressWarnings("nls")
public class PatchSecurityTest
{
    private static JsonObject json(String body)
    {
        return JsonParser.parseString(body).getAsJsonObject();
    }

    @Test
    public void testPatchSingleFieldLeavesOthersUntouched()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setName("Old");
        security.setIsin("DE0001234567");

        SecuritiesHandler.patch(client, security.getUUID(), json("{\"name\":\"New\"}"));

        assertThat(security.getName(), is("New"));
        assertThat(security.getIsin(), is("DE0001234567"));
    }

    @Test
    public void testNullClearsOptionalField()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setIsin("DE0001234567");

        SecuritiesHandler.patch(client, security.getUUID(), json("{\"isin\":null}"));

        assertThat(security.getIsin(), nullValue());
    }

    @Test
    public void testEmptyPatchDoesNotMarkFileDirty()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);

        var dirty = new AtomicBoolean();
        client.addPropertyChangeListener("dirty", event -> dirty.set(true));

        SecuritiesHandler.patch(client, security.getUUID(), json("{}"));
        assertThat(dirty.get(), is(false));

        SecuritiesHandler.patch(client, security.getUUID(), json("{\"name\":\"New\"}"));
        assertThat(dirty.get(), is(true));
    }

    /**
     * The application's ISIN column refuses what fails the check digit; the API
     * used to store it anyway. The whole patch fails, as for any other field.
     */
    @Test
    public void testAnInvalidIsinIsRejectedAndNothingIsApplied()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setName("Old");
        security.setIsin("DE0005557508");

        try
        {
            SecuritiesHandler.patch(client, security.getUUID(), json("{\"name\":\"New\",\"isin\":\"KEINE-ISIN\"}"));
            Assert.fail("expected ApiException");
        }
        catch (ApiException e)
        {
            assertThat(e.getStatus(), is(422));
            assertThat(e.getErrors().size(), is(1));
            assertThat(e.getErrors().get(0).field(), is("isin"));
            assertThat(e.getErrors().get(0).code(), is("invalid-isin"));
            assertThat(security.getName(), is("Old"));
            assertThat(security.getIsin(), is("DE0005557508"));
        }

        // a wrong check digit fails the same way
        try
        {
            SecuritiesHandler.patch(client, security.getUUID(), json("{\"isin\":\"DE0005557509\"}"));
            Assert.fail("expected ApiException");
        }
        catch (ApiException e)
        {
            assertThat(e.getErrors().get(0).code(), is("invalid-isin"));
        }
    }

    /** surrounding whitespace is ignored and a blank ISIN clears it, as in the ISIN column */
    @Test
    public void testIsinIsTrimmedAndBlankClearsIt()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);

        SecuritiesHandler.patch(client, security.getUUID(), json("{\"isin\":\"  IE00BK1PV551 \"}"));
        assertThat(security.getIsin(), is("IE00BK1PV551"));

        var restated = SecuritiesHandler.patch(client, security.getUUID(), json("{\"isin\":\"IE00BK1PV551 \"}"));
        assertThat(restated.changes().isEmpty(), is(true));

        SecuritiesHandler.patch(client, security.getUUID(), json("{\"isin\":\"   \"}"));
        assertThat(security.getIsin(), nullValue());
    }

    /**
     * The IB Flex importer stores identifiers that are no ISIN. Sending one back
     * unchanged must not block the rest of the patch.
     */
    @Test
    public void testAStoredInvalidIsinMayBeSentBackUnchanged()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setName("Old");
        security.setIsin("XXXXXCAD");

        var result = SecuritiesHandler.patch(client, security.getUUID(),
                        json("{\"name\":\"New\",\"isin\":\"XXXXXCAD\"}"));

        assertThat(security.getName(), is("New"));
        assertThat(security.getIsin(), is("XXXXXCAD"));
        assertThat(result.changes().size(), is(1));
        assertThat(result.changes().get(0).field(), is("name"));
    }

    /** the ISIN column stores an empty string when the user clears the cell */
    @Test
    public void testClearingAnEmptyIsinIsNoChange()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);

        for (var value : new String[] { "\"\"", "null" })
        {
            security.setIsin("");
            var result = SecuritiesHandler.patch(client, security.getUUID(), json("{\"isin\":" + value + "}"));
            assertThat(result.changes().isEmpty(), is(true));
        }
    }

    @Test
    public void testAllViolationsReportedAtOnceAndModelUnchanged()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setName("Old");

        try
        {
            SecuritiesHandler.patch(client, security.getUUID(),
                            json("{\"name\":null,\"bogus\":1,\"currencyCode\":\"XXX\"}"));
            Assert.fail("expected ApiException");
        }
        catch (ApiException e)
        {
            assertThat(e.getStatus(), is(422));
            assertThat(e.getErrors().size(), is(3));
            assertThat(security.getName(), is("Old")); // nothing applied
        }
    }

    @Test
    public void testCurrencyChangeBlockedWhenTransactionsExist()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client); // EUR by default
        new PortfolioBuilder().buy(security, "2024-01-02", 100 * Values.Share.factor(), 1000 * Values.Amount.factor())
                        .addTo(client);

        try
        {
            SecuritiesHandler.patch(client, security.getUUID(), json("{\"currencyCode\":\"USD\"}"));
            Assert.fail("expected ApiException");
        }
        catch (ApiException e)
        {
            assertThat(e.getStatus(), is(422));
            assertThat(e.getErrors().get(0).code(), is("locked-by-transactions"));
        }
    }

    @Test
    public void testCurrencyClearedToNullMarksIndex()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client); // EUR by default

        SecuritiesHandler.patch(client, security.getUUID(), json("{\"currencyCode\":null}"));

        assertThat(security.getCurrencyCode(), nullValue());
    }

    @Test
    public void testClearCurrencyRejectedForExchangeRate()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setTargetCurrencyCode("USD"); // makes it an exchange rate

        try
        {
            SecuritiesHandler.patch(client, security.getUUID(), json("{\"currencyCode\":null}"));
            Assert.fail("expected ApiException");
        }
        catch (ApiException e)
        {
            assertThat(e.getStatus(), is(422));
            assertThat(e.getErrors().get(0).code(), is("exchange-rate-requires-currency"));
            assertThat(security.getCurrencyCode(), is("EUR")); // nothing applied
        }
    }

    @Test
    public void testClearCurrencyBlockedWhenTransactionsExist()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client); // EUR by default
        new PortfolioBuilder().buy(security, "2024-01-02", 100 * Values.Share.factor(), 1000 * Values.Amount.factor())
                        .addTo(client);

        try
        {
            SecuritiesHandler.patch(client, security.getUUID(), json("{\"currencyCode\":null}"));
            Assert.fail("expected ApiException");
        }
        catch (ApiException e)
        {
            assertThat(e.getStatus(), is(422));
            assertThat(e.getErrors().get(0).code(), is("locked-by-transactions"));
        }
    }

    /**
     * Reported from a live test: setting a value to what it already was marked
     * the file dirty, and the user was asked to save a file nothing had changed.
     */
    @Test
    public void testAPatchThatRestatesValuesDoesNotMarkFileDirty()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setName("Same");

        var dirty = new AtomicBoolean();
        client.addPropertyChangeListener("dirty", event -> dirty.set(true));

        var result = SecuritiesHandler.patch(client, security.getUUID(), json("{\"name\":\"Same\"}"));
        assertThat(result.changes().isEmpty(), is(true));
        assertThat(dirty.get(), is(false));
    }

    /**
     * Found in review: the setters of the codes, the note and the currency
     * stamp the instrument as updated, so a restated value must not reach them
     * - the time would be saved with the next change. A value that differs
     * still does.
     */
    @Test
    public void testAPatchThatRestatesValuesLeavesTheInstrumentUnstamped()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setIsin("DE0007164600");
        security.setNote("watch");
        var stamped = Instant.parse("2020-01-02T03:04:05Z");
        security.setUpdatedAt(stamped);

        var restated = "{\"isin\":\" DE0007164600 \",\"note\":\"watch\",\"currencyCode\":\""
                        + security.getCurrencyCode() + "\"}";
        var result = SecuritiesHandler.patch(client, security.getUUID(), json(restated));
        assertThat(result.changes().isEmpty(), is(true));
        assertThat(security.getUpdatedAt(), is(stamped));

        SecuritiesHandler.patch(client, security.getUUID(), json("{\"note\":\"sold\"}"));
        assertThat(security.getNote(), is("sold"));
        assertThat(security.getUpdatedAt().equals(stamped), is(false));
    }

    /** the response says whether anything changed, which its body cannot */
    @Test
    public void testThePatchResponseSaysWhetherAValueChanged() throws Exception
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setName("Same");

        var node = InstanceScope.INSTANCE.getNode("rest-test-" + UUID.randomUUID());
        try
        {
            var registry = new FileAccessRegistry(node);
            registry.setEnabled("/tmp/x.portfolio", true);
            var host = new FakeHost(List.of(new FakeHost.FakeOpenFile("/tmp/x.portfolio", "x", client)));
            var router = ApiRoutes.create(registry, host,
                            new PairingService(new ClientStore(Path.of("target", "unused-client-store")), host));
            var uuid = registry.byPath("/tmp/x.portfolio").orElseThrow().uuid();
            var match = router.match("PATCH", "/v1/files/" + uuid + "/instruments/" + security.getUUID());

            var restated = match.handler().handle(new Request("PATCH", "irrelevant", match.pathParams(),
                            "{\"name\":\"Same\"}".getBytes(StandardCharsets.UTF_8)));
            assertThat(restated.headers().get(ApiRoutes.CHANGED_HEADER), is("false"));

            var changed = match.handler().handle(new Request("PATCH", "irrelevant", match.pathParams(),
                            "{\"name\":\"Other\"}".getBytes(StandardCharsets.UTF_8)));
            assertThat(changed.headers().get(ApiRoutes.CHANGED_HEADER), is("true"));
        }
        finally
        {
            node.removeNode();
        }
    }

    @Test
    public void testWriteGateReturns423WhileUserEditing() throws Exception
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);

        var node = InstanceScope.INSTANCE.getNode("rest-test-" + UUID.randomUUID());
        try
        {
            var registry = new FileAccessRegistry(node);
            registry.setEnabled("/tmp/x.portfolio", true);
            var host = new FakeHost(List.of(new FakeHost.FakeOpenFile("/tmp/x.portfolio", "x", client)));
            host.setUserEditing(true);

            var router = ApiRoutes.create(registry, host,
                            new PairingService(new ClientStore(Path.of("target", "unused-client-store")), host));
            var uuid = registry.byPath("/tmp/x.portfolio").orElseThrow().uuid();
            var match = router.match("PATCH", "/v1/files/" + uuid + "/instruments/" + security.getUUID());

            try
            {
                match.handler().handle(new Request("PATCH", "irrelevant", match.pathParams(),
                                "{\"name\":\"X\"}".getBytes(StandardCharsets.UTF_8)));
                Assert.fail("expected ApiException");
            }
            catch (ApiException e)
            {
                assertThat(e.getStatus(), is(423));
            }
        }
        finally
        {
            node.removeNode();
        }
    }

    /**
     * A change the user refuses is refused in words the caller can act on: the
     * operation named, because an agent has to know which of its own calls a "no"
     * belonged to - and because that same name is what "allow for this session" is
     * remembered under, so getting it wrong would let one yes cover a different
     * operation. The prompt is asked before the change is queued, so refusing
     * leaves the file exactly as it was.
     */
    @Test
    public void testARefusalNamesTheOperationItRefuses() throws Exception
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setName("ACME");

        var node = InstanceScope.INSTANCE.getNode("rest-test-" + UUID.randomUUID());
        try
        {
            var registry = new FileAccessRegistry(node);
            registry.setEnabled("/tmp/x.portfolio", true);
            var host = new FakeHost(List.of(new FakeHost.FakeOpenFile("/tmp/x.portfolio", "x", client)));
            host.setWriteApprovalAutoAllows(false);

            var router = ApiRoutes.create(registry, host,
                            new PairingService(new ClientStore(Path.of("target", "unused-client-store")), host));
            var uuid = registry.byPath("/tmp/x.portfolio").orElseThrow().uuid();
            var match = router.match("PATCH", "/v1/files/" + uuid + "/instruments/" + security.getUUID());

            // the route parks on the answer, so the answer comes from elsewhere
            var answering = new Thread(() ->
            {
                WriteConfirmation seen = null;
                for (int i = 0; i < 2000 && seen == null; i++)
                {
                    seen = host.lastWriteRequest();
                    try
                    {
                        Thread.sleep(5);
                    }
                    catch (InterruptedException e)
                    {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                if (seen != null)
                    seen.decline();
            });
            answering.setDaemon(true);
            answering.start();

            try
            {
                match.handler().handle(new Request("PATCH", "irrelevant", match.pathParams(),
                                "{\"note\":\"anders\"}".getBytes(StandardCharsets.UTF_8)));
                Assert.fail("a refused write went through");
            }
            catch (ApiException e)
            {
                assertThat(e.getStatus(), is(403));
                assertThat(e.getType(), is("write-declined"));
                assertThat(e.getDetail(), containsString("pp_update_instrument"));
            }

            var prompt = host.lastWriteRequest();
            assertThat(prompt, is(notNullValue()));
            assertThat(prompt.getOperation(), is("pp_update_instrument"));
            assertThat(prompt.getSubjectName(), is("ACME \u00B7 DE0001"));
            assertThat(prompt.getFileLabel(), is("x"));

            // and the refusal did not grant anything, to this or any other call
            assertThat(host.writeRequests(), is(1));
            assertThat(security.getNote(), is(nullValue()));
        }
        finally
        {
            node.removeNode();
        }
    }

    /** the prompt waits for the user to finish an edit: a yes must not undo an edit it did not show */
    @Test
    public void testAYesDoesNotCoverWhatChangedMeanwhile() throws Exception
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setName("ACME");
        security.setNote("old");

        var node = InstanceScope.INSTANCE.getNode("rest-test-" + UUID.randomUUID());
        try
        {
            var registry = new FileAccessRegistry(node);
            registry.setEnabled("/tmp/x.portfolio", true);
            var host = new FakeHost(List.of(new FakeHost.FakeOpenFile("/tmp/x.portfolio", "x", client)))
            {
                @Override
                public void requestModelWriteApproval(WriteConfirmation request)
                {
                    if (writeRequests() == 0)
                        security.setNote("edited by the user");
                    super.requestModelWriteApproval(request);
                }
            };

            var router = ApiRoutes.create(registry, host,
                            new PairingService(new ClientStore(Path.of("target", "unused-client-store")), host));
            var uuid = registry.byPath("/tmp/x.portfolio").orElseThrow().uuid();
            var match = router.match("PATCH", "/v1/files/" + uuid + "/instruments/" + security.getUUID());
            var request = new Request("PATCH", "irrelevant", match.pathParams(),
                            "{\"name\":\"New\",\"note\":\"old\"}".getBytes(StandardCharsets.UTF_8));

            var refused = Assert.assertThrows(ApiException.class, () -> match.handler().handle(request));
            assertThat(refused.getStatus(), is(423));
            assertThat(refused.getType(), is("write-outdated"));
            assertThat(host.lastWriteRequest().getDetails(), is(List.of(ApprovalDetail.fieldChange("name", "ACME", "New"))));
            assertThat(security.getName(), is("ACME"));
            assertThat(security.getNote(), is("edited by the user"));

            // asked again, the prompt shows both
            match.handler().handle(request);
            assertThat(host.lastWriteRequest().getDetails().size(), is(2));
            assertThat(security.getNote(), is("old"));
        }
        finally
        {
            node.removeNode();
        }
    }

    /**
     * The prompt is asked only about a change that could be carried out: the fields
     * are read - and rejected - before anybody is interrupted. A user who is asked
     * to approve a patch that fails afterwards has learned that approving teaches
     * nothing, which is exactly the habit this prompt is meant to keep.
     */
    @Test
    public void testDescribeRefusesAnUnknownFieldBeforeThePrompt()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setName("ACME");

        try
        {
            SecuritiesHandler.describe(client, security.getUUID(), json("{\"konnomen\":\"x\"}"), "x");
            Assert.fail("a patch naming a field it cannot write was accepted for the prompt");
        }
        catch (ApiException e)
        {
            assertThat(e.getStatus(), is(422));
            assertThat(e.getErrors().get(0).field(), is("konnomen"));
            assertThat(e.getErrors().get(0).code(), is("unknown-field"));
        }

        assertThat("the instrument was not touched", security.getNote(), is(nullValue()));
    }

    /** an instrument the file does not have is turned away before anybody is asked */
    @Test
    public void testDescribeRefusesAnInstrumentNobodyHas()
    {
        var client = new Client();

        try
        {
            SecuritiesHandler.describe(client, UUID.randomUUID().toString(), json("{\"note\":\"x\"}"), "x");
            Assert.fail("an unknown instrument was accepted for the prompt");
        }
        catch (ApiException e)
        {
            assertThat(e.getStatus(), is(404));
        }
    }

    @Test
    public void testDescribeOfAGoodPatchNamesTheInstrumentAndItsFields()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setName("ACME");

        var facts = SecuritiesHandler.describe(client, security.getUUID(), json("{\"note\":\"anders\"}"), "datei");

        assertThat(facts.fileLabel(), is("datei"));
        assertThat(facts.subjectType(), is("instrument"));
        assertThat(facts.subjectName(), is("ACME \u00B7 DE0001"));
        assertThat(facts.details(), is(List.of(ApprovalDetail.fieldChange("note", null, "anders"))));
        // the operation is the key a session grant is remembered under, and the
        // describer is not the one who decides it
        assertThat(facts.operation(), is(nullValue()));
    }

    /** a lenient reader would keep the second name, and turn bytes that are no UTF-8 into text nobody sent */
    @Test
    public void testABodyIsReadStrictly() throws Exception
    {
        var node = InstanceScope.INSTANCE.getNode("rest-test-" + UUID.randomUUID());
        try
        {
            var client = new Client();
            var security = new SecurityBuilder().addTo(client);
            security.setName("ACME");
            var registry = new FileAccessRegistry(node);
            registry.setEnabled("/tmp/strict.portfolio", true);
            registry.setAlias("/tmp/strict.portfolio", "strict");
            var host = new FakeHost(List.of(new FakeHost.FakeOpenFile("/tmp/strict.portfolio", "strict", client)));
            var router = ApiRoutes.create(registry, host, new PairingService(
                            new ClientStore(java.nio.file.Path.of("target", "unused-client-store")), host));
            var path = "/v1/files/strict/instruments/" + security.getUUID();

            for (var body : new byte[][] { "{\"name\":\"A\",\"name\":\"B\"}".getBytes(StandardCharsets.UTF_8),
                            "{name:\"A\"}".getBytes(StandardCharsets.UTF_8),
                            "{\"name\":\"M\u00fcller\"}".getBytes(StandardCharsets.ISO_8859_1) })
            {
                var match = router.match("PATCH", path);
                var request = new Request("PATCH", path, match.pathParams(), body);
                assertThat(org.junit.Assert.assertThrows(ApiException.class, () -> match.handler().handle(request))
                                .getStatus(), is(400));
            }
            assertThat(security.getName(), is("ACME"));
        }
        finally
        {
            node.removeNode();
        }
    }

    @Test
    public void testTheQuoteFeedIsReadAndSet()
    {
        var client = new Client();
        var security = new name.abuchen.portfolio.junit.SecurityBuilder().addTo(client);
        security.setFeed("MANUAL");

        var patched = SecuritiesHandler.patch(client, security.getUUID(),
                        JsonParser.parseString("{\"quoteFeed\":\"YAHOO\",\"latestQuoteFeed\":\"YAHOO\"}").getAsJsonObject());
        assertThat(patched.entity().getAsJsonObject().get("quoteFeed").getAsString(), is("YAHOO"));
        assertThat(security.getLatestFeed(), is("YAHOO"));

        SecuritiesHandler.patch(client, security.getUUID(),
                        JsonParser.parseString("{\"latestQuoteFeed\":null}").getAsJsonObject());
        assertThat(security.getLatestFeed() == null, is(true));
    }

    /** an address would let a client have the application call any host */
    @Test
    public void testAFeedThatNeedsAnAddressIsLeftToTheUser()
    {
        var client = new Client();
        var security = new name.abuchen.portfolio.junit.SecurityBuilder().addTo(client);

        for (var refused : new String[] { "{\"quoteFeed\":\"GENERIC-JSON\"}", "{\"quoteFeed\":\"NO-SUCH-FEED\"}",
                        "{\"quoteFeed\":null}", "{\"latestQuoteFeed\":\"YAHOO-ADJUSTEDCLOSE\"}",
                        "{\"quoteFeedUrl\":\"http://192.168.0.1/\"}" })
        {
            var body = JsonParser.parseString(refused).getAsJsonObject();
            var e = org.junit.Assert.assertThrows(ApiException.class,
                            () -> SecuritiesHandler.patch(client, security.getUUID(), body));
            assertThat(refused, e.getErrors().size(), is(1));
        }

        security.setFeedURL("https://example.com/quotes.json?key=secret");
        SecuritiesHandler.patch(client, security.getUUID(),
                        JsonParser.parseString("{\"quoteFeed\":\"GENERIC-JSON\"}").getAsJsonObject());
        assertThat(security.getFeed(), is("GENERIC-JSON"));
        assertThat(SecuritiesHandler.get(client, security.getUUID()).toString().contains("secret"), is(false));
    }

    /**
     * The prompt shows what each field becomes, next to what it was: a list of
     * field names alone would have the user approve values they never saw. A
     * field that keeps its value is left out.
     */
    @Test
    public void testThePromptShowsTheValuesThePatchSets()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setName("ACME");
        security.setTickerSymbol("ACM");

        var body = JsonParser.parseString("{\"note\":\"anders\",\"tickerSymbol\":\"ACM\",\"wkn\":\"A0B1C2\"}")
                        .getAsJsonObject();
        var facts = SecuritiesHandler.describe(client, security.getUUID(), body, "x");

        assertThat(facts.details(),
                        is(List.of(ApprovalDetail.fieldChange("note", null, "anders"),
                                        ApprovalDetail.fieldChange("wkn", null, "A0B1C2"))));
        assertThat(facts.subjectName(), is("ACME \u00B7 DE0001"));
    }

    @Test
    public void testThePromptTellsInstrumentsOfOneNameApart()
    {
        var client = new Client();
        var one = new SecurityBuilder().addTo(client);
        one.setName("ACME");
        one.setIsin("DE0007164600");
        var two = new SecurityBuilder().addTo(client);
        two.setName("ACME");
        two.setIsin(null);
        two.setTickerSymbol(null);
        var three = new SecurityBuilder().addTo(client);
        three.setName("ACME");
        three.setIsin("");
        three.setTickerSymbol(null);

        assertThat(ApprovalDetail.vehicle(client, one), is("ACME \u00B7 DE0007164600"));
        assertThat(ApprovalDetail.vehicle(client, two), is("ACME \u00B7 " + two.getUUID()));

        // told apart by what the prompt does not show: an invisible character, and the end of a long name
        two.setName("AC\u200BME");
        assertThat(ApprovalDetail.vehicle(client, two), is("ACME \u00B7 " + two.getUUID()));
        two.setName("x".repeat(300) + "1");
        three.setName("x".repeat(300) + "2");
        assertThat(ApprovalDetail.vehicle(client, two).endsWith(two.getUUID()), is(true));

        // a long name does not push out what tells it apart
        one.setName("x".repeat(400));
        assertThat(ApprovalDetail.vehicle(client, one).endsWith("\u2026 \u00B7 DE0007164600"), is(true));
    }

    @Test
    public void testALongOldValueDoesNotHideTheNewOne()
    {
        var shown = ApprovalDetail.fieldChange("note", "x".repeat(5000), "new");
        assertThat(shown.value(), is("new"));
        assertThat(shown.previous().length(), is(500));

        var tail = ApprovalDetail.fieldChange("note", "x".repeat(600) + "old", "x".repeat(600) + "new");
        assertThat(tail.previous().endsWith("old"), is(true));
        assertThat(tail.value().endsWith("new"), is(true));
    }

    @Test
    public void testALongNoteDoesNotHideTheFieldAfterIt()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        var body = JsonParser.parseString("{\"note\":\"" + "x".repeat(5000) + "\",\"wkn\":\"A0B1C2\"}").getAsJsonObject();

        var host = new FakeHost(List.of());
        new WriteApprovals(host).await(SecuritiesHandler.describe(client, security.getUUID(), body, "x"));

        var shown = host.lastWriteRequest().getDetails();
        assertThat(shown.size(), is(2));
        assertThat(shown.get(0).value().length(), is(WriteApprovals.MAX_VALUE_LENGTH));
        assertThat(shown.get(1), is(ApprovalDetail.fieldChange("wkn", null, "A0B1C2")));
    }
}
