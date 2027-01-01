package name.abuchen.portfolio.rest.internal;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.InvestmentVehicle;
import name.abuchen.portfolio.model.Named;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Taxonomy;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.rest.ClientStore;
import name.abuchen.portfolio.rest.WriteApprovals;
import name.abuchen.portfolio.rest.spi.WriteDetail;
import name.abuchen.portfolio.rest.spi.WriteDetail.Kind;

/**
 * The values a write would set, spelled for the details of the approval
 * prompt. A prompt that names only what is changed - "the target weight of
 * Equity" - lets the user approve a number they never saw; the details are
 * where that number goes, together with the one it replaces.
 * <p/>
 * These are facts, not sentences: a weight as the application formats one, a
 * field and what it becomes, the names of what is added or removed. The prompt
 * around them is written by the application in the user's language.
 */
public final class ApprovalDetail
{
    /** the longest name in front of the identifier that tells two of one name apart */
    static final int MAX_NAME_LENGTH = 120;

    // together below what the prompt shows of one name, so that the identifier is never what is cut
    private static final int MAX_IDENTIFIER_LENGTH = 30;
    private static final int MAX_PATH_LENGTH = 150;

    private static final String ELLIPSIS = "\u2026"; //$NON-NLS-1$
    private static final String SEPARATOR = " \u00B7 "; //$NON-NLS-1$
    private static final String NOTHING = "\u2013"; //$NON-NLS-1$

    private ApprovalDetail()
    {
    }

    /** a weight in the model's scale, as the application shows one: {@code 25.00%} */
    public static String weight(int weight)
    {
        return Values.WeightPercent.format(weight);
    }

    /** a field and the value it is set to */
    public static WriteDetail field(String name, String value)
    {
        return change(Kind.FIELD, name, null, value);
    }

    /** a field, the value it has and the value it is set to; null clears it */
    public static WriteDetail fieldChange(String name, String from, String to)
    {
        return change(Kind.FIELD, name, from, to);
    }

    /** a custom attribute, the value it has and the value it is set to; null clears it */
    public static WriteDetail attributeChange(String name, String from, String to)
    {
        return change(Kind.ATTRIBUTE, name, from, to);
    }

    private static WriteDetail change(Kind kind, String name, String from, String to)
    {
        var skip = 0;
        if (from != null && to != null && !from.equals(to)
                        && cut(from, WriteApprovals.MAX_VALUE_LENGTH).equals(cut(to, WriteApprovals.MAX_VALUE_LENGTH)))
        {
            // both would be cut to the same text: start where they differ
            skip = Math.max(0, firstDifference(from, to) - WriteApprovals.MAX_VALUE_LENGTH / 2);
        }
        return new WriteDetail(kind, name, null, from(to, skip), from(from, skip));
    }

    /** something that is added, removed or deleted */
    public static WriteDetail item(Kind kind, String name)
    {
        return new WriteDetail(kind, name, null, null, null);
    }

    /** the weight a vehicle gets, has or loses in a class */
    public static WriteDetail assignment(Kind kind, String vehicle, String path, Integer weight, Integer previous)
    {
        return new WriteDetail(kind, vehicle, path, weight == null ? null : weight(weight),
                        previous == null ? null : weight(previous));
    }

    /**
     * A vehicle by its name and what tells it apart from another of that name:
     * the ISIN, WKN or ticker symbol of an instrument, the currency of an
     * account - and the uuid if even that is the same.
     */
    public static String vehicle(Client client, InvestmentVehicle vehicle)
    {
        var name = display(vehicle);
        var identifier = identifierOf(vehicle);
        var label = identifier == null ? name : name + SEPARATOR + identifier;

        List<? extends InvestmentVehicle> others = vehicle instanceof Account ? client.getAccounts()
                        : client.getSecurities();
        var twin = others.stream().anyMatch(other -> other != vehicle
                        && Objects.equals(identifierOf(other), identifier) && name.equals(display(other)));
        return twin ? label + SEPARATOR + vehicle.getUUID() : label;
    }

    private static String identifierOf(InvestmentVehicle vehicle)
    {
        if (!(vehicle instanceof Security security))
            return vehicle.getCurrencyCode();

        for (var code : new String[] { security.getIsin(), security.getWkn(), security.getTickerSymbol() })
        {
            if (code != null && !code.isBlank())
                return cut(code, MAX_IDENTIFIER_LENGTH);
        }
        return null;
    }

    /** a class by the way to it, as classes of one name are ordinary under different parents */
    public static String path(Taxonomy taxonomy, Classification classification)
    {
        var path = pathOf(classification);
        // a name can hold the separator, so the whole path is compared, and the cheap part of it first
        var twin = taxonomy.getAllClassifications().stream().anyMatch(other -> other != classification
                        && path.endsWith(display(other)) && path.equals(pathOf(other)));
        return twin ? path + SEPARATOR + classification.getId() : path;
    }

    public static String pathOf(Classification classification)
    {
        var path = classification.getPathToRoot();
        // the root carries the name of the taxonomy
        var text = (path.size() > 1 ? path.subList(1, path.size()) : path).stream().map(ApprovalDetail::display)
                        .collect(Collectors.joining(" / ")); //$NON-NLS-1$

        // the class itself is at the end, so a long path loses its beginning
        var length = text.codePointCount(0, text.length());
        return length <= MAX_PATH_LENGTH ? text
                        : ELLIPSIS + text.substring(text.offsetByCodePoints(0, length - MAX_PATH_LENGTH + 1));
    }

    /** a name as the prompt shows it: two that differ only in what is not shown are the same */
    private static String display(Named named)
    {
        return cut(ClientStore.sanitizeName(orNothing(named.getName())), MAX_NAME_LENGTH);
    }

    private static int firstDifference(String one, String other)
    {
        var ii = 0;
        while (ii < one.length() && ii < other.length() && one.charAt(ii) == other.charAt(ii))
            ii++;
        return ii;
    }

    /** the entries of a prompt, leaving out the missing ones */
    public static List<WriteDetail> of(WriteDetail... entries)
    {
        return Stream.of(entries).filter(Objects::nonNull).toList();
    }

    private static String cut(String text, int max)
    {
        return text.codePointCount(0, text.length()) <= max ? text
                        : text.substring(0, text.offsetByCodePoints(0, max - 1)) + ELLIPSIS;
    }

    private static String from(String value, int skip)
    {
        if (value == null)
            return null;
        return skip == 0 ? cut(value, WriteApprovals.MAX_VALUE_LENGTH) : cut(ELLIPSIS + value.substring(skip), WriteApprovals.MAX_VALUE_LENGTH);
    }

    private static String orNothing(String value)
    {
        return value == null ? NOTHING : value;
    }
}
