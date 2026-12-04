package name.abuchen.portfolio.model;

import java.util.List;
import java.util.Objects;

import name.abuchen.portfolio.Messages;

/**
 * A bookmark shipped with the application. Bookmarks in the user's file refer
 * to a template by its id, so the template can be updated centrally.
 */
public final class BookmarkTemplate
{
    private final String id;
    private final String label;
    private final String pattern;
    private final List<String> formerLabels;
    private final List<String> formerPatterns;

    /**
     * @param id
     *            stable identifier stored in the user's file; never change it
     * @param formerLabels
     *            labels that earlier versions shipped for this template
     * @param formerPatterns
     *            patterns that earlier versions shipped for this template
     */
    /* package */ BookmarkTemplate(String id, String label, String pattern, List<String> formerLabels,
                    List<String> formerPatterns)
    {
        this.id = Objects.requireNonNull(id);
        this.label = Objects.requireNonNull(label);
        this.pattern = Objects.requireNonNull(pattern);
        this.formerLabels = List.copyOf(formerLabels);
        this.formerPatterns = List.copyOf(formerPatterns);
    }

    /* package */ BookmarkTemplate(String id, String label, String pattern)
    {
        this(id, label, pattern, List.of(), List.of());
    }

    public String getId()
    {
        return id;
    }

    public String getLabel()
    {
        return label;
    }

    public String getPattern()
    {
        return pattern;
    }

    public List<String> getFormerLabels()
    {
        return formerLabels;
    }

    public List<String> getFormerPatterns()
    {
        return formerPatterns;
    }

    /**
     * Returns true if the bookmark is an unchanged copy of this template, i.e.
     * label and pattern are the current or former ones. A bookmark renamed by
     * the user does not match.
     */
    public boolean matches(Bookmark bookmark)
    {
        return matchesLabel(bookmark.getLabel()) && matchesPattern(bookmark.getPattern());
    }

    private boolean matchesPattern(String otherPattern)
    {
        return otherPattern != null && (pattern.equals(otherPattern) || formerPatterns.contains(otherPattern));
    }

    private boolean matchesLabel(String otherLabel)
    {
        if (otherLabel == null)
            return false;

        if (label.equals(otherLabel) || formerLabels.contains(otherLabel))
            return true;

        // the copy has the suffix in the language used when it was added
        var suffix = "(" + Messages.LabelSearchShare + ")"; //$NON-NLS-1$ //$NON-NLS-2$
        if (!label.endsWith(suffix))
            return false;

        var prefix = label.substring(0, label.length() - suffix.length() + 1);
        return otherLabel.startsWith(prefix) && otherLabel.endsWith(")"); //$NON-NLS-1$
    }

    public Bookmark toBookmark()
    {
        return new Bookmark(this);
    }
}
