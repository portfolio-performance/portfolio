package name.abuchen.portfolio.rest.internal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.google.gson.JsonElement;

import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.SecurityPrice;

/**
 * Historical closing prices and optional latest intraday quote of a single
 * instrument, expressed in the instrument's own currency.
 */
public final class PricesHandler
{
    private PricesHandler()
    {
    }

    public static JsonElement list(Client client, String uuid, String startDateParam, String endDateParam,
                    String limitParam)
    {
        // resolve the resource before validating query parameters
        var security = SecuritiesHandler.find(client, uuid);

        var errors = new ArrayList<ApiException.FieldError>();

        var startDate = startDateParam == null ? null : CalcParams.date("startDate", startDateParam, errors); //$NON-NLS-1$
        var endDate = endDateParam == null ? null : CalcParams.date("endDate", endDateParam, errors); //$NON-NLS-1$

        if (startDate != null && endDate != null && startDate.isAfter(endDate))
            errors.add(new ApiException.FieldError("endDate", "invalid-range", //$NON-NLS-1$ //$NON-NLS-2$
                            "endDate must not be before startDate")); //$NON-NLS-1$

        var limit = parseLimit(limitParam, errors);

        if (!errors.isEmpty())
            throw ApiException.badRequest(errors);

        var matching = filterPrices(security.getPrices(), startDate, endDate);
        var totalCount = matching.size();
        var items = limit != null && totalCount > limit ? matching.subList(totalCount - limit, totalCount) : matching;

        return EntityJson.prices(security, items, totalCount);
    }

    private static Integer parseLimit(String value, List<ApiException.FieldError> errors)
    {
        if (value == null)
            return null;

        try
        {
            var parsed = Integer.parseInt(value);
            if (parsed > 0)
                return parsed;
        }
        catch (NumberFormatException e)
        {
            // reported below
        }

        errors.add(new ApiException.FieldError("limit", "invalid-value", //$NON-NLS-1$ //$NON-NLS-2$
                        "limit must be a positive integer")); //$NON-NLS-1$
        return null;
    }

    /* package */ static List<SecurityPrice> filterPrices(List<SecurityPrice> prices, LocalDate startDate,
                    LocalDate endDate)
    {
        var matching = new ArrayList<SecurityPrice>();
        LocalDate previous = null;
        var sorted = true;

        for (var price : prices)
        {
            if (price == null || price.getDate() == null)
                continue;
            var date = price.getDate();
            if (startDate != null && date.isBefore(startDate))
                continue;
            if (endDate != null && date.isAfter(endDate))
                continue;
            if (previous != null && date.isBefore(previous))
                sorted = false;
            previous = date;
            matching.add(price);
        }

        if (!sorted)
            matching.sort(Comparator.comparing(SecurityPrice::getDate));

        return matching;
    }
}
