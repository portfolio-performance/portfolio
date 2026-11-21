package name.abuchen.portfolio.ui.util.swt;

import java.util.ArrayList;
import java.util.List;

/** Ranges are given as {start, length}. */
final class TextSearch
{
    private TextSearch()
    {
    }

    static List<Integer> findMatches(String text, String term)
    {
        var offsets = new ArrayList<Integer>();

        if (text == null || term == null || term.isEmpty())
            return offsets;

        // lower casing the text can change its length and thereby the offsets
        var index = 0;
        while (index + term.length() <= text.length())
        {
            if (text.regionMatches(true, index, term, 0, term.length()))
            {
                offsets.add(index);
                index += term.length();
            }
            else
            {
                index++;
            }
        }

        return offsets;
    }

    /** Converts the offset between texts which differ only in their line delimiters. */
    static int convertOffset(String from, int offset, String to)
    {
        var remaining = from.substring(0, offset).chars().filter(c -> c != '\r').count();

        var index = 0;
        while (remaining > 0 && index < to.length())
        {
            if (to.charAt(index) != '\r')
                remaining--;
            index++;
        }

        return index;
    }

    static List<int[]> subtract(List<int[]> ranges, List<int[]> holes)
    {
        var result = new ArrayList<int[]>();

        for (var range : ranges)
        {
            var parts = new ArrayList<int[]>();
            parts.add(new int[] { range[0], range[0] + range[1] });

            for (var hole : holes)
            {
                var remaining = new ArrayList<int[]>();

                for (var part : parts)
                {
                    var holeStart = hole[0];
                    var holeEnd = hole[0] + hole[1];

                    if (holeEnd <= part[0] || holeStart >= part[1])
                    {
                        remaining.add(part);
                        continue;
                    }

                    if (part[0] < holeStart)
                        remaining.add(new int[] { part[0], holeStart });

                    if (holeEnd < part[1])
                        remaining.add(new int[] { holeEnd, part[1] });
                }

                parts = remaining;
            }

            for (var part : parts)
                result.add(new int[] { part[0], part[1] - part[0] });
        }

        return result;
    }

    /**
     * A selection touching a highlight only removes the selected text, it never
     * extends the highlight.
     */
    static List<int[]> toggle(List<int[]> highlights, int start, int length)
    {
        var range = new int[] { start, length };

        var overlapping = highlights.stream() //
                        .filter(h -> h[0] < range[0] + range[1] && range[0] < h[0] + h[1]) //
                        .toList();

        var result = new ArrayList<>(highlights);

        if (overlapping.isEmpty())
        {
            result.add(range);
        }
        else
        {
            result.removeAll(overlapping);
            result.addAll(subtract(overlapping, List.of(range)));
        }

        return result;
    }
}
