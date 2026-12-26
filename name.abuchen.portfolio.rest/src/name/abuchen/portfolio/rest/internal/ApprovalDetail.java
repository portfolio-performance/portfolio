package name.abuchen.portfolio.rest.internal;

import java.util.List;

import name.abuchen.portfolio.money.Values;

/**
 * The values a write would set, spelled for the detail line of the approval
 * prompt. A prompt that names only what is changed - "the target weight of
 * Equity" - lets the user approve a number they never saw; the detail line is
 * where that number goes, together with the one it replaces.
 * <p/>
 * These are values, not sentences: a weight as the application formats one, a
 * field and what it becomes, the names of what is added or removed. The prompt
 * around them is written by the application in the user's language.
 */
public final class ApprovalDetail
{
    /** how many names a list shows before it only counts the rest */
    static final int MAX_NAMES = 5;

    private static final String ARROW = " \u2192 "; //$NON-NLS-1$
    private static final String NOTHING = "\u2013"; //$NON-NLS-1$

    private ApprovalDetail()
    {
    }

    /** a weight in the model's scale, as the application shows one: {@code 25.00%} */
    public static String weight(int weight)
    {
        return Values.WeightPercent.format(weight);
    }

    /** what a value was and what it becomes */
    public static String change(String from, String to)
    {
        return orNothing(from) + ARROW + orNothing(to);
    }

    /** a field and the value it is set to, the value in quotes so that blanks show */
    public static String field(String name, String value)
    {
        return name + ": " + quoted(value); //$NON-NLS-1$
    }

    /** a field, the value it has and the value it is set to */
    public static String fieldChange(String name, String from, String to)
    {
        return name + ": " + quoted(from) + ARROW + quoted(to); //$NON-NLS-1$
    }

    /** the first few names and how many more there are */
    public static String names(List<String> names)
    {
        if (names.size() <= MAX_NAMES)
            return String.join(", ", names); //$NON-NLS-1$

        return String.join(", ", names.subList(0, MAX_NAMES)) + " +" + (names.size() - MAX_NAMES); //$NON-NLS-1$ //$NON-NLS-2$
    }

    /** parts joined into the one line the prompt has, leaving out the empty ones */
    public static String join(String... parts)
    {
        var line = new StringBuilder();
        for (var part : parts)
        {
            if (part == null || part.isEmpty())
                continue;
            if (!line.isEmpty())
                line.append("; "); //$NON-NLS-1$
            line.append(part);
        }
        return line.isEmpty() ? null : line.toString();
    }

    private static String quoted(String value)
    {
        return value == null ? NOTHING : '\'' + value + '\'';
    }

    private static String orNothing(String value)
    {
        return value == null ? NOTHING : value;
    }
}
