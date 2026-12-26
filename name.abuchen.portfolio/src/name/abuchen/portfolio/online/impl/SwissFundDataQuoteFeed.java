package name.abuchen.portfolio.online.impl;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URISyntaxException;
import java.text.MessageFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.JSONValue;

import name.abuchen.portfolio.Messages;
import name.abuchen.portfolio.model.LatestSecurityPrice;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.online.QuoteFeed;
import name.abuchen.portfolio.online.QuoteFeedData;
import name.abuchen.portfolio.util.WebAccess;

/**
 * Historical prices of Swiss funds published by SIX on Swiss Fund Data
 * (swissfunddata.ch). Many of these share classes are institutional and are
 * only shown to qualified investors, for example funds held via Swiss third
 * pillar providers. The share class is looked up by the ISIN of the
 * instrument.
 */
@SuppressWarnings("nls")
public class SwissFundDataQuoteFeed implements QuoteFeed
{
    public static final String ID = "SWISSFUNDDATA";

    private static final String HOST = "swissfunddata.ch";
    private static final String API_PATH = "/sfdpub/api/funds/";

    /**
     * The website asks for the investor category and stores the answer in
     * cookies. Without the qualified investor category, the data of
     * institutional share classes is not returned.
     */
    private static final String COOKIE = "investorType=qualified; consentAccepted=true";

    /**
     * The id of a share class is inserted into the path of the next request.
     */
    private static final Pattern SHARE_CLASS_ID = Pattern
                    .compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    /**
     * Values of the same day which differ less than this tolerance are the
     * same price with a different number of decimal places.
     */
    private static final double SAME_PRICE_TOLERANCE = 0.001;

    @Override
    public String getId()
    {
        return ID;
    }

    @Override
    public String getName()
    {
        return Messages.LabelSwissFundData;
    }

    @Override
    public QuoteFeedData previewHistoricalQuotes(Security security)
    {
        return getHistoricalQuotes(security, true);
    }

    @Override
    public QuoteFeedData getHistoricalQuotes(Security security, boolean collectRawResponse)
    {
        var isin = security.getIsin();
        if (isin == null || isin.isBlank())
            return QuoteFeedData.withError(new IOException(MessageFormat
                            .format(Messages.MsgErrorMissingIdentifierForSecurity, "ISIN", security.getName())));

        var data = new QuoteFeedData();

        try
        {
            var suggestions = request(API_PATH + "suggestions").addParameter("q", isin.trim());
            var suggestionsResponse = suggestions.get();
            if (collectRawResponse)
                data.addResponse(suggestions.getURL(), suggestionsResponse);

            var shareClassId = findShareClassId(suggestionsResponse, isin.trim());
            if (shareClassId.isEmpty())
            {
                data.addError(new IOException(MessageFormat.format(Messages.MsgErrorSwissFundDataNoPrices, isin)));
                return data;
            }

            var performance = request(API_PATH + shareClassId.get() + "/performance");
            if (security.getCurrencyCode() != null)
                performance.addParameter("currency", security.getCurrencyCode());
            var performanceResponse = performance.get();
            if (collectRawResponse)
                data.addResponse(performance.getURL(), performanceResponse);

            parsePrices(security, performanceResponse, data);
        }
        catch (IOException | URISyntaxException e)
        {
            data.addError(e);
        }

        return data;
    }

    private WebAccess request(String path)
    {
        return new WebAccess(HOST, path) //
                        .addHeader("Accept", "application/json") //
                        .addHeader("Cookie", COOKIE);
    }

    /* package */ static Optional<String> findShareClassId(String response, String isin)
    {
        var json = JSONValue.parse(response);
        if (!(json instanceof JSONObject root) || !(root.get("groups") instanceof JSONObject groups)
                        || !(groups.get("shareClasses") instanceof JSONArray shareClasses))
            return Optional.empty();

        for (Object item : shareClasses)
        {
            if (item instanceof JSONObject shareClass
                            && shareClass.get("shareClassIsin") instanceof String shareClassIsin
                            && isin.equalsIgnoreCase(shareClassIsin) && shareClass.get("id") instanceof String id
                            && SHARE_CLASS_ID.matcher(id).matches())
                return Optional.of(id);
        }

        return Optional.empty();
    }

    /* package */ static void parsePrices(Security security, String response, QuoteFeedData data)
    {
        var json = JSONValue.parse(response);
        if (!(json instanceof JSONObject root))
        {
            data.addError(new IOException(MessageFormat.format(Messages.MsgErrorSwissFundDataNoPrices,
                            security.getIsin())));
            return;
        }

        if (Boolean.TRUE.equals(root.get("isAccessRestricted")))
        {
            data.addError(new IOException(MessageFormat.format(Messages.MsgErrorSwissFundDataNoPrices,
                            security.getIsin())));
            return;
        }

        // for an unavailable currency, the service returns no prices but still
        // repeats the requested currency as the chosen one
        if (root.get("availableCurrencies") instanceof JSONArray currencies && !currencies.isEmpty()
                        && !currencies.contains(security.getCurrencyCode()))
        {
            var available = ((List<?>) currencies).stream().map(String::valueOf).collect(Collectors.joining(", "));
            data.addError(new IOException(MessageFormat.format(Messages.MsgErrorFeedCurrencyMismatch,
                            security.getName(), available, security.getCurrencyCode())));
            return;
        }

        if (!(root.get("historicalData") instanceof JSONArray historicalData) || historicalData.isEmpty())
        {
            data.addError(new IOException(MessageFormat.format(Messages.MsgErrorSwissFundDataNoPrices,
                            security.getIsin())));
            return;
        }

        // never store prices in another currency than the requested one
        var currency = root.get("chosenCurrency");
        if (!Objects.equals(security.getCurrencyCode(), currency))
        {
            data.addError(new IOException(MessageFormat.format(Messages.MsgErrorFeedCurrencyMismatch,
                            security.getName(), currency, security.getCurrencyCode())));
            return;
        }

        // the response may contain several values per day: the same price
        // with a different number of decimal places, and occasionally the
        // price in another currency
        var valuesPerDay = new TreeMap<LocalDate, List<BigDecimal>>();
        for (Object item : historicalData)
        {
            // json-simple parses a number beyond the range of double as
            // infinity, which BigDecimal cannot represent
            if (!(item instanceof JSONArray entry) || entry.size() < 2
                            || !(entry.get(0) instanceof Number timestamp) || !(entry.get(1) instanceof Number number)
                            || !Double.isFinite(number.doubleValue()))
                continue;

            var date = Instant.ofEpochMilli(timestamp.longValue()).atZone(ZoneOffset.UTC).toLocalDate();
            var value = new BigDecimal(number.toString());
            if (value.signum() > 0)
                valuesPerDay.computeIfAbsent(date, d -> new ArrayList<>()).add(value);
        }

        // report an unknown format instead of silently returning no prices
        if (valuesPerDay.isEmpty())
        {
            data.addError(new IOException(MessageFormat.format(Messages.MsgErrorSwissFundDataNoPrices,
                            security.getIsin())));
            return;
        }

        BigDecimal previous = null;
        for (Map.Entry<LocalDate, List<BigDecimal>> day : valuesPerDay.entrySet())
        {
            var value = selectValue(day.getValue(), previous);

            var price = new LatestSecurityPrice(day.getKey(), Values.Quote.factorize(value.doubleValue()));
            price.setHigh(LatestSecurityPrice.NOT_AVAILABLE);
            price.setLow(LatestSecurityPrice.NOT_AVAILABLE);
            price.setVolume(LatestSecurityPrice.NOT_AVAILABLE);
            data.addPrice(price);

            previous = value;
        }
    }

    /**
     * Selects the price of a day out of several candidates. The value with the
     * most matching candidates wins: the price of the share class is usually
     * listed twice (rounded and precise), the price in another currency once.
     * On a tie, the value closest to the price of the previous day wins. Among
     * values that only differ by rounding, the most precise one is used. The
     * result does not depend on the order of the candidates.
     * <p>
     * The distance to the previous price alone is not sufficient: if the price
     * falls by more than half the difference between the currencies, the price
     * in the other currency is closer.
     */
    /* package */ static BigDecimal selectValue(List<BigDecimal> candidates, BigDecimal previous)
    {
        var selected = candidates.stream().min(Comparator //
                        .comparingLong((BigDecimal c) -> -candidates.stream().filter(o -> isSamePrice(o, c)).count())
                        .thenComparing(c -> previous != null ? c.subtract(previous).abs() : BigDecimal.ZERO)
                        .thenComparing(Comparator.naturalOrder())).orElseThrow();

        // compare with the selected value so that a chain of near-equal values
        // cannot drift beyond the tolerance
        return candidates.stream().filter(c -> isSamePrice(c, selected)).min(Comparator //
                        .comparingInt((BigDecimal c) -> -c.stripTrailingZeros().scale())
                        .thenComparing(c -> c.subtract(selected).abs()) //
                        .thenComparing(Comparator.naturalOrder())).orElse(selected);
    }

    private static boolean isSamePrice(BigDecimal a, BigDecimal b)
    {
        return a.subtract(b).abs().doubleValue() < SAME_PRICE_TOLERANCE;
    }
}
