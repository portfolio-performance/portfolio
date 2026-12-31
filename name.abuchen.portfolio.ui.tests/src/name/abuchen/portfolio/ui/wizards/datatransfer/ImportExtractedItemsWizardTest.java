package name.abuchen.portfolio.ui.wizards.datatransfer;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.Test;

import name.abuchen.portfolio.datatransfer.Extractor;
import name.abuchen.portfolio.datatransfer.Extractor.Item;
import name.abuchen.portfolio.datatransfer.SecurityCache;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.money.CurrencyUnit;

@SuppressWarnings("nls")
public class ImportExtractedItemsWizardTest
{
    private static Item purchaseOf(Security security)
    {
        var entry = new BuySellEntry();
        entry.setType(PortfolioTransaction.Type.BUY);
        entry.setDate(LocalDateTime.parse("2024-01-02T00:00"));
        entry.setSecurity(security);
        return new Extractor.BuySellEntryItem(entry);
    }

    private static Item placeholderFor(Security placeholder, Security candidate, boolean isNewSecurityAllowed)
    {
        var item = new Extractor.SecurityItem(placeholder);
        item.setAmbiguity(new SecurityCache.Ambiguity(List.of(candidate, candidate), isNewSecurityAllowed));
        return item;
    }

    @Test
    public void testThatBlockedPlaceholdersAreNotOfferedForManualEntry()
    {
        var client = new Client();
        var existing = new SecurityBuilder(CurrencyUnit.EUR).addTo(client);

        var created = new Security("New", CurrencyUnit.EUR);
        var blocked = new Security("Several securities match", CurrencyUnit.EUR);
        var tickerOnly = new Security("Only the ticker symbol matches", CurrencyUnit.EUR);

        // the transaction comes before its security item
        var items = List.of(purchaseOf(existing), purchaseOf(blocked), purchaseOf(created),
                        placeholderFor(blocked, existing, false), placeholderFor(tickerOnly, existing, true));

        assertThat(ImportExtractedItemsWizard.collectAdditionalSecurities(client, List.of(items)),
                        is(List.of(created, tickerOnly)));
    }
}
