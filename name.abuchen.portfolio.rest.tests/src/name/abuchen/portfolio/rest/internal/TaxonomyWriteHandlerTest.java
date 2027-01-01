package name.abuchen.portfolio.rest.internal;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertThrows;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.Before;
import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Taxonomy;
import name.abuchen.portfolio.rest.spi.WriteDetail;
import name.abuchen.portfolio.rest.spi.WriteDetail.Kind;

@SuppressWarnings("nls")
public class TaxonomyWriteHandlerTest
{
    private static final String REGIONS = """
                    {"name": "Exported", "categories": [
                        {"name": "Europe", "key": "EU", "children": [{"name": "Germany", "key": "DE"}]},
                        {"name": "America", "key": "US"}],
                     "instruments": [
                        {"identifiers": {"isin": "DE0007164600"}, "categories": [
                            {"key": "DE", "weight": 60}, {"path": ["America"], "weight": 40}]},
                        {"identifiers": {"name": "Not In The File"}, "categories": [{"key": "US", "weight": 100}]}]}
                    """;

    private Client client;
    private Security security;

    @Before
    public void setUp()
    {
        client = new Client();
        security = new SecurityBuilder().addTo(client);
        security.setName("SAP");
        security.setIsin("DE0007164600");
    }

    @Test
    public void testATaxonomyIsCreatedWithItsContentInOneStep()
    {
        var body = body(REGIONS);
        body.addProperty("name", "Regions");

        // describing does not touch the file
        var facts = TaxonomyWriteHandler.describeCreate(client, body, "f");
        assertThat(facts.subjectName(), is("Regions"));
        assertThat(client.getTaxonomies().isEmpty(), is(true));

        var answer = TaxonomyWriteHandler.create(client, body);

        var regions = client.getTaxonomies().get(0);
        assertThat(regions.getName(), is("Regions"));
        assertThat(regions.getRoot().getName(), is("Regions"));
        assertThat(answer.getAsJsonObject("taxonomy").get("classCount").getAsInt(), is(4));
        assertThat(answer.get("notImportedCount").getAsInt(), is(1));
        assertThat(answer.getAsJsonArray("notImported").get(0).getAsString().contains("Not In The File"), is(true));

        var germany = named(regions, "Germany");
        assertThat(germany.getParent().getName(), is("Europe"));
        assertThat(germany.getAssignments().get(0).getInvestmentVehicle(), is(security));
        assertThat(germany.getAssignments().get(0).getWeight(), is(60 * Classification.ONE_HUNDRED_PERCENT / 100));
    }

    @Test
    public void testAnEmptyTaxonomyAndATakenName()
    {
        var body = new JsonObject();
        body.addProperty("name", "Regions");
        TaxonomyWriteHandler.create(client, body);

        assertThat(client.getTaxonomies().get(0).getAllClassifications().size(), is(1));
        assertThat(assertThrows(ApiException.class, () -> TaxonomyWriteHandler.describeCreate(client, body, "f"))
                        .getType(), is("name-taken"));
    }

    @Test
    public void testImportingTwiceChangesNothingTheSecondTime()
    {
        var body = body(REGIONS);
        body.addProperty("name", "Exported");
        TaxonomyWriteHandler.create(client, body);
        var id = client.getTaxonomies().get(0).getId();

        var again = TaxonomyWriteHandler.importInto(client, id, body(REGIONS));
        assertThat(again.get("changed").getAsBoolean(), is(false));

        var fewer = body("{\"name\": \"Exported\", \"categories\": [{\"name\": \"America\", \"key\": \"US\"}]}");
        assertThat(TaxonomyWriteHandler.importInto(client, id, fewer).get("changed").getAsBoolean(), is(false));

        fewer.addProperty("removeAbsent", true);
        assertThat(TaxonomyWriteHandler.importInto(client, id, fewer).get("changed").getAsBoolean(), is(true));
        assertThat(client.getTaxonomies().get(0).getAllClassifications().size(), is(2));
    }

    /** the first category is valid: it must not be left behind by the one that is not */
    @Test
    public void testAnInvalidDocumentChangesNothing()
    {
        var body = new JsonObject();
        body.addProperty("name", "Regions");
        TaxonomyWriteHandler.create(client, body);
        var id = client.getTaxonomies().get(0).getId();

        var invalid = body("{\"categories\": [{\"name\": \"Europe\"}, {\"name\": 5}]}");
        var refusal = assertThrows(ApiException.class, () -> TaxonomyWriteHandler.importInto(client, id, invalid));

        assertThat(refusal.getErrors().get(0).field(), is("content"));
        assertThat(refusal.getErrors().get(0).message().contains("java."), is(false));
        assertThat(client.getTaxonomies().get(0).getAllClassifications().size(), is(1));
    }

    /** the importer would fail on these with an error that says nothing */
    @Test
    public void testAnEntryThatIsNoObjectIsNamed()
    {
        for (var content : new String[] { "{\"categories\": [null]}",
                        "{\"categories\": [{\"name\": \"A\", \"children\": [null]}]}", "{\"instruments\": [7]}",
                        "{\"instruments\": [{\"categories\": [null]}]}" })
        {
            var body = body(content);
            body.addProperty("name", "Regions");
            var error = assertThrows(ApiException.class, () -> TaxonomyWriteHandler.describeCreate(client, body, "f"))
                            .getErrors().get(0);
            assertThat(error.field(), is("content"));
            assertThat(error.message(), error.message().contains("must be a JSON object"), is(true));
        }
    }

    @Test
    public void testTheNumberOfClassesOfOneImportIsBounded()
    {
        var limit = TaxonomyWriteHandler.MAX_CLASSES;
        assertThat(TaxonomyWriteHandler.describeCreate(client, manyClasses(limit), "f").details().size(),
                        is(limit));

        var refusal = assertThrows(ApiException.class,
                        () -> TaxonomyWriteHandler.describeCreate(client, manyClasses(limit + 1), "f"));
        assertThat(refusal.getErrors().get(0).message().contains(String.valueOf(limit)), is(true));
    }

    /** one class with all others below it, so that children count as well */
    private static JsonObject manyClasses(int count)
    {
        var children = IntStream.range(1, count).mapToObj(ii -> "{\"name\": \"c" + ii + "\"}")
                        .collect(Collectors.joining(","));
        var body = body("{\"categories\": [{\"name\": \"top\", \"children\": [" + children + "]}]}");
        body.addProperty("name", "Many");
        return body;
    }

    @Test
    public void testThePromptSaysThatTheTaxonomyIsRenamed()
    {
        var body = new JsonObject();
        body.addProperty("name", "Regions");
        TaxonomyWriteHandler.create(client, body);
        var id = client.getTaxonomies().get(0).getId();

        var facts = TaxonomyWriteHandler.describeImport(client, id, body(REGIONS), "f");
        assertThat(facts.subjectName(), is("Regions"));
        assertThat(facts.details().get(0), is(ApprovalDetail.fieldChange("name", "Regions", "Exported")));
        assertThat(client.getTaxonomies().get(0).getName(), is("Regions"));

        var keeping = body(REGIONS);
        keeping.addProperty("keepNames", true);
        assertThat(TaxonomyWriteHandler.describeImport(client, id, keeping, "f").details().get(0), 
                        is(ApprovalDetail.item(Kind.CREATED_CLASS, "Europe")));
    }

    @Test
    public void testThePromptSaysThatTheColorOfTheTaxonomyChanges()
    {
        var body = new JsonObject();
        body.addProperty("name", "Regions");
        TaxonomyWriteHandler.create(client, body);
        var taxonomy = client.getTaxonomies().get(0);
        taxonomy.getRoot().setColor("#111111");

        assertThat(TaxonomyWriteHandler.describeImport(client, taxonomy.getId(), body("{\"color\": \"#123456\"}"), "f")
                        .details(), is(List.of(ApprovalDetail.item(Kind.EDITED_CLASS, "Regions"))));
        assertThat(TaxonomyWriteHandler.describeImport(client, taxonomy.getId(), body("{\"color\": \"#111111\"}"), "f")
                        .details().isEmpty(), is(true));
    }

    @Test
    public void testThePromptNamesTheClassesAnImportRemoves()
    {
        var create = body("{\"categories\": [{\"name\": \"Kept\"},"
                        + "{\"name\": \"Gone\", \"children\": [{\"name\": \"Below\"}]}]}");
        create.addProperty("name", "Regions");
        TaxonomyWriteHandler.create(client, create);
        var id = client.getTaxonomies().get(0).getId();

        var body = body("{\"categories\": [{\"name\": \"Kept\"}]}");
        body.addProperty("removeAbsent", true);
        var removing = TaxonomyWriteHandler.describeImport(client, id, body, "f").details();
        assertThat(removing, is(List.of(ApprovalDetail.item(Kind.DELETED_CLASS, "Gone"),
                        ApprovalDetail.item(Kind.DELETED_CLASS, "Gone / Below"))));

        body.addProperty("removeAbsent", false);
        assertThat(TaxonomyWriteHandler.describeImport(client, id, body, "f").details().isEmpty(), is(true));
    }

    @Test
    public void testThePromptNamesEverythingAnImportChanges()
    {
        var label = ApprovalDetail.vehicle(client, client.getSecurities().get(0));
        var create = body("{\"categories\": [{\"name\": \"A\", \"key\": \"a\"}, {\"name\": \"B\", \"key\": \"b\"}],"
                        + "\"instruments\": [{\"identifiers\": {\"isin\": \"DE0007164600\"}, \"categories\": ["
                        + "{\"key\": \"a\", \"weight\": 40}, {\"key\": \"b\", \"weight\": 60}]}]}");
        create.addProperty("name", "Regions");
        assertThat(TaxonomyWriteHandler.describeCreate(client, create, "f").details(),
                        is(List.of(ApprovalDetail.item(Kind.CREATED_CLASS, "A"),
                                        ApprovalDetail.item(Kind.CREATED_CLASS, "B"),
                                        ApprovalDetail.assignment(Kind.CREATED_ASSIGNMENT, label, "A", 4000, null),
                                        ApprovalDetail.assignment(Kind.CREATED_ASSIGNMENT, label, "B", 6000, null))));
        TaxonomyWriteHandler.create(client, create);
        var id = client.getTaxonomies().get(0).getId();

        var body = body("{\"categories\": [{\"name\": \"A2\", \"key\": \"a\"},"
                        + "{\"name\": \"B\", \"key\": \"b\", \"description\": \"new\", \"children\": [{\"name\": \"C\"}]}],"
                        + "\"instruments\": [{\"identifiers\": {\"isin\": \"DE0007164600\"}, \"categories\": ["
                        + "{\"key\": \"a\", \"weight\": 50}]}]}");
        assertThat(TaxonomyWriteHandler.describeImport(client, id, body, "f").details(),
                        is(List.of(ApprovalDetail.assignment(Kind.DELETED_ASSIGNMENT, label, "B", null, 6000),
                                        new WriteDetail(Kind.MOVED_CLASS, "A2", null, null, "A"),
                                        ApprovalDetail.item(Kind.EDITED_CLASS, "B"),
                                        ApprovalDetail.assignment(Kind.CHANGED_ASSIGNMENT, label, "A2", 5000, 4000),
                                        ApprovalDetail.item(Kind.CREATED_CLASS, "B / C"))));
    }

    private static JsonObject body(String content)
    {
        var body = new JsonObject();
        body.add("content", JsonParser.parseString(content));
        return body;
    }

    private static Classification named(Taxonomy taxonomy, String name)
    {
        return taxonomy.getAllClassifications().stream().filter(c -> name.equals(c.getName())).findFirst()
                        .orElseThrow();
    }
}
