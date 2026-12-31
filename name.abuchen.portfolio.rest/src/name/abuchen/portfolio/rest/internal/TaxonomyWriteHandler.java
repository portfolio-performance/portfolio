package name.abuchen.portfolio.rest.internal;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.InvestmentVehicle;
import name.abuchen.portfolio.model.Taxonomy;
import name.abuchen.portfolio.model.TaxonomyJSONImporter;
import name.abuchen.portfolio.model.TaxonomyJSONImporter.ImportResult;
import name.abuchen.portfolio.model.TaxonomyJSONImporter.Operation;
import name.abuchen.portfolio.rest.WriteApprovals;
import name.abuchen.portfolio.rest.spi.WriteDetail;
import name.abuchen.portfolio.rest.spi.WriteDetail.Kind;

/**
 * Creates a taxonomy, and brings one in line with the JSON the application
 * exports. The import is the application's own; it runs on a copy first, so
 * that the user approves its real effect and an invalid document changes
 * nothing.
 */
public final class TaxonomyWriteHandler
{
    /** how many messages of the import an answer repeats */
    private static final int MAX_MESSAGES = 20;

    /** 40,000 classes held the UI thread for 28 seconds, 5,000 for less than one */
    /* package */ static final int MAX_CLASSES = 5_000;

    private static final Set<String> CREATE_FIELDS = Set.of("name", "content"); //$NON-NLS-1$ //$NON-NLS-2$
    private static final Set<String> IMPORT_FIELDS = Set.of("content", "keepNames", "removeAbsent"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

    private TaxonomyWriteHandler()
    {
    }

    public static WriteApprovals.Facts describeCreate(Client client, JsonObject body, String fileLabel)
    {
        var fresh = build(client, body);
        return new WriteApprovals.Facts(null, fileLabel, "taxonomy", fresh.taxonomy().getName(), null, //$NON-NLS-1$
                        fresh.result() == null ? List.of() : changes(client, Map.of(), fresh.taxonomy()));
    }

    public static JsonObject create(Client client, JsonObject body)
    {
        var fresh = build(client, body);
        client.addTaxonomy(fresh.taxonomy());
        client.markDirty();
        return answer(fresh.taxonomy(), fresh.result(), true, true);
    }

    public static WriteApprovals.Facts describeImport(Client client, String taxonomyParam, JsonObject body,
                    String fileLabel)
    {
        var request = parseImport(client, taxonomyParam, body);
        var outcome = request.taxonomy().copy();
        var before = stateOf(outcome);
        request.applyTo(client, outcome);

        var details = new ArrayList<WriteDetail>();
        var name = request.taxonomy().getName();
        if (!name.equals(outcome.getName()))
            details.add(ApprovalDetail.fieldChange("name", name, outcome.getName())); //$NON-NLS-1$
        details.addAll(changes(client, before, outcome));
        return new WriteApprovals.Facts(null, fileLabel, "taxonomy", name, null, details); //$NON-NLS-1$
    }

    public static JsonObject importInto(Client client, String taxonomyParam, JsonObject body)
    {
        var request = parseImport(client, taxonomyParam, body);
        request.applyTo(client, request.taxonomy().copy());

        var result = request.applyTo(client, request.taxonomy());
        if (result.hasChanges())
            client.markDirty();
        return answer(request.taxonomy(), result, false, result.hasChanges());
    }

    private record Fresh(Taxonomy taxonomy, ImportResult result)
    {
    }

    private record Import(Taxonomy taxonomy, JsonObject content, boolean keepNames, boolean removeAbsent)
    {
        ImportResult applyTo(Client client, Taxonomy target)
        {
            try
            {
                var result = new TaxonomyJSONImporter(client, target, keepNames, removeAbsent)
                                .importTaxonomy(new StringReader(content.toString()));
                var failures = messages(result, Operation.ERROR);
                if (!failures.isEmpty())
                    throw invalidContent(String.join("; ", failures)); //$NON-NLS-1$

                // the name of the taxonomy and of its root are one
                target.rename(target.getRoot().getName());
                return result;
            }
            catch (IOException e)
            {
                // the message of a failed cast names Java classes, not the field
                throw invalidContent(e.getCause() instanceof ClassCastException
                                ? "a value has the wrong type - see pp_create_taxonomy for the form" //$NON-NLS-1$
                                : e.getMessage());
            }
        }
    }

    private static Fresh build(Client client, JsonObject body)
    {
        var errors = new ArrayList<ApiException.FieldError>();
        RequestFields.rejectUnknown(body, CREATE_FIELDS, errors);

        var given = body.get("name"); //$NON-NLS-1$
        var name = given != null && given.isJsonPrimitive() && given.getAsJsonPrimitive().isString()
                        ? given.getAsString().trim()
                        : ""; //$NON-NLS-1$
        if (name.isEmpty())
            errors.add(new ApiException.FieldError("name", "required", "name must be a non-empty string")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        var content = body.has("content") ? content(body, errors) : null; //$NON-NLS-1$

        if (!errors.isEmpty())
            throw ApiException.badRequest(errors);

        if (client.getTaxonomies().stream().anyMatch(t -> name.equals(t.getName().trim())))
        {
            var field = new ApiException.FieldError("name", "invalid-value", "the file already has a taxonomy named \"" //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                            + name + "\" - to change it, use pp_import_taxonomy"); //$NON-NLS-1$
            throw ApiException.conflict("name-taken", "name already in use", field.message(), List.of(field)); //$NON-NLS-1$ //$NON-NLS-2$
        }

        var taxonomy = new Taxonomy(name);
        taxonomy.setRootNode(new Classification(UUID.randomUUID().toString(), name));

        // keeping names keeps the name asked for, whatever the document calls itself
        var result = content == null ? null : new Import(taxonomy, content, true, false).applyTo(client, taxonomy);
        return new Fresh(taxonomy, result);
    }

    private static Import parseImport(Client client, String taxonomyParam, JsonObject body)
    {
        var errors = new ArrayList<ApiException.FieldError>();
        RequestFields.rejectUnknown(body, IMPORT_FIELDS, errors);

        var taxonomy = TaxonomiesHandler.resolve(taxonomyParam, client, errors);
        var content = content(body, errors);
        var keepNames = flag(body, "keepNames", errors); //$NON-NLS-1$
        var removeAbsent = flag(body, "removeAbsent", errors); //$NON-NLS-1$

        if (!errors.isEmpty())
            throw ApiException.badRequest(errors);
        return new Import(taxonomy, content, keepNames, removeAbsent);
    }

    private static JsonObject content(JsonObject body, List<ApiException.FieldError> errors)
    {
        var content = body.get("content"); //$NON-NLS-1$
        if (content != null && content.isJsonObject())
        {
            checkEntries(content.getAsJsonObject(), errors);
            return content.getAsJsonObject();
        }

        errors.add(new ApiException.FieldError("content", content == null ? "required" : "invalid-type", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                        "content must be a JSON object as the application exports a taxonomy")); //$NON-NLS-1$
        return null;
    }

    /**
     * What the importer cannot tell the client itself: it fails on an entry that
     * is no object, and it takes a time that grows with the square of the number
     * of classes - on the UI thread.
     */
    private static void checkEntries(JsonObject content, List<ApiException.FieldError> errors)
    {
        var classes = 0;
        var open = new ArrayDeque<JsonElement>();
        open.add(orEmpty(content.get("categories"))); //$NON-NLS-1$
        while (!open.isEmpty())
        {
            if (!(open.poll() instanceof JsonArray entries))
                continue; // the importer names the type that is wrong

            if (!onlyObjects(entries, "categories", errors)) //$NON-NLS-1$
                return;
            classes += entries.size();
            entries.forEach(entry -> open.add(orEmpty(entry.getAsJsonObject().get("children")))); //$NON-NLS-1$
        }
        if (classes > MAX_CLASSES)
            errors.add(new ApiException.FieldError("content", "invalid-value", //$NON-NLS-1$ //$NON-NLS-2$
                            "at most " + MAX_CLASSES + " categories fit into one import, not " + classes)); //$NON-NLS-1$ //$NON-NLS-2$

        if (content.get("instruments") instanceof JsonArray instruments //$NON-NLS-1$
                        && onlyObjects(instruments, "instruments", errors)) //$NON-NLS-1$
        {
            for (var instrument : instruments)
            {
                if (instrument.getAsJsonObject().get("categories") instanceof JsonArray places //$NON-NLS-1$
                                && !onlyObjects(places, "instruments.categories", errors)) //$NON-NLS-1$
                    return;
            }
        }
    }

    private static JsonElement orEmpty(JsonElement element)
    {
        return element == null ? JsonNull.INSTANCE : element;
    }

    private static boolean onlyObjects(JsonArray entries, String field, List<ApiException.FieldError> errors)
    {
        for (var entry : entries)
        {
            if (!entry.isJsonObject())
            {
                errors.add(new ApiException.FieldError("content", "invalid-type", //$NON-NLS-1$ //$NON-NLS-2$
                                "every entry of " + field + " must be a JSON object, not " //$NON-NLS-1$ //$NON-NLS-2$
                                                + (entry.isJsonNull() ? "null" : "a value"))); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                return false;
            }
        }
        return true;
    }

    private static boolean flag(JsonObject body, String field, List<ApiException.FieldError> errors)
    {
        var given = body.get(field);
        if (given == null || given.isJsonNull())
            return false;
        if (given.isJsonPrimitive() && given.getAsJsonPrimitive().isBoolean())
            return given.getAsBoolean();

        errors.add(new ApiException.FieldError(field, "invalid-type", field + " must be true or false")); //$NON-NLS-1$ //$NON-NLS-2$
        return false;
    }

    private static ApiException invalidContent(String message)
    {
        return ApiException.badRequest(List.of(new ApiException.FieldError("content", "invalid-value", message))); //$NON-NLS-1$ //$NON-NLS-2$
    }

    private static long count(ImportResult result, Operation operation)
    {
        return result.getChanges().stream().filter(change -> change.getOperation() == operation).count();
    }

    private static List<String> messages(ImportResult result, Operation... operations)
    {
        return result.getChanges().stream().filter(change -> List.of(operations).contains(change.getOperation()))
                        .map(TaxonomyJSONImporter.ChangeEntry::getComment).toList();
    }

    /** a class as it was before an import */
    private record State(String path, String name, Classification parent, String note, String color,
                    Map<InvestmentVehicle, Integer> weights)
    {
    }

    private static Map<Classification, State> stateOf(Taxonomy taxonomy)
    {
        var state = new LinkedHashMap<Classification, State>();
        for (var c : taxonomy.getAllClassifications())
            state.put(c, new State(ApprovalDetail.pathOf(c), c.getName(), c.getParent(), c.getNote(), c.getColor(),
                            weightsOf(c)));
        return state;
    }

    private static Map<InvestmentVehicle, Integer> weightsOf(Classification classification)
    {
        var weights = new LinkedHashMap<InvestmentVehicle, Integer>();
        classification.getAssignments().forEach(a -> weights.merge(a.getInvestmentVehicle(), a.getWeight(), Integer::sum));
        return weights;
    }

    /**
     * What an import did, by name and with what is lost first. Compared rather
     * than taken from the importer, which reports in sentences.
     */
    private static List<WriteDetail> changes(Client client, Map<Classification, State> before, Taxonomy taxonomy)
    {
        var found = new EnumMap<Kind, List<WriteDetail>>(Kind.class);
        var deleted = new LinkedHashMap<>(before);

        for (var c : taxonomy.getAllClassifications())
        {
            deleted.remove(c);
            var path = ApprovalDetail.pathOf(c);
            var old = before.get(c);
            if (old != null && !(Objects.equals(old.note(), c.getNote()) && Objects.equals(old.color(), c.getColor())))
                add(found, ApprovalDetail.item(Kind.EDITED_CLASS, path));
            if (c == taxonomy.getRoot())
                continue; // its name is the one of the taxonomy

            if (old == null)
                add(found, ApprovalDetail.item(Kind.CREATED_CLASS, path));
            else if (!Objects.equals(old.name(), c.getName()) || old.parent() != c.getParent())
                add(found, new WriteDetail(Kind.MOVED_CLASS, path, null, null, old.path()));

            var weights = weightsOf(c);
            Map<InvestmentVehicle, Integer> previous = old == null ? Map.of() : old.weights();
            weights.forEach((vehicle, weight) -> {
                var was = previous.get(vehicle);
                if (!weight.equals(was))
                    add(found, ApprovalDetail.assignment(was == null ? Kind.CREATED_ASSIGNMENT : Kind.CHANGED_ASSIGNMENT,
                                    ApprovalDetail.vehicle(client, vehicle), path, weight, was));
            });
            previous.forEach((vehicle, was) -> {
                if (!weights.containsKey(vehicle))
                    add(found, ApprovalDetail.assignment(Kind.DELETED_ASSIGNMENT,
                                    ApprovalDetail.vehicle(client, vehicle), path, null, was));
            });
        }
        deleted.values().forEach(old -> add(found, ApprovalDetail.item(Kind.DELETED_CLASS, old.path())));

        return Stream.of(Kind.DELETED_CLASS, Kind.DELETED_ASSIGNMENT, Kind.MOVED_CLASS, Kind.EDITED_CLASS,
                        Kind.CHANGED_ASSIGNMENT, Kind.CREATED_CLASS, Kind.CREATED_ASSIGNMENT)
                        .flatMap(kind -> found.getOrDefault(kind, List.of()).stream()).toList();
    }

    private static void add(Map<Kind, List<WriteDetail>> found, WriteDetail detail)
    {
        found.computeIfAbsent(detail.kind(), kind -> new ArrayList<>()).add(detail);
    }

    private static JsonObject answer(Taxonomy taxonomy, ImportResult result, boolean created, boolean changed)
    {
        var json = new JsonObject();

        var tree = new JsonObject();
        tree.addProperty("id", taxonomy.getId()); //$NON-NLS-1$
        tree.addProperty("name", taxonomy.getName()); //$NON-NLS-1$
        tree.addProperty("root", taxonomy.getRoot().getId()); //$NON-NLS-1$
        tree.addProperty("classCount", taxonomy.getAllClassifications().size()); //$NON-NLS-1$
        json.add("taxonomy", tree); //$NON-NLS-1$
        json.addProperty("created", created); //$NON-NLS-1$
        json.addProperty("changed", changed); //$NON-NLS-1$

        if (result != null)
        {
            var counts = new JsonObject();
            counts.addProperty("created", count(result, Operation.CREATE)); //$NON-NLS-1$
            counts.addProperty("updated", count(result, Operation.UPDATE)); //$NON-NLS-1$
            counts.addProperty("deleted", count(result, Operation.DELETE)); //$NON-NLS-1$
            json.add("changes", counts); //$NON-NLS-1$

            var left = messages(result, Operation.SKIPPED, Operation.WARNING);
            var warnings = new JsonArray();
            left.stream().limit(MAX_MESSAGES).forEach(warnings::add);
            json.addProperty("notImportedCount", left.size()); //$NON-NLS-1$
            json.add("notImported", warnings); //$NON-NLS-1$
        }
        return json;
    }
}
