package name.abuchen.portfolio.rest.internal;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.is;

import java.util.List;

import org.junit.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.junit.TaxonomyBuilder;
import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Taxonomy;
import name.abuchen.portfolio.rest.spi.WriteDetail.Kind;

/**
 * Changing one class: its target weight, where zero and more than a whole are
 * fine and a negative is not, its name and its place in the tree. As everywhere
 * in this API, a request that changed nothing must not leave the file waiting to
 * be saved.
 */
@SuppressWarnings("nls")
public class TaxonomyClassHandlerTest
{
    private static final double EPS = 1e-9;

    /** counts what the model reports, because that is what makes the change visible */
    private static int[] watch(Client client)
    {
        var dirty = new int[1];
        client.addPropertyChangeListener(e -> {
            if ("dirty".equals(e.getPropertyName()))
                dirty[0]++;
        });
        return dirty;
    }

    /** the file's asset tree: equity with a growth class below it, and bonds */
    private static Taxonomy assetClasses(Client client)
    {
        return new TaxonomyBuilder() //
                        .addClassification("equity") //
                        .addClassification("bonds") //
                        .addClassification("equity", "growth") //
                        .addTo(client);
    }

    private static String classId(Taxonomy taxonomy, String name)
    {
        return classification(taxonomy, name).getId();
    }

    private static Classification classification(Taxonomy taxonomy, String name)
    {
        return taxonomy.getAllClassifications().stream() //
                        .filter(c -> c.getName().equals(name)) //
                        .findFirst().orElseThrow();
    }

    @Test
    public void aTargetWeightTravelsAsTheFractionTheReadGivesBack()
    {
        var client = new Client();
        var assets = assetClasses(client);
        var growth = assets.getClassificationById(classId(assets, "growth"));
        var dirty = watch(client);

        var json = TaxonomyClassHandler.patch(client, assets.getId(), classId(assets, "growth"),
                        weight(new JsonPrimitive(0.6)));

        assertThat(json.get("changed").getAsBoolean(), is(true));
        assertThat(json.get("targetWeight").getAsDouble(), is(closeTo(0.6, EPS)));
        // the model's own scale, and what the read side turned it into
        assertThat(growth.getWeight(), is((int) Math.round(0.6 * Classification.ONE_HUNDRED_PERCENT)));
        assertThat(dirty[0], is(1));
    }

    @Test
    public void theWeightBeforeTravelsAlongSoACallerCanSayWhatItChanged()
    {
        var client = new Client();
        var assets = assetClasses(client);
        var bonds = assets.getClassificationById(classId(assets, "bonds"));
        bonds.setWeight(Classification.ONE_HUNDRED_PERCENT);

        var json = TaxonomyClassHandler.patch(client, assets.getId(), classId(assets, "bonds"),
                        weight(new JsonPrimitive(0.25)));

        assertThat(json.get("previousTargetWeight").getAsDouble(), is(closeTo(1.0, EPS)));
        assertThat(json.get("targetWeight").getAsDouble(), is(closeTo(0.25, EPS)));
    }

    @Test
    public void theSameWeightTwiceChangesNothingAndStaysUnaskedToBeSaved()
    {
        var client = new Client();
        var assets = assetClasses(client);
        var first = TaxonomyClassHandler.patch(client, assets.getId(), classId(assets, "equity"),
                        weight(new JsonPrimitive(0.5)));
        var dirty = watch(client);

        var second = TaxonomyClassHandler.patch(client, assets.getId(), classId(assets, "equity"),
                        weight(new JsonPrimitive(0.5)));

        assertThat(first.get("changed").getAsBoolean(), is(true));
        assertThat(second.get("changed").getAsBoolean(), is(false));
        assertThat(second.get("targetWeight").getAsDouble(), is(closeTo(0.5, EPS)));
        assertThat(dirty[0], is(0));
    }

    @Test
    public void zeroIsAGenuineAnswerAndMoreThanAWholeIsStoredAsGiven()
    {
        var client = new Client();
        var assets = assetClasses(client);
        var id = classId(assets, "bonds");

        var nothing = TaxonomyClassHandler.patch(client, assets.getId(), id, weight(new JsonPrimitive(0d)));
        var satellite = TaxonomyClassHandler.patch(client, assets.getId(), id, weight(new JsonPrimitive(1.5)));

        assertThat(nothing.get("changed").getAsBoolean(), is(true));
        assertThat(nothing.get("targetWeight").getAsDouble(), is(closeTo(0d, EPS)));
        // the classes of one tree need not add up to a hundred percent - the
        // application stores what its dialog was given, and so does this
        assertThat(satellite.get("targetWeight").getAsDouble(), is(closeTo(1.5, EPS)));
    }

    @Test
    public void aNegativeWeightIsRefusedBecauseOnlyTheOldDialogAcceptedOne()
    {
        var client = new Client();
        var assets = assetClasses(client);

        var refusal = capture(() -> TaxonomyClassHandler.patch(client, assets.getId(), classId(assets, "bonds"),
                        weight(new JsonPrimitive(-0.1))));

        assertThat(refusal.getStatus(), is(400));
        assertThat(refusal.getErrors().get(0).field(), is("targetWeight"));
        assertThat(refusal.getErrors().get(0).code(), is("out-of-range"));
    }

    /**
     * The model keeps the weight in an int. A fraction past what it holds is
     * refused, not wrapped around into the negative weight refused above - the
     * class keeps the weight it had.
     */
    @Test
    public void aWeightTooLargeForTheModelIsRefusedRatherThanWrapped()
    {
        var client = new Client();
        var assets = assetClasses(client);
        var bonds = classification(assets, "bonds");
        var before = bonds.getWeight();

        for (var tooLarge : new double[] { 214749, 1e8, 1e18 })
        {
            var refusal = capture(() -> TaxonomyClassHandler.patch(client, assets.getId(), bonds.getId(),
                            weight(new JsonPrimitive(tooLarge))));

            assertThat(refusal.getStatus(), is(400));
            assertThat(refusal.getErrors().get(0).code(), is("out-of-range"));
        }
        assertThat(bonds.getWeight(), is(before));

        // the largest weight the model holds is still stored as given
        TaxonomyClassHandler.patch(client, assets.getId(), bonds.getId(), weight(new JsonPrimitive(214748)));
        assertThat(bonds.getWeight(), is(2147480000));
    }

    @Test
    public void aWeightThatIsNotANumberIsRefusedNamingItsField()
    {
        var client = new Client();
        var assets = assetClasses(client);

        var absent = capture(() -> TaxonomyClassHandler.patch(client, assets.getId(), classId(assets, "bonds"),
                        new JsonObject()));
        var text = capture(() -> TaxonomyClassHandler.patch(client, assets.getId(), classId(assets, "bonds"),
                        weight(new JsonPrimitive("sixty percent"))));
        var nul = capture(() -> TaxonomyClassHandler.patch(client, assets.getId(), classId(assets, "bonds"),
                        weight(JsonNull.INSTANCE)));

        assertThat(absent.getStatus(), is(400));
        assertThat(absent.getErrors().get(0).code(), is("required"));
        assertThat(text.getErrors().get(0).code(), is("invalid-type"));
        assertThat(nul.getErrors().get(0).code(), is("required"));
    }

    @Test
    public void aClassOrATreeTheFileDoesNotHaveIsRefusedBeforeAnyoneIsAsked()
    {
        var client = new Client();
        var assets = assetClasses(client);

        var noTree = capture(() -> TaxonomyClassHandler.describe(client, "no-such-tree", classId(assets, "bonds"),
                        weight(new JsonPrimitive(0.5)), "f"));
        var noClass = capture(() -> TaxonomyClassHandler.describe(client, assets.getId(), "no-such-class",
                        weight(new JsonPrimitive(0.5)), "f"));

        assertThat(noTree.getStatus(), is(400));
        assertThat(noClass.getStatus(), is(400));
    }

    @Test
    public void thePromptNamesTheClassAndTheTreeItBelongsTo()
    {
        var client = new Client();
        var assets = assetClasses(client);

        var facts = TaxonomyClassHandler.describe(client, assets.getId(), classId(assets, "growth"),
                        weight(new JsonPrimitive(0.3)), "My File");

        assertThat(facts.subjectType(), is("classification"));
        assertThat(facts.subjectName(), is("equity / growth"));
        assertThat(facts.targetName(), is(assets.getName()));
        assertThat(facts.fileLabel(), is("My File"));
        // the number the user approves, beside the one it replaces
        assertThat(facts.details(), is(List.of(ApprovalDetail.fieldChange("targetWeight",
                        ApprovalDetail.weight(classification(assets, "growth").getWeight()),
                        ApprovalDetail.weight(3000)))));
    }

    @Test
    public void thePathOfAClassIsNeverShownWithoutItsOwnName()
    {
        var assets = assetClasses(new Client());
        var growth = classification(assets, "growth");
        assertThat(ApprovalDetail.path(assets, growth), is("equity / growth"));

        // a name that looks like a path
        var bonds = classification(assets, "bonds");
        bonds.setName("equity / growth");
        assertThat(ApprovalDetail.path(assets, growth), is("equity / growth \u00B7 " + growth.getId()));
        assertThat(ApprovalDetail.path(assets, bonds), is("equity / growth \u00B7 " + bonds.getId()));

        growth.getParent().setName("x".repeat(500));
        growth.setName("y".repeat(90) + "end");
        var path = ApprovalDetail.path(assets, growth);
        assertThat(path.startsWith("\u2026"), is(true));
        assertThat(path.endsWith("yend"), is(true));
        assertThat(path.length(), is(150));
    }

    @Test
    public void aClassIsRenamedAndMovedBehindItsNewSiblings()
    {
        var client = new Client();
        var assets = assetClasses(client);
        var growth = classification(assets, "growth");
        var body = new JsonObject();
        body.addProperty("name", "Growth stocks");
        body.addProperty("parent", assets.getRoot().getId());

        var facts = TaxonomyClassHandler.describe(client, assets.getId(), growth.getId(), body, "f");
        assertThat(facts.details(), is(List.of(
                        ApprovalDetail.fieldChange("name", "growth", "Growth stocks"),
                        ApprovalDetail.fieldChange("parent", "equity", assets.getRoot().getName()))));

        var weight = growth.getWeight();
        var json = TaxonomyClassHandler.patch(client, assets.getId(), growth.getId(), body);

        assertThat(json.get("changed").getAsBoolean(), is(true));
        assertThat(json.getAsJsonObject("class").get("parent").getAsString(), is(assets.getRoot().getId()));
        assertThat(growth.getName(), is("Growth stocks"));
        assertThat(growth.getParent(), is(assets.getRoot()));
        assertThat(classification(assets, "equity").getChildren().isEmpty(), is(true));
        assertThat(assets.getRoot().getChildren().stream().allMatch(c -> c == growth || c.getRank() < growth.getRank()),
                        is(true));
        // a field left out is a field left alone
        assertThat(growth.getWeight(), is(weight));

        assertThat(TaxonomyClassHandler.patch(client, assets.getId(), growth.getId(), body).get("changed")
                        .getAsBoolean(), is(false));
    }

    /** the application sorts the classes and the vehicles of a class by one rank */
    @Test
    public void aMovedClassLandsBehindTheVehiclesToo()
    {
        var client = new Client();
        var assets = assetClasses(client);
        var growth = classification(assets, "growth");
        var bonds = classification(assets, "bonds");
        var held = new Classification.Assignment(new SecurityBuilder().addTo(client));
        held.setRank(4);
        bonds.addAssignment(held);

        var body = new JsonObject();
        body.addProperty("parent", bonds.getId());
        TaxonomyClassHandler.patch(client, assets.getId(), growth.getId(), body);

        assertThat(growth.getRank(), is(5));
    }

    @Test
    public void aMoveBelowItselfAndANameThatIsTakenAreRefused()
    {
        var client = new Client();
        var assets = assetClasses(client);
        var equity = classId(assets, "equity");

        var below = new JsonObject();
        below.addProperty("parent", classId(assets, "growth"));
        assertThat(capture(() -> TaxonomyClassHandler.patch(client, assets.getId(), equity, below)).getErrors().get(0)
                        .field(), is("parent"));

        var taken = new JsonObject();
        taken.addProperty("name", "bonds");
        assertThat(capture(() -> TaxonomyClassHandler.patch(client, assets.getId(), equity, taken)).getType(),
                        is("name-taken"));

        var typo = new JsonObject();
        typo.addProperty("colour", "red");
        assertThat(capture(() -> TaxonomyClassHandler.patch(client, assets.getId(), equity, typo)).getErrors().get(0)
                        .code(), is("unknown-field"));
    }

    @Test
    public void aDeletedClassTakesTheClassesBelowAndLeavesTheVehicles()
    {
        var client = new Client();
        var assets = assetClasses(client);
        var security = new SecurityBuilder().addTo(client);
        security.setName("ACME");
        classification(assets, "growth").addAssignment(new Classification.Assignment(security));
        var equity = classId(assets, "equity");

        assertThat(TaxonomyClassHandler.describeDeletion(client, assets.getId(), equity, "f").details(),
                        is(List.of(ApprovalDetail.item(Kind.DELETED_CLASS, "equity / growth"))));

        var removed = TaxonomyClassHandler.delete(client, assets.getId(), equity);

        assertThat(removed.get("classesBelow").getAsInt(), is(1));
        assertThat(removed.get("vehiclesUnassigned").getAsInt(), is(1));
        assertThat(assets.getAllClassifications().stream().noneMatch(c -> "growth".equals(c.getName())), is(true));
        assertThat(client.getSecurities().contains(security), is(true));

        assertThat(capture(() -> TaxonomyClassHandler.delete(client, assets.getId(), assets.getRoot().getId()))
                        .getErrors().get(0).field(), is("class"));
    }

    private static JsonObject weight(JsonElement value)
    {
        var body = new JsonObject();
        body.add("targetWeight", value);
        return body;
    }

    private static ApiException capture(Runnable call)
    {
        try
        {
            call.run();
        }
        catch (ApiException e)
        {
            return e;
        }
        throw new AssertionError("expected a refusal, but the call went through");
    }
}
