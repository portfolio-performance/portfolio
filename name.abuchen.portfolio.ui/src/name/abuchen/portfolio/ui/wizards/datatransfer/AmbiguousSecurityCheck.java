package name.abuchen.portfolio.ui.wizards.datatransfer;

import java.text.MessageFormat;
import java.util.List;
import java.util.stream.Collectors;

import name.abuchen.portfolio.datatransfer.Extractor;
import name.abuchen.portfolio.datatransfer.ImportAction;
import name.abuchen.portfolio.datatransfer.ImportAction.Status.Code;
import name.abuchen.portfolio.datatransfer.SecurityCache;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.ui.Messages;

/* package */ final class AmbiguousSecurityCheck
{
    private AmbiguousSecurityCheck()
    {
    }

    /* package */ static void checkSecurity(ExtractedEntry entry, List<ExtractedEntry> entries)
    {
        var ambiguity = getAmbiguity(entry);
        if (ambiguity == null)
            return;

        if (entries.stream().anyMatch(e -> e.getSecurityDependency() == entry && e.getSecurityOverride() != null))
            return;

        entry.addStatus(new ImportAction.Status(ambiguity.isNewSecurityAllowed() ? Code.WARNING : Code.ERROR,
                        getMessage(ambiguity)));
    }

    /** Call after {@link #checkSecurity} has run for all entries. */
    /* package */ static void checkTransaction(ExtractedEntry entry)
    {
        var dependency = entry.getSecurityDependency();
        if (dependency == null || entry.getSecurityOverride() != null || dependency.isImported())
            return;

        var ambiguity = getAmbiguity(dependency);
        if (ambiguity != null)
            entry.addStatus(new ImportAction.Status(Code.WARNING, getMessage(ambiguity)));
    }

    // prices carry no currency, CheckCurrenciesAction cannot check them
    /* package */ static void checkPriceCurrency(ExtractedEntry entry)
    {
        var chosen = entry.getSecurityOverride();
        if (!(entry.getItem() instanceof Extractor.SecurityPriceItem priceItem) || chosen == null)
            return;

        var extractedCurrency = priceItem.getExtractedCurrency();
        var chosenCurrency = chosen.getCurrencyCode();
        if (extractedCurrency != null && chosenCurrency != null && !extractedCurrency.equals(chosenCurrency))
            entry.addStatus(new ImportAction.Status(Code.WARNING, MessageFormat
                            .format(Messages.MsgCheckPriceCurrencyDiffers, extractedCurrency, chosenCurrency)));
    }

    /** Returns null if the security of the entry is not ambiguous. */
    /* package */ static ExtractedEntry getAmbiguousSecurityDependency(ExtractedEntry entry)
    {
        var dependency = entry.getSecurityDependency();
        return dependency != null && getAmbiguity(dependency) != null ? dependency : null;
    }

    /* package */ static SecurityCache.Ambiguity getAmbiguity(ExtractedEntry entry)
    {
        return entry.getItem() instanceof Extractor.SecurityItem securityItem ? securityItem.getAmbiguity() : null;
    }

    /* package */ static boolean isNewSecurityBlocked(Extractor.Item item)
    {
        return item instanceof Extractor.SecurityItem securityItem && securityItem.getAmbiguity() != null
                        && !securityItem.getAmbiguity().isNewSecurityAllowed();
    }

    /* package */ static String getLabelWithCurrency(Security security)
    {
        return security.getCurrencyCode() != null
                        ? MessageFormat.format(Messages.LabelWithQualifier, security.getName(),
                                        security.getCurrencyCode())
                        : security.getName();
    }

    /* package */ static String getMessage(SecurityCache.Ambiguity ambiguity)
    {
        var candidates = ambiguity.candidates().stream().map(AmbiguousSecurityCheck::getLabelWithCurrency)
                        .collect(Collectors.joining(", ")); //$NON-NLS-1$

        // the menu label without the trailing ellipsis
        var menuLabel = Messages.LabelUseExistingSecurity //
                        .replaceAll("(\\.\\.\\.|\u2026)$", ""); //$NON-NLS-1$ //$NON-NLS-2$

        return MessageFormat.format(ambiguity.isNewSecurityAllowed() ? Messages.MsgCheckSecurityPossiblyExisting
                        : Messages.MsgCheckSecurityAmbiguous, candidates, menuLabel);
    }
}
