package name.abuchen.portfolio.rest.internal;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.money.CurrencyConverterImpl;
import name.abuchen.portfolio.money.ExchangeRateProviderFactory;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.snapshot.PerformanceIndex;
import name.abuchen.portfolio.util.Interval;

/**
 * How the assets of a file and its time-weighted return developed: the daily
 * series behind the performance report, thinned out to one point per step.
 */
public final class PerformanceSeriesHandler
{
    private enum Step
    {
        DAY, WEEK, MONTH;

        /** the last day of the step this day belongs to */
        LocalDate end(LocalDate day)
        {
            return switch (this)
            {
                case DAY -> day;
                case WEEK -> day.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
                case MONTH -> day.with(TemporalAdjusters.lastDayOfMonth());
            };
        }
    }

    /** a day of the series, and the first day after the point before it */
    private record Point(int index, int since)
    {
    }

    private PerformanceSeriesHandler()
    {
    }

    public static JsonElement list(Client client, String fileId, ExchangeRateProviderFactory factory,
                    String openingDateParam, String closingDateParam, String stepParam, String currencyParam,
                    String cursorParam, String limitParam)
    {
        var errors = new ArrayList<ApiException.FieldError>();
        var today = LocalDate.now();

        var openingDate = CalcParams.openingDate(openingDateParam, errors);
        var closingDate = CalcParams.closingDate(closingDateParam, today, errors);
        var step = step(stepParam, errors);
        var currency = CalcParams.reportingCurrency(client, currencyParam, errors);
        CalcParams.requireRange(openingDate, closingDate, errors);

        // the step decides which days there are, the currency only what they say
        var scope = "series|file=" + (fileId == null ? "" : fileId) + "|openingDate=" + openingDate //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                        + "|closingDate=" + closingDate + "|step=" + step; //$NON-NLS-1$ //$NON-NLS-2$
        var paging = Paging.parse(Paging.Kind.SERIES, scope, cursorParam, limitParam, errors);

        if (!errors.isEmpty())
            throw ApiException.badRequest(errors);

        var conversions = new ConversionRecorder(factory, today);
        var converter = conversions.wrap(new CurrencyConverterImpl(factory, currency));

        // a period that opens today or later has no day to measure
        var index = CalcParams.hasAPast(openingDate, today) ? PerformanceIndex.forClient(client, converter,
                        Interval.of(openingDate, closingDate).capEnd(today), new ArrayList<>()) : null;

        var json = new JsonObject();
        json.addProperty("openingDate", openingDate.toString()); //$NON-NLS-1$
        json.addProperty("closingDate", closingDate.toString()); //$NON-NLS-1$
        json.addProperty("timeWeightedUntil", CalcParams.timeWeightedUntil(closingDate, today).toString()); //$NON-NLS-1$
        json.addProperty("reportingCurrency", currency); //$NON-NLS-1$
        json.addProperty("step", step.name().toLowerCase(Locale.ROOT)); //$NON-NLS-1$

        var measured = index != null && PerformanceHandler.heldAnything(index);
        paging.apply(Paging.Kind.SERIES, json, "items", index == null ? List.of() : points(index.getDates(), step), //$NON-NLS-1$
                        point -> index.getDates()[point.index()].toString(),
                        point -> pointJson(index, point, currency, measured));
        FxWarnings.attach(json, conversions);
        return json;
    }

    private static Step step(String param, List<ApiException.FieldError> errors)
    {
        if (param == null)
            return Step.MONTH;

        return switch (param)
        {
            case "day" -> Step.DAY; //$NON-NLS-1$
            case "week" -> Step.WEEK; //$NON-NLS-1$
            case "month" -> Step.MONTH; //$NON-NLS-1$
            default -> {
                errors.add(new ApiException.FieldError("step", "invalid-value", "step must be one of day, week, month")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                yield Step.MONTH;
            }
        };
    }

    /** the opening day, the last day of every step and the closing day */
    private static List<Point> points(LocalDate[] dates, Step step)
    {
        var points = new ArrayList<Point>();
        var since = 0;
        for (var ii = 0; ii < dates.length; ii++)
        {
            if (ii == 0 || ii == dates.length - 1 || step.end(dates[ii]).equals(dates[ii]))
            {
                points.add(new Point(ii, since));
                since = ii + 1;
            }
        }
        return points;
    }

    private static JsonObject pointJson(PerformanceIndex index, Point point, String currency, boolean measured)
    {
        // what moved on the opening day is part of the opening value
        var deposits = 0L;
        for (var ii = Math.max(1, point.since()); ii <= point.index(); ii++)
            deposits += index.getInboundTransferals()[ii] - index.getOutboundTransferals()[ii];

        var json = new JsonObject();
        json.addProperty("date", index.getDates()[point.index()].toString()); //$NON-NLS-1$
        json.add("totalAssets", EntityJson.toJson(Money.of(currency, index.getTotals()[point.index()]))); //$NON-NLS-1$
        json.add("netDeposits", EntityJson.toJson(Money.of(currency, deposits))); //$NON-NLS-1$
        json.add("ttwror", EntityJson.ratio( //$NON-NLS-1$
                        measured ? index.getAccumulatedPercentage()[point.index()] : Double.NaN));
        return json;
    }
}
