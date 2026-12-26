package name.abuchen.portfolio.datatransfer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import name.abuchen.portfolio.datatransfer.Extractor.Item;
import name.abuchen.portfolio.datatransfer.Extractor.SecurityItem;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Security;

public class SecurityCache
{
    /**
     * @param isNewSecurityAllowed
     *            true if the ISIN and WKN of the document are unknown
     */
    public record Ambiguity(List<Security> candidates, boolean isNewSecurityAllowed)
    {
    }

    private enum Match
    {
        NONE, TICKER_ONLY, FULL
    }

    private record Identifiers(String isin, String wkn, String ticker)
    {
    }

    // ISIN and WKN: the placeholder may be imported as a new security
    private record AmbiguityKey(Set<Security> candidates, boolean isNewSecurityAllowed, String isin, String wkn)
    {
    }

    // DE000 + WKN + check digit
    private static final Pattern GERMAN_ISIN = Pattern.compile("^DE000([A-Z0-9]{6})[0-9]$"); //$NON-NLS-1$

    private final Client client;

    private final Map<String, List<Security>> isinIndex = new HashMap<>();
    private final Map<String, List<Security>> wknIndex = new HashMap<>();
    private final Map<String, List<Security>> tickerIndex = new HashMap<>();
    private final Map<String, List<Security>> nameIndex = new HashMap<>();

    private final Set<Security> created = new HashSet<>();
    private final Map<Security, Ambiguity> ambiguities = new HashMap<>();
    private final Map<AmbiguityKey, Security> placeholders = new HashMap<>();

    public SecurityCache(Client client) // NOSONAR
    {
        this.client = client;

        for (Security security : client.getSecurities())
        {
            index(security, true);

            if (security.getName() != null && !security.getName().isEmpty())
                add(nameIndex, security.getName(), security);
        }
    }

    private void index(Security security, boolean includeTicker)
    {
        add(isinIndex, normalize(security.getIsin()), security);
        add(wknIndex, effectiveWkn(security.getWkn(), security.getIsin()), security);

        if (includeTicker)
            add(tickerIndex, normalize(security.getTickerSymbolWithoutStockMarket()), security);
    }

    private static void add(Map<String, List<Security>> index, String key, Security security)
    {
        if (key != null)
            index.computeIfAbsent(key, k -> new ArrayList<>()).add(security);
    }

    public Security lookup(String isin, String tickerSymbol, String wkn, String name,
                    Supplier<Security> creationFunction)
    {
        var document = new Identifiers(normalize(isin), effectiveWkn(wkn, isin), normalize(prefix(tickerSymbol)));

        var candidates = new LinkedHashSet<Security>();
        candidates.addAll(isinIndex.getOrDefault(document.isin(), List.of()));
        candidates.addAll(wknIndex.getOrDefault(document.wkn(), List.of()));
        candidates.addAll(tickerIndex.getOrDefault(document.ticker(), List.of()));

        var fullMatches = new ArrayList<Security>();
        var tickerOnlyMatches = new ArrayList<Security>();

        for (Security candidate : candidates)
        {
            var match = match(document, candidate);
            if (match == Match.FULL)
                fullMatches.add(candidate);
            else if (match == Match.TICKER_ONLY)
                tickerOnlyMatches.add(candidate);
        }

        if (!fullMatches.isEmpty())
        {
            // a security created by this import might not be imported
            var existing = fullMatches.stream().filter(s -> !created.contains(s)).toList();
            if (existing.isEmpty())
                return fullMatches.get(0);

            var active = existing.stream().filter(s -> !s.isRetired()).toList();

            if (active.size() == 1)
                return active.get(0);
            if (active.isEmpty() && existing.size() == 1)
                return existing.get(0);

            return placeholder(active.isEmpty() ? existing : active, false, document, isin, tickerSymbol, wkn, name,
                            creationFunction);
        }

        // check the name. But: even if the name matches, we also must
        // check that the identifying attributes do not differ. Why? Investment
        // instruments could have the same name but different ISINs.

        var security = lookupSecurityByName(isin, tickerSymbol, wkn, name);
        if (security != null)
            return security;

        // different securities can share a ticker symbol, e.g. ALV (#6444)
        var possible = tickerOnlyMatches.stream().filter(s -> !created.contains(s)).toList();
        if (!possible.isEmpty())
        {
            var active = possible.stream().filter(s -> !s.isRetired()).toList();
            return placeholder(active.isEmpty() ? possible : active, true, document, isin, tickerSymbol, wkn, name,
                            creationFunction);
        }

        return create(isin, tickerSymbol, wkn, name, creationFunction, true);
    }

    private Match match(Identifiers document, Security security)
    {
        var isin = normalize(security.getIsin());
        var isinMatches = document.isin() != null && document.isin().equals(isin);
        if (document.isin() != null && isin != null && !isinMatches)
            return Match.NONE;

        // ISIN first: the WKN field may also hold a CUSIP, SEDOL, or Valor
        var wkn = effectiveWkn(security.getWkn(), security.getIsin());
        var wknMatches = document.wkn() != null && document.wkn().equals(wkn);
        if (!isinMatches && document.wkn() != null && wkn != null && !wknMatches)
            return Match.NONE;

        if (isinMatches || wknMatches)
            return Match.FULL;

        var ticker = normalize(security.getTickerSymbolWithoutStockMarket());
        if (document.ticker() == null || !document.ticker().equals(ticker))
            return Match.NONE;

        // CommSec and SelfWealth provide only the ticker symbol
        return document.isin() == null && document.wkn() == null ? Match.FULL : Match.TICKER_ONLY;
    }

    private Security placeholder(List<Security> candidates, boolean isNewSecurityAllowed, Identifiers document,
                    String isin, String tickerSymbol, String wkn, String name, Supplier<Security> creationFunction)
    {
        // shared, so that the user chooses only once for all documents
        var key = isNewSecurityAllowed
                        ? new AmbiguityKey(Set.copyOf(candidates), true, document.isin(), document.wkn())
                        : new AmbiguityKey(Set.copyOf(candidates), false, null, null);

        var placeholder = placeholders.get(key);
        if (placeholder != null)
            return placeholder;

        placeholder = create(isin, tickerSymbol, wkn, name, creationFunction, false);

        // it may become a new security, which later documents must find
        if (isNewSecurityAllowed)
            index(placeholder, false);

        placeholders.put(key, placeholder);
        ambiguities.put(placeholder, new Ambiguity(List.copyOf(candidates), isNewSecurityAllowed));

        return placeholder;
    }

    private Security create(String isin, String tickerSymbol, String wkn, String name,
                    Supplier<Security> creationFunction, boolean addToIndex)
    {
        var security = creationFunction.get();
        created.add(security);
        security.setIsin(isin);
        security.setWkn(wkn);
        security.setTickerSymbol(tickerSymbol);
        security.setName(name);

        if (addToIndex)
        {
            index(security, true);

            // wins over existing securities with the same name
            if (name != null && !name.isEmpty())
                nameIndex.put(name, new ArrayList<>(List.of(security)));
        }

        return security;
    }

    private static String prefix(String tickerSymbol)
    {
        if (tickerSymbol == null || tickerSymbol.isEmpty())
            return null;

        int p = tickerSymbol.indexOf('.');
        return p >= 0 ? tickerSymbol.substring(0, p) : tickerSymbol;
    }

    private static String normalize(String identifier)
    {
        if (identifier == null)
            return null;

        var value = identifier.trim();
        return value.isEmpty() ? null : value.toUpperCase(Locale.ROOT);
    }

    private static String effectiveWkn(String wkn, String isin)
    {
        var value = normalize(wkn);
        if (value != null)
            return value;

        var normalizedIsin = normalize(isin);
        if (normalizedIsin == null)
            return null;

        var matcher = GERMAN_ISIN.matcher(normalizedIsin);
        return matcher.matches() ? matcher.group(1) : null;
    }

    private Security lookupSecurityByName(String isin, String tickerSymbol, String wkn, String name)
    {
        var security = unique(nameIndex.get(name));

        // allow imports by duplicate name
        if (security == null)
            return null;

        if (doNotMatchIfGiven(isin, security.getIsin()))
            return null;

        if (doNotMatchIfGiven(tickerSymbol, security.getTickerSymbol()))
            return null;

        // In some countries there is no ISIN or WKN, only the ticker symbol.
        // However, as soon as the historical prices are pulled from the stock
        // exchange, the ticker symbol is expanded.
        // PDF importers that use this are for example the SelfWealth and the
        // CommSec
        // Example UMAX --> UMAX.AX
        if (doNotMatchIfGiven(prefix(tickerSymbol), prefix(security.getTickerSymbol())))
            return null;

        if (doNotMatchIfGiven(wkn, security.getWkn()))
            return null;

        return security;
    }

    /** Returns null if several securities are equally plausible. */
    private static Security unique(Collection<Security> securities)
    {
        if (securities == null || securities.isEmpty())
            return null;

        var active = securities.stream().filter(s -> !s.isRetired()).toList();
        if (active.size() == 1)
            return active.get(0);

        return active.isEmpty() && securities.size() == 1 ? securities.iterator().next() : null;
    }

    private boolean doNotMatchIfGiven(String attribute1, String attribute2)
    {
        return attribute1 != null && attribute2 != null && !attribute1.equalsIgnoreCase(attribute2);
    }

    public boolean wasCreated(Security security)
    {
        return created.contains(security);
    }

    /** Empty unless the security is a placeholder. */
    public Optional<Ambiguity> getAmbiguity(Security security)
    {
        return Optional.ofNullable(ambiguities.get(security));
    }

    /**
     * Inserts {@link SecurityItem} which have been implicitly created by other
     * transactions.
     */
    public void addMissingSecurityItems(Map<Extractor, List<Item>> extractor2items)
    {
        Set<Security> available = new HashSet<>();
        available.addAll(client.getSecurities());

        extractor2items.values().stream().flatMap(List<Item>::stream).filter(i -> i instanceof SecurityItem)
                        .map(Item::getSecurity).forEach(available::add);

        for (Entry<Extractor, List<Item>> entry : extractor2items.entrySet())
        {
            // each group has its own page, which must ask for the security
            Set<Security> availableInGroup = new HashSet<>();
            entry.getValue().stream().filter(SecurityItem.class::isInstance).map(Item::getSecurity)
                            .forEach(availableInGroup::add);

            // copy list as we are potentially modifying it
            for (Item item : new ArrayList<>(entry.getValue()))
            {
                if (item instanceof SecurityItem || item.getSecurity() == null)
                    continue;

                var security = item.getSecurity();
                var isMissing = ambiguities.containsKey(security) ? availableInGroup.add(security)
                                : available.add(security);

                if (isMissing)
                    entry.getValue().add(new SecurityItem(security));
            }
        }

        extractor2items.values().stream().flatMap(List<Item>::stream)
                        .filter(SecurityItem.class::isInstance).map(SecurityItem.class::cast)
                        .forEach(item -> getAmbiguity(item.getSecurity()).ifPresent(item::setAmbiguity));
    }
}
