package name.abuchen.portfolio.ui.wizards.datatransfer;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

import name.abuchen.portfolio.datatransfer.Extractor;
import name.abuchen.portfolio.model.Security;

/**
 * Keeps new securities out of the client until the items are imported.
 */
final class ManualSecurities
{
    private final List<Security> additionalSecurities;
    private final List<ExtractedEntry> entries;
    private final Supplier<Stream<ExtractedEntry>> allManualEntries;

    /**
     * @param additionalSecurities
     *            shared by all pages of the wizard
     * @param entries
     *            the entries of this page only
     * @param allManualEntries
     *            the entries of all manual entry pages
     */
    ManualSecurities(List<Security> additionalSecurities, List<ExtractedEntry> entries,
                    Supplier<Stream<ExtractedEntry>> allManualEntries)
    {
        this.additionalSecurities = additionalSecurities;
        this.entries = entries;
        this.allManualEntries = allManualEntries;
    }

    void add(Security security)
    {
        if (!additionalSecurities.contains(security))
            additionalSecurities.add(security);

        entries.add(0, new ExtractedEntry(new Extractor.SecurityItem(security)));
    }

    List<ExtractedEntry> withSecurityDependencies(List<ExtractedEntry> harvested)
    {
        for (var entry : harvested)
        {
            findNewSecurityEntry(entry.getItem().getSecurity()).ifPresent(dependency -> {
                entry.setSecurityDependency(dependency);
                applyReplacement(entry);
            });
        }

        return harvested;
    }

    private Optional<ExtractedEntry> findNewSecurityEntry(Security security)
    {
        if (security == null)
            return Optional.empty();

        // a removed security entry is only reachable via its dependent entries
        return allManualEntries.get() //
                        .map(e -> e.getItem() instanceof Extractor.SecurityItem ? e : e.getSecurityDependency())
                        .filter(Objects::nonNull) //
                        .filter(e -> e.getItem().getSecurity() == security) //
                        .findFirst();
    }

    void replace(ExtractedEntry edited, List<ExtractedEntry> harvested)
    {
        // before removing the edited entry: it may be the last one which knows
        // the entry of a removed security
        var replacements = withSecurityDependencies(harvested);

        // the entry can be deleted while the editor is open
        var index = entries.indexOf(edited);
        if (index < 0)
        {
            entries.addAll(replacements);
        }
        else
        {
            entries.remove(index);
            entries.addAll(index, replacements);
        }
    }

    static boolean canReplace(Security newSecurity, Security existing)
    {
        // transactions have no exchange rate for another security currency
        return Objects.equals(newSecurity.getCurrencyCode(), existing.getCurrencyCode());
    }

    void remove(List<ExtractedEntry> selected, boolean editorOpen)
    {
        // the open editor may still create a transaction with the security
        var toRemove = editorOpen ? selected.stream()
                        .filter(entry -> !(entry.getItem() instanceof Extractor.SecurityItem)).toList() : selected;

        entries.removeAll(toRemove);

        for (var entry : toRemove)
        {
            if (entry.getItem() instanceof Extractor.SecurityItem)
                removeSecurity(entry);
        }
    }

    private void removeSecurity(ExtractedEntry securityEntry)
    {
        additionalSecurities.remove(securityEntry.getItem().getSecurity());

        var replacement = securityEntry.getSecurityOverride();
        if (replacement != null)
        {
            allManualEntries.get().filter(e -> e.getSecurityDependency() == securityEntry).forEach(e -> {
                e.getItem().setSecurity(replacement);
                e.setSecurityDependency(null);
                e.setSecurityOverride(null);
            });
        }
        else
        {
            // blocks the import of dependent transactions on other pages
            securityEntry.setImported(false);
            entries.removeIf(e -> e.getSecurityDependency() == securityEntry);
        }
    }

    /**
     * The table sets the chosen existing security only on its own page, hence
     * apply it to the dependent entries of all pages.
     */
    void applyReplacements()
    {
        allManualEntries.get().filter(entry -> entry.getSecurityDependency() != null)
                        .forEach(ManualSecurities::applyReplacement);
    }

    private static void applyReplacement(ExtractedEntry entry)
    {
        var dependency = entry.getSecurityDependency();
        entry.setSecurityOverride(dependency.isImported() ? null : dependency.getSecurityOverride());
    }

    List<Extractor.Item> getItemsToImport()
    {
        applyReplacements();

        return entries.stream().filter(ExtractedEntry::isImported).map(entry -> {
            if (entry.getSecurityOverride() != null)
                entry.getItem().setSecurity(entry.getSecurityOverride());
            return entry.getItem();
        }).toList();
    }
}
