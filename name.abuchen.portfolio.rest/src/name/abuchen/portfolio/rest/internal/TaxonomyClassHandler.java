package name.abuchen.portfolio.rest.internal;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.InvestmentVehicle;
import name.abuchen.portfolio.model.Taxonomy;
import name.abuchen.portfolio.rest.WriteApprovals;
import name.abuchen.portfolio.rest.spi.WriteDetail.Kind;

/**
 * Changes one class of a taxonomy: its target weight, its name and its place in
 * the tree. A PATCH, as a field left out is a field left alone.
 */
public final class TaxonomyClassHandler
{
    private TaxonomyClassHandler()
    {
    }

    private static final Set<String> FIELDS = Set.of("targetWeight", "name", "parent"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

    /** everything one PATCH asks for, valid; a field left out carries the value the class has */
    private record Patch(Taxonomy taxonomy, Classification classification, int weight, String name,
                    Classification parent)
    {
        boolean reweighs()
        {
            return classification.getWeight() != weight;
        }

        boolean renames()
        {
            return !name.equals(classification.getName());
        }

        boolean moves()
        {
            return parent != classification.getParent();
        }
    }

    /**
     * What the prompt will be about, with every refusal settled before anybody
     * is asked: a user is never offered a change that could not have been made.
     */
    public static WriteApprovals.Facts describe(Client client, String taxonomyParam, String classParam, JsonObject body,
                    String fileLabel)
    {
        var patch = validatePatch(client, taxonomyParam, classParam, body);
        var classification = patch.classification();

        // a class says nothing about its tree, so that one is the target
        return new WriteApprovals.Facts(null, fileLabel, "classification", //$NON-NLS-1$
                        ApprovalDetail.path(patch.taxonomy(), classification), patch.taxonomy().getName(),
                        ApprovalDetail.of(
                                        patch.renames() ? ApprovalDetail.fieldChange("name", //$NON-NLS-1$
                                                        classification.getName(), patch.name()) : null,
                                        patch.moves() ? ApprovalDetail.fieldChange("parent", //$NON-NLS-1$
                                                        ApprovalDetail.path(patch.taxonomy(), classification.getParent()),
                                                        ApprovalDetail.path(patch.taxonomy(), patch.parent()))
                                                        : null,
                                        patch.reweighs() || !(patch.renames() || patch.moves())
                                                        ? ApprovalDetail.fieldChange("targetWeight", //$NON-NLS-1$
                                                                        ApprovalDetail.weight(classification.getWeight()),
                                                                        ApprovalDetail.weight(patch.weight()))
                                                        : null));
    }

    /**
     * Applies what differs. Sending the same patch again changes nothing and
     * does not leave the file waiting to be saved.
     */
    public static JsonObject patch(Client client, String taxonomyParam, String classParam, JsonObject body)
    {
        var patch = validatePatch(client, taxonomyParam, classParam, body);
        var classification = patch.classification();
        var before = classification.getWeight();
        var changed = patch.reweighs() || patch.renames() || patch.moves();

        if (patch.reweighs())
            classification.setWeight(patch.weight());
        if (patch.renames())
            classification.setName(patch.name());
        if (patch.moves())
        {
            var rank = TaxonomyAssignmentHandler.nextRank(patch.parent());
            classification.getParent().getChildren().remove(classification);
            patch.parent().addChild(classification);
            classification.setParent(patch.parent());
            classification.setRank(rank);
        }
        if (changed)
            client.markDirty();

        var json = new JsonObject();
        json.add("taxonomy", treeJson(patch.taxonomy())); //$NON-NLS-1$
        json.add("class", classJson(classification)); //$NON-NLS-1$
        json.add("previousTargetWeight", TaxonomiesHandler.ratio(before)); //$NON-NLS-1$
        json.add("targetWeight", TaxonomiesHandler.ratio(classification.getWeight())); //$NON-NLS-1$
        json.addProperty("changed", changed); //$NON-NLS-1$
        return json;
    }

    private static Patch validatePatch(Client client, String taxonomyParam, String classParam, JsonObject body)
    {
        var errors = new ArrayList<ApiException.FieldError>();

        var taxonomy = TaxonomiesHandler.resolve(taxonomyParam, client, errors);
        var classification = TaxonomiesHandler.resolveClassBelowRoot(classParam, taxonomy, client, errors);

        RequestFields.rejectUnknown(body, FIELDS, errors);
        if (body.isEmpty())
            errors.add(new ApiException.FieldError("targetWeight", "required", //$NON-NLS-1$ //$NON-NLS-2$
                            "give at least one of targetWeight, name and parent")); //$NON-NLS-1$

        var weight = body.has("targetWeight") ? targetWeight(body.get("targetWeight"), errors) : null; //$NON-NLS-1$ //$NON-NLS-2$
        var name = body.has("name") ? name(body, errors) : null; //$NON-NLS-1$
        var parent = body.has("parent") ? parent(taxonomy, body, errors) : null; //$NON-NLS-1$

        if (parent != null && classification != null && parent.getPathToRoot().contains(classification))
            errors.add(new ApiException.FieldError("parent", "invalid-value", //$NON-NLS-1$ //$NON-NLS-2$
                            "a class cannot be moved below itself")); //$NON-NLS-1$

        if (!errors.isEmpty())
            throw ApiException.badRequest(errors);

        var patch = new Patch(taxonomy, classification, weight == null ? classification.getWeight() : weight,
                        name == null ? classification.getName() : name,
                        parent == null ? classification.getParent() : parent);
        // files hold siblings of one name, and changing something else about one is fine
        if (patch.renames() || patch.moves())
            refuseTakenName(patch.parent(), patch.name(), classification);
        return patch;
    }

    /** two classes of one name under one parent could only be told apart by a caller that went and looked */
    private static void refuseTakenName(Classification parent, String name, Classification except)
    {
        if (parent.getChildren().stream().noneMatch(c -> c != except && name.equals(c.getName().trim())))
            return;

        var field = new ApiException.FieldError("name", "invalid-value", //$NON-NLS-1$ //$NON-NLS-2$
                        "class \"" + parent.getName() + "\" already has a class named \"" + name //$NON-NLS-1$ //$NON-NLS-2$
                                        + "\" - see pp_list_taxonomies"); //$NON-NLS-1$
        throw ApiException.conflict("name-taken", "name already in use", field.message(), List.of(field)); //$NON-NLS-1$ //$NON-NLS-2$
    }

    private static JsonObject treeJson(Taxonomy taxonomy)
    {
        var tree = new JsonObject();
        tree.addProperty("id", taxonomy.getId()); //$NON-NLS-1$
        tree.addProperty("name", taxonomy.getName()); //$NON-NLS-1$
        return tree;
    }

    private static JsonObject classJson(Classification classification)
    {
        var cls = new JsonObject();
        cls.addProperty("id", classification.getId()); //$NON-NLS-1$
        cls.addProperty("name", classification.getName()); //$NON-NLS-1$
        if (classification.getParent() != null)
            cls.addProperty("parent", classification.getParent().getId()); //$NON-NLS-1$
        return cls;
    }

    /**
     * What the prompt will be about for a class that does not exist yet, with
     * every refusal - tree, parent, name, number, sibling of the same name -
     * settled before anybody is asked.
     */
    public static WriteApprovals.Facts describeCreate(Client client, String taxonomyParam, JsonObject body,
                    String fileLabel)
    {
        var fresh = validateCreate(client, taxonomyParam, body);

        // where in the tree it goes, and with what weight: two classes of one
        // name under two parents are ordinary, so the parent is part of what
        // the user approves
        var parent = fresh.parent() == fresh.taxonomy().getRoot() ? null
                        : ApprovalDetail.field("parent", ApprovalDetail.path(fresh.taxonomy(), fresh.parent())); //$NON-NLS-1$
        return new WriteApprovals.Facts(null, fileLabel, "classification", fresh.name(), //$NON-NLS-1$
                        fresh.taxonomy().getName(), ApprovalDetail.of(parent,
                                        ApprovalDetail.field("targetWeight", ApprovalDetail.weight(fresh.targetWeight())))); //$NON-NLS-1$
    }

    /**
     * Adds one class to one taxonomy. A POST, the one class-write that brings
     * something new: the class gets a uuid here, which pp_assign_vehicle and
     * pp_update_class accept at once - and a second sending of the same request
     * is refused rather than doubled, because two classes of one name under one
     * parent could only be told apart by a caller that went and looked.
     */
    public static JsonObject create(Client client, String taxonomyParam, JsonObject body)
    {
        var fresh = validateCreate(client, taxonomyParam, body);

        var classification = new Classification(null, UUID.randomUUID().toString(), fresh.name());
        classification.setWeight(fresh.targetWeight());
        classification.setRank(TaxonomyAssignmentHandler.nextRank(fresh.parent()));
        classification.setParent(fresh.parent());
        fresh.parent().addChild(classification);
        client.markDirty();

        var json = new JsonObject();
        json.add("taxonomy", treeJson(fresh.taxonomy())); //$NON-NLS-1$
        json.add("class", classJson(classification)); //$NON-NLS-1$
        json.add("targetWeight", TaxonomiesHandler.ratio(classification.getWeight())); //$NON-NLS-1$
        json.addProperty("created", true); //$NON-NLS-1$
        json.addProperty("changed", true); //$NON-NLS-1$
        return json;
    }

    /**
     * What a deletion takes with it: the classes below. The vehicles in them
     * stay in the file and are not listed, or they would read as deleted.
     */
    public static WriteApprovals.Facts describeDeletion(Client client, String taxonomyParam, String classParam,
                    String fileLabel)
    {
        var doomed = resolveForDeletion(client, taxonomyParam, classParam);
        var classification = doomed.classification();

        return new WriteApprovals.Facts(null, fileLabel, "classification", //$NON-NLS-1$
                        ApprovalDetail.path(doomed.taxonomy(), classification), doomed.taxonomy().getName(),
                        classification.getTreeElements().stream()
                                        .map(below -> ApprovalDetail.item(Kind.DELETED_CLASS, ApprovalDetail.pathOf(below)))
                                        .toList());
    }

    /** removes the class with everything below it, and answers what that was */
    public static JsonObject delete(Client client, String taxonomyParam, String classParam)
    {
        var doomed = resolveForDeletion(client, taxonomyParam, classParam);
        var classification = doomed.classification();

        var json = classJson(classification);
        json.addProperty("taxonomy", doomed.taxonomy().getId()); //$NON-NLS-1$
        json.addProperty("classesBelow", classification.getTreeElements().size()); //$NON-NLS-1$
        json.addProperty("vehiclesUnassigned", vehiclesBelow(classification).size()); //$NON-NLS-1$

        classification.getParent().getChildren().remove(classification);
        client.markDirty();
        return json;
    }

    private record Doomed(Taxonomy taxonomy, Classification classification)
    {
    }

    private static Doomed resolveForDeletion(Client client, String taxonomyParam, String classParam)
    {
        var errors = new ArrayList<ApiException.FieldError>();
        var taxonomy = TaxonomiesHandler.resolve(taxonomyParam, client, errors);
        var classification = TaxonomiesHandler.resolveClassBelowRoot(classParam, taxonomy, client, errors);
        if (!errors.isEmpty())
            throw ApiException.badRequest(errors);
        return new Doomed(taxonomy, classification);
    }

    private static Set<InvestmentVehicle> vehiclesBelow(Classification classification)
    {
        return Stream.concat(Stream.of(classification), classification.getTreeElements().stream())
                        .flatMap(c -> c.getAssignments().stream())
                        .map(Classification.Assignment::getInvestmentVehicle)
                        .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** everything one POST asks for, valid; the parent defaults to the tree's root */
    private record Create(Taxonomy taxonomy, String name, Classification parent, int targetWeight)
    {
    }

    private static Create validateCreate(Client client, String taxonomyParam, JsonObject body)
    {
        var errors = new ArrayList<ApiException.FieldError>();

        var taxonomy = TaxonomiesHandler.resolve(taxonomyParam, client, errors);
        if (body != null)
            RequestFields.rejectUnknown(body, FIELDS, errors);
        var name = name(body, errors);
        var parent = parent(taxonomy, body, errors);
        var targetWeight = targetWeightOrWhole(body == null ? null : body.get("targetWeight"), errors); //$NON-NLS-1$

        if (!errors.isEmpty())
            throw ApiException.badRequest(errors);

        // another parent makes another class, and that pair is ordinary: "growth"
        // under "equity" and "growth" under the root are two classes
        refuseTakenName(parent, name, null);

        return new Create(taxonomy, name, parent, targetWeight);
    }

    private static String name(JsonObject body, List<ApiException.FieldError> errors)
    {
        var element = body == null ? null : body.get("name"); //$NON-NLS-1$
        if (element == null || element.isJsonNull())
        {
            errors.add(new ApiException.FieldError("name", "required", //$NON-NLS-1$ //$NON-NLS-2$
                            "name must be a non-empty text")); //$NON-NLS-1$
            return null;
        }

        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString())
        {
            errors.add(new ApiException.FieldError("name", "invalid-type", "name must be a string")); //$NON-NLS-1$ //$NON-NLS-2$
            return null;
        }

        var trimmed = element.getAsString().trim();
        if (trimmed.isEmpty())
        {
            errors.add(new ApiException.FieldError("name", "required", "name must not be blank")); //$NON-NLS-1$ //$NON-NLS-2$
            return null;
        }
        return trimmed;
    }

    /** the class to hang one under; the root of the tree when the caller names none */
    private static Classification parent(Taxonomy taxonomy, JsonObject body, List<ApiException.FieldError> errors)
    {
        if (taxonomy == null)
            return null;

        var element = body == null ? null : body.get("parent"); //$NON-NLS-1$
        if (element == null || element.isJsonNull())
            return taxonomy.getRoot();

        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString())
        {
            errors.add(new ApiException.FieldError("parent", "invalid-type", //$NON-NLS-1$ //$NON-NLS-2$
                            "parent must be the id of one class of this taxonomy, as a string")); //$NON-NLS-1$
            return null;
        }

        var found = TaxonomiesHandler.classOf(taxonomy, element.getAsString().trim());
        if (found == null)
        {
            errors.add(new ApiException.FieldError("parent", "invalid-value", //$NON-NLS-1$ //$NON-NLS-2$
                            "no class of this taxonomy has this id - see pp_list_taxonomies")); //$NON-NLS-1$
        }
        return found;
    }

    /** the target weight, whole when the request does not name one - as a fresh class of the application starts */
    private static int targetWeightOrWhole(JsonElement element, List<ApiException.FieldError> errors)
    {
        if (element == null || element.isJsonNull())
            return Classification.ONE_HUNDRED_PERCENT;

        return targetWeight(element, errors);
    }

    /**
     * by its own factor - {@link Classification#ONE_HUNDRED_PERCENT} is a whole.
     * More than a whole is stored as given: one tree's classes need not add up
     * to a hundred percent, and the application stores what its dialog was
     * shown. Negative is refused: files carry those from a version whose dialog
     * still accepted a minus, while the current dialog does not.
     */
    private static int targetWeight(JsonElement element, List<ApiException.FieldError> errors)
    {
        if (element == null || element.isJsonNull())
        {
            errors.add(new ApiException.FieldError("targetWeight", "required", //$NON-NLS-1$ //$NON-NLS-2$
                            "targetWeight must be a number; leave it out to keep the weight")); //$NON-NLS-1$
            return 0;
        }

        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber())
        {
            errors.add(new ApiException.FieldError("targetWeight", "invalid-type", //$NON-NLS-1$ //$NON-NLS-2$
                            "targetWeight must be a number, as a fraction: 0.6 is the 60 % the application shows")); //$NON-NLS-1$
            return 0;
        }

        double fraction = element.getAsDouble();
        if (!Double.isFinite(fraction) || fraction < 0)
        {
            errors.add(new ApiException.FieldError("targetWeight", "out-of-range", //$NON-NLS-1$ //$NON-NLS-2$
                            "targetWeight must be 0 or more, as a fraction; more than 1 is stored as given")); //$NON-NLS-1$
            return 0;
        }

        // the model keeps an int: a fraction past what it holds would not be
        // stored as given but wrap around into a negative weight - the very
        // thing refused above
        var scaled = Math.round(fraction * Classification.ONE_HUNDRED_PERCENT);
        if (scaled > Integer.MAX_VALUE)
        {
            errors.add(new ApiException.FieldError("targetWeight", "out-of-range", //$NON-NLS-1$ //$NON-NLS-2$
                            "targetWeight is too large - at most " //$NON-NLS-1$
                                            + Integer.MAX_VALUE / Classification.ONE_HUNDRED_PERCENT
                                            + " as a fraction")); //$NON-NLS-1$
            return 0;
        }

        return (int) scaled;
    }
}
