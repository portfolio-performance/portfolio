package name.abuchen.portfolio.ui.wizards.datatransfer;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

final class DropDownSelection
{
    private DropDownSelection()
    {
    }

    /** Returns the previous element, otherwise the first which differs; 0 if none does, -1 if there are no elements. */
    static int indexOf(List<?> elements, Predicate<Object> isPrevious, Set<?> differentFrom)
    {
        if (elements.isEmpty())
            return -1;

        for (var index = 0; index < elements.size(); index++)
        {
            var element = elements.get(index);
            if (isPrevious.test(element) && !differentFrom.contains(element))
                return index;
        }

        for (var index = 0; index < elements.size(); index++)
        {
            if (!differentFrom.contains(elements.get(index)))
                return index;
        }

        return 0;
    }
}
