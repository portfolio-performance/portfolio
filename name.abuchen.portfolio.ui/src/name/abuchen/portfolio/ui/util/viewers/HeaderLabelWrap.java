package name.abuchen.portfolio.ui.util.viewers;

import java.util.Arrays;
import java.util.function.ToIntFunction;

/** Splits a column header label onto at most two lines at word boundaries. */
final class HeaderLabelWrap
{
    private static final String SPACE = " "; //$NON-NLS-1$
    private static final String NEWLINE = "\n"; //$NON-NLS-1$

    private HeaderLabelWrap()
    {
    }

    /**
     * Returns the label itself if it fits, otherwise the label on two lines. The
     * current split is kept while it fits: re-splitting would make GTK, which
     * widens a column to the longest line, flip the column width.
     *
     * @param hysteresis
     *            the extra width a wrapped label needs to be unwrapped, so that it
     *            does not flip while the column is dragged
     * @param growsToFit
     *            whether the header widens the column to the label (GTK) instead of
     *            cutting it off
     */
    static String wrap(String label, String current, int available, int hysteresis, boolean growsToFit,
                    ToIntFunction<String> width)
    {
        if (!label.contains(SPACE))
            return label;

        var wasWrapped = current.contains(NEWLINE);
        var fitThreshold = wasWrapped ? available - hysteresis : available;
        if (width.applyAsInt(label) <= fitThreshold)
            return label;

        if (wasWrapped && current.replace(NEWLINE, SPACE).equals(label) && fits(current, available, width))
            return current;

        var words = label.split(SPACE);
        var fillTo = 1;
        for (int ii = 2; ii < words.length; ii++)
        {
            if (width.applyAsInt(join(words, 0, ii)) > available)
                break;
            fillTo = ii;
        }

        if (growsToFit && width.applyAsInt(join(words, fillTo, words.length)) > available)
            fillTo = balancedSplit(words, width);

        return join(words, 0, fillTo) + NEWLINE + join(words, fillTo, words.length);
    }

    /** Returns the longer line of the split whose longer line is the shortest. */
    static String longerLineOfBalancedSplit(String label, ToIntFunction<String> width)
    {
        var words = label.split(SPACE);
        if (words.length < 2)
            return label;

        var splitAt = balancedSplit(words, width);
        var line1 = join(words, 0, splitAt);
        var line2 = join(words, splitAt, words.length);
        return width.applyAsInt(line1) >= width.applyAsInt(line2) ? line1 : line2;
    }

    /** Returns the number of words on the first line. Expects at least two words. */
    private static int balancedSplit(String[] words, ToIntFunction<String> width)
    {
        var best = 1;
        var bestWidth = Integer.MAX_VALUE;
        for (int ii = 1; ii < words.length; ii++)
        {
            var longer = Math.max(width.applyAsInt(join(words, 0, ii)), width.applyAsInt(join(words, ii, words.length)));
            if (longer < bestWidth)
            {
                bestWidth = longer;
                best = ii;
            }
        }
        return best;
    }

    private static boolean fits(String text, int available, ToIntFunction<String> width)
    {
        for (String line : text.split(NEWLINE))
        {
            if (width.applyAsInt(line) > available)
                return false;
        }
        return true;
    }

    private static String join(String[] words, int from, int to)
    {
        return String.join(SPACE, Arrays.copyOfRange(words, from, to));
    }
}
