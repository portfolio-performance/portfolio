package name.abuchen.portfolio.snapshot.advancelumpsum;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.PortfolioTransferEntry;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityEvent.DividendEvent;
import name.abuchen.portfolio.model.SecurityPrice;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.model.TransactionOwner;
import name.abuchen.portfolio.model.TransactionPair;
import name.abuchen.portfolio.money.CurrencyConverter;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.MoneyCollectors;
import name.abuchen.portfolio.money.Quote;
import name.abuchen.portfolio.money.Values;

/**
 * Estimates the German Vorabpauschale (§ 18 InvStG) per portfolio and security
 * for one calendar year. Only securities with a partial exemption attribute
 * (Teilfreistellung) are treated as investment funds. The calculation does not
 * create any transactions. Stored fund dividend events can supplement bookings
 * for distributions paid while the client was not entitled to them.
 */
public class AdvanceLumpSumCalculation
{
    public record Item(Portfolio portfolio, Security security, long shares, double partialExemption,
                    Quote priceStart, Quote priceEnd, LocalDate priceStartDate, LocalDate priceEndDate,
                    Quote distributionsPerShare, Quote baseYieldPerShare,
                    Quote advanceLumpSumPerShare, Money advanceLumpSum, Money taxableAmount, Money usedLoss,
                    Money usedExemption, Money tax, boolean hasMissingPrices, boolean hasOutdatedPrices,
                    boolean hasUnresolvedDistributions, boolean hasMissingExchangeRates)
    {
        private Item withDeductions(Money taxableAmount, Money usedLoss, Money usedExemption, Money tax)
        {
            return new Item(portfolio, security, shares, partialExemption, priceStart, priceEnd, priceStartDate,
                            priceEndDate, distributionsPerShare, baseYieldPerShare, advanceLumpSumPerShare,
                            advanceLumpSum, taxableAmount, usedLoss, usedExemption, tax, hasMissingPrices,
                            hasOutdatedPrices, hasUnresolvedDistributions, hasMissingExchangeRates);
        }
    }

    public record Result(List<Item> items)
    {
        public Map<Portfolio, List<Item>> getItemsByPortfolio()
        {
            return items.stream().collect(
                            Collectors.groupingBy(Item::portfolio, LinkedHashMap::new, Collectors.toList()));
        }

        public Money total(Function<Item, Money> value)
        {
            return items.stream().map(value).collect(MoneyCollectors.sum(CurrencyUnit.EUR));
        }
    }

    /** factor according to § 18 Abs. 1 Satz 2 InvStG */
    private static final BigDecimal BASE_YIELD_FACTOR = new BigDecimal("0.7"); //$NON-NLS-1$

    private static final BigDecimal TWELVE = BigDecimal.valueOf(12);
    private static final MathContext MC = MathContext.DECIMAL64;

    /** brokers may credit the same distribution on different days */
    private static final int AMBIGUOUS_PAYMENT_WINDOW_DAYS = 31;

    /**
     * Prices further away from the turn of the year or the valuation date
     * likely differ from the redemption prices the bank uses.
     */
    private static final int MAX_PRICE_DISTANCE_DAYS = 14;

    private record Lot(LocalDate acquired, long shares)
    {
    }

    private record Distributions(BigDecimal perShare, boolean unresolved, boolean missingRates)
    {
    }

    private final Client client;
    private final CurrencyConverter converter;

    public AdvanceLumpSumCalculation(Client client, CurrencyConverter converter)
    {
        this.client = client;
        this.converter = converter.with(CurrencyUnit.EUR);
    }

    /**
     * @param taxRate
     *            tax rate as fraction, e.g. 0.26375
     * @param valuationDate
     *            cutoff for transactions and end prices, capped at the end of
     *            the year
     */
    public Result calculate(BaseInterestRate baseInterestRate, BigDecimal taxRate, LocalDate valuationDate,
                    Map<Portfolio, Long> lossBalances, Map<Portfolio, Long> exemptionOrders)
    {
        var items = new ArrayList<Item>();

        var attribute = client.getSettings().getOptionalPartialExemptionAttributeType().orElse(null);
        if (attribute == null)
            return new Result(items);

        var yearEnd = LocalDate.of(baseInterestRate.year(), 12, 31);
        var cutoff = valuationDate.isAfter(yearEnd) ? yearEnd : valuationDate;
        var itemsByPortfolio = new HashMap<Portfolio, List<Item>>();

        var securities = new ArrayList<>(client.getSecurities());
        securities.sort(new Security.ByName());
        for (var security : securities)
        {
            if (!(security.getAttributes().get(attribute) instanceof Double partialExemption))
                continue;

            for (var item : calculate(security, partialExemption, baseInterestRate, taxRate, cutoff))
                itemsByPortfolio.computeIfAbsent(item.portfolio(), p -> new ArrayList<>()).add(item);
        }

        for (var portfolio : client.getPortfolios())
        {
            var portfolioItems = itemsByPortfolio.getOrDefault(portfolio, List.of());
            applyDeductions(portfolioItems, lossBalances.getOrDefault(portfolio, 0L),
                            exemptionOrders.getOrDefault(portfolio, 0L), taxRate);
            items.addAll(portfolioItems);
        }

        return new Result(items);
    }

    private List<Item> calculate(Security security, double partialExemption, BaseInterestRate baseInterestRate,
                    BigDecimal taxRate, LocalDate cutoff)
    {
        var year = baseInterestRate.year();
        var transactions = new ArrayList<TransactionPair<PortfolioTransaction>>();
        var bookings = new ArrayList<TransactionPair<AccountTransaction>>();
        for (var pair : security.getTransactions(client))
        {
            if (dateOf(pair.getTransaction()).isAfter(cutoff))
                continue;

            pair.withPortfolioTransaction().ifPresent(transactions::add);
            // § 18 Abs. 1 InvStG counts distributions paid within the calendar year.
            pair.withAccountTransaction() //
                            .filter(p -> p.getTransaction().getType() == AccountTransaction.Type.DIVIDENDS)
                            .filter(p -> dateOf(p.getTransaction()).getYear() == year)
                            .filter(p -> !p.getTransaction().getGrossValue().isZero()) //
                            .ifPresent(bookings::add);
        }

        var holdings = new TreeMap<LocalDate, Long>();
        var lotsByPortfolio = collectLots(transactions, holdings);
        lotsByPortfolio.values().removeIf(lots -> lots.stream().allMatch(lot -> lot.shares() == 0));
        if (lotsByPortfolio.isEmpty())
            return List.of();

        var distributions = distributionsPerShare(security, year, cutoff, bookings, holdings);
        return lotsByPortfolio.entrySet().stream().map(e -> calculate((Portfolio) e.getKey(), security, e.getValue(),
                        partialExemption, baseInterestRate, taxRate, cutoff, distributions)).toList();
    }

    /** Banks use the exemption order only once the losses are exhausted. */
    private static void applyDeductions(List<Item> items, long lossBalance, long exemptionOrder, BigDecimal taxRate)
    {
        var remainingLoss = lossBalance;
        var remainingExemption = exemptionOrder;
        for (var index = 0; index < items.size() && (remainingLoss > 0 || remainingExemption > 0); index++)
        {
            var item = items.get(index);
            var taxable = item.taxableAmount().getAmount();
            if (taxable <= 0)
                continue;

            var usedLoss = Math.min(remainingLoss, taxable);
            remainingLoss -= usedLoss;
            var usedExemption = Math.min(remainingExemption, taxable - usedLoss);
            remainingExemption -= usedExemption;
            var net = taxable - usedLoss - usedExemption;
            var tax = BigDecimal.valueOf(net, Values.Amount.precision()).multiply(taxRate, MC);

            items.set(index, item.withDeductions(Money.of(CurrencyUnit.EUR, net), Money.of(CurrencyUnit.EUR, usedLoss),
                            Money.of(CurrencyUnit.EUR, usedExemption), toMoney(tax)));
        }
    }

    /**
     * Returns the remaining lots per portfolio and fills the given map with the
     * total shares held at the end of each transaction date.
     */
    private static Map<TransactionOwner<?>, List<Lot>> collectLots(
                    List<TransactionPair<PortfolioTransaction>> transactions, NavigableMap<LocalDate, Long> holdings)
    {
        Comparator<TransactionPair<PortfolioTransaction>> byDate = Comparator
                        .comparing(pair -> pair.getTransaction().getDateTime());
        transactions.sort(byDate.thenComparingInt(pair -> switch (pair.getTransaction().getType())
        {
            case BUY, DELIVERY_INBOUND, TRANSFER_IN -> 0;
            case TRANSFER_OUT -> 1;
            case SELL, DELIVERY_OUTBOUND -> 2;
        }));

        var answer = new HashMap<TransactionOwner<?>, List<Lot>>();
        for (var pair : transactions)
        {
            var tx = pair.getTransaction();
            var isPurchase = tx.getType().isPurchase();
            var previous = holdings.isEmpty() ? 0L : holdings.lastEntry().getValue();
            holdings.put(dateOf(tx), previous + (isPurchase ? tx.getShares() : -tx.getShares()));

            var lots = answer.computeIfAbsent(pair.getOwner(), p -> new ArrayList<>());
            if (!isPurchase)
            {
                var removed = remove(lots, tx.getShares());
                if (tx.getCrossEntry() instanceof PortfolioTransferEntry entry)
                {
                    var target = answer.computeIfAbsent(entry.getTargetPortfolio(), p -> new ArrayList<>());
                    target.addAll(removed);
                    target.sort(Comparator.comparing(Lot::acquired));
                }
            }
            // lots are moved with the original acquisition date when
            // processing the outbound side of the transfer
            else if (!(tx.getCrossEntry() instanceof PortfolioTransferEntry))
            {
                lots.add(new Lot(dateOf(tx), tx.getShares()));
            }
        }
        return answer;
    }

    private static List<Lot> remove(List<Lot> lots, long shares)
    {
        var removed = new ArrayList<Lot>();
        var remaining = shares;

        while (remaining > 0 && !lots.isEmpty())
        {
            var lot = lots.removeFirst();
            var taken = Math.min(lot.shares(), remaining);
            removed.add(new Lot(lot.acquired(), taken));
            if (taken < lot.shares())
                lots.addFirst(new Lot(lot.acquired(), lot.shares() - taken));
            remaining -= taken;
        }

        return removed;
    }

    private Item calculate(Portfolio portfolio, Security security, List<Lot> lots, double partialExemption,
                    BaseInterestRate baseInterestRate, BigDecimal taxRate, LocalDate valuationDate,
                    Distributions paidDistributions)
    {
        var year = baseInterestRate.year();
        var startDate = LocalDate.of(year, 1, 1);
        var firstPrice = security.getPricesIncludingLatest().stream()
                        .filter(p -> !p.getDate().isBefore(startDate) && !p.getDate().isAfter(valuationDate))
                        .filter(p -> p.getValue() > 0).findFirst().orElse(null);
        var openingPrice = openingPrice(security, startDate, firstPrice);
        var lastPrice = security.getSecurityPrice(valuationDate);
        var hasMissingPrices = firstPrice == null || lastPrice.getDate().isBefore(startDate)
                        || lastPrice.getDate().isAfter(valuationDate) || lastPrice.getValue() <= 0;
        var hasOutdatedPrices = !hasMissingPrices && (isDistant(openingPrice.getDate(), startDate)
                        || isDistant(lastPrice.getDate(), valuationDate));
        var openingValue = convertPrice(security, openingPrice);
        var firstValue = openingPrice == firstPrice ? openingValue : convertPrice(security, firstPrice);
        var lastValue = convertPrice(security, hasMissingPrices ? null : lastPrice);
        var missingRates = openingValue.isEmpty() || firstValue.isEmpty() || lastValue.isEmpty()
                        || paidDistributions.missingRates();
        var priceStart = openingValue.orElse(BigDecimal.ZERO);
        var priceEnd = lastValue.orElse(BigDecimal.ZERO);
        var distributions = paidDistributions.perShare();

        var baseYield = BigDecimal.ZERO;
        var advanceLumpSumPerShare = BigDecimal.ZERO;

        if (baseInterestRate.rate().signum() > 0 && !hasMissingPrices && !missingRates
                        && !paidDistributions.unresolved())
        {
            baseYield = priceStart.multiply(baseInterestRate.rate(), MC).movePointLeft(2)
                            .multiply(BASE_YIELD_FACTOR, MC);

            // § 18 Abs. 1 Satz 3 InvStG uses two prices from the calendar year.
            var gain = priceEnd.subtract(firstValue.orElseThrow()).add(distributions).max(BigDecimal.ZERO);
            advanceLumpSumPerShare = baseYield.min(gain).subtract(distributions).max(BigDecimal.ZERO);
        }

        // § 18 Abs. 2 InvStG: reduced by one twelfth for each full month
        // preceding the month of acquisition
        var advanceLumpSum = BigDecimal.ZERO;
        for (var lot : lots)
        {
            var value = advanceLumpSumPerShare.multiply(BigDecimal.valueOf(lot.shares()), MC)
                            .movePointLeft(Values.Share.precision());

            if (lot.acquired().getYear() == year)
                value = value.multiply(BigDecimal.valueOf(13L - lot.acquired().getMonthValue()), MC).divide(TWELVE,
                                MC);

            advanceLumpSum = advanceLumpSum.add(value);
        }

        var taxable = advanceLumpSum.multiply(BigDecimal.ONE.subtract(BigDecimal.valueOf(partialExemption)), MC);
        var tax = taxable.multiply(taxRate, MC);

        var shares = lots.stream().mapToLong(Lot::shares).sum();
        var zero = Money.of(CurrencyUnit.EUR, 0);
        return new Item(portfolio, security, shares, partialExemption, toQuote(priceStart), toQuote(priceEnd),
                        openingPrice != null ? openingPrice.getDate() : null,
                        hasMissingPrices ? null : lastPrice.getDate(), toQuote(distributions), toQuote(baseYield),
                        toQuote(advanceLumpSumPerShare), toMoney(advanceLumpSum), toMoney(taxable), zero, zero,
                        toMoney(tax), hasMissingPrices, hasOutdatedPrices, paidDistributions.unresolved(),
                        missingRates);
    }

    /**
     * Prefers the last price of the previous year unless the first price of the
     * year is the better match for the beginning of the year.
     */
    private static SecurityPrice openingPrice(Security security, LocalDate startDate, SecurityPrice firstPrice)
    {
        var previous = security.getSecurityPrice(startDate.minusDays(1));
        if (previous.getDate().getYear() != startDate.getYear() - 1 || previous.getValue() <= 0)
            return firstPrice;
        if (firstPrice == null)
            return previous;

        var isFirstPriceCloser = firstPrice.getDate().equals(startDate)
                        || (isDistant(previous.getDate(), startDate) && !isDistant(firstPrice.getDate(), startDate));
        return isFirstPriceCloser ? firstPrice : previous;
    }

    private static boolean isDistant(LocalDate date, LocalDate reference)
    {
        return Math.abs(ChronoUnit.DAYS.between(date, reference)) > MAX_PRICE_DISTANCE_DAYS;
    }

    private Optional<BigDecimal> convertPrice(Security security, SecurityPrice price)
    {
        if (price == null)
            return Optional.of(BigDecimal.ZERO);
        return convert(price.getDate(), security.getCurrencyCode(), price.getValue(), Values.Quote.precision());
    }

    private Optional<BigDecimal> convert(LocalDate date, Money amount)
    {
        return convert(date, amount.getCurrencyCode(), amount.getAmount(), Values.Amount.precision());
    }

    private Optional<BigDecimal> convert(LocalDate date, String currency, long amount, int precision)
    {
        return converter.findRate(date, currency)
                        .map(r -> r.getValue().multiply(BigDecimal.valueOf(amount)).setScale(0, RoundingMode.HALF_DOWN)
                                        .movePointLeft(precision));
    }

    private Distributions distributionsPerShare(Security security, int year, LocalDate cutoff,
                    List<TransactionPair<AccountTransaction>> bookings, NavigableMap<LocalDate, Long> holdings)
    {
        record DistributionDate(LocalDate date, boolean exDate)
        {
        }

        record Payment(TransactionOwner<?> account, LocalDate date, BigDecimal amount, long shares)
        {
        }

        record AccountShares(TransactionOwner<?> account, long shares)
        {
        }

        // A booking without an ex-date can join a same-day booking with an
        // ex-date, but only if that date identifies a single distribution.
        var exDatesByPaymentDate = new HashMap<LocalDate, Optional<LocalDate>>();
        for (var booking : bookings)
        {
            var tx = booking.getTransaction();
            if (tx.getExDate() != null)
                exDatesByPaymentDate.merge(dateOf(tx), Optional.of(tx.getExDate().toLocalDate()),
                                (a, b) -> a.equals(b) ? a : Optional.empty());
        }

        var paymentsByDate = new HashMap<DistributionDate, List<Payment>>();
        var missingRates = false;
        for (var booking : bookings)
        {
            var tx = booking.getTransaction();
            var paymentDate = dateOf(tx);
            var amount = convert(paymentDate, tx.getGrossValue());
            missingRates |= amount.isEmpty();

            var exDate = tx.getExDate() != null ? Optional.of(tx.getExDate().toLocalDate())
                            : exDatesByPaymentDate.getOrDefault(paymentDate, Optional.empty());
            paymentsByDate.computeIfAbsent(new DistributionDate(exDate.orElse(paymentDate), exDate.isPresent()),
                            d -> new ArrayList<>())
                            .add(new Payment(booking.getOwner(), paymentDate, amount.orElse(BigDecimal.ZERO),
                                            tx.getShares()));
        }

        var answer = BigDecimal.ZERO;
        var unresolved = false;
        for (var entry : paymentsByDate.entrySet())
        {
            var key = entry.getKey();
            var payments = entry.getValue();
            var accounts = payments.stream().map(Payment::account).toList();
            // Without an ex-date, a nearby booking of another account may
            // belong to the same distribution.
            var ambiguous = !key.exDate() && paymentsByDate.values().stream().flatMap(List::stream)
                            .anyMatch(p -> !accounts.contains(p.account()) && isNearby(key.date(), p.date()));

            var holding = holdings.floorEntry(key.exDate() ? key.date().minusDays(1) : key.date());
            long held = holding == null ? 0 : holding.getValue();
            // An account can book several components of a distribution for the
            // same shares, or one booking per portfolio sharing the account.
            long distinctShares = payments.stream().map(p -> new AccountShares(p.account(), p.shares())).distinct()
                            .mapToLong(AccountShares::shares).sum();
            var useHeld = distinctShares == held || payments.stream().anyMatch(p -> p.shares() <= 0);
            long shares = useHeld ? held : payments.stream().mapToLong(Payment::shares).sum();
            if (ambiguous || shares <= 0)
            {
                unresolved = true;
                continue;
            }

            var amount = payments.stream().map(Payment::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
            answer = answer.add(amount.multiply(Values.Share.getBigDecimalFactor()).divide(BigDecimal.valueOf(shares),
                            MC));
        }

        for (var event : unbookedDistributions(security, year, cutoff, bookings, holdings))
        {
            var amount = convert(event.getPaymentDate(), event.getAmount());
            missingRates |= amount.isEmpty();
            answer = answer.add(amount.orElse(BigDecimal.ZERO));
        }

        return new Distributions(unresolved || missingRates ? BigDecimal.ZERO : answer, unresolved, missingRates);
    }

    private static List<DividendEvent> unbookedDistributions(Security security, int year, LocalDate cutoff,
                    List<TransactionPair<AccountTransaction>> bookings, NavigableMap<LocalDate, Long> holdings)
    {
        var candidates = new HashMap<LocalDate, Optional<DividendEvent>>();
        for (var event : security.getEvents())
        {
            if (!(event instanceof DividendEvent dividend) || dividend.getDate() == null
                            || dividend.getPaymentDate() == null || dividend.getAmount() == null
                            || dividend.getAmount().getAmount() <= 0)
                continue;

            var exDate = dividend.getDate();
            var paymentDate = dividend.getPaymentDate();
            if (paymentDate.getYear() != year || paymentDate.isAfter(cutoff) || exDate.isAfter(paymentDate))
                continue;

            var holding = holdings.lowerEntry(exDate);
            if (holding != null && holding.getValue() != 0)
                continue;

            // Sources can report the same event twice; skip conflicting ones.
            candidates.merge(exDate, Optional.of(dividend), (a, b) -> a.filter(
                            d -> d.getPaymentDate().equals(paymentDate) && d.getAmount().equals(dividend.getAmount())));
        }

        return candidates.values().stream().flatMap(Optional::stream)
                        .filter(event -> bookings.stream().noneMatch(b -> couldMatch(event, b.getTransaction())))
                        .toList();
    }

    private static boolean couldMatch(DividendEvent event, AccountTransaction booking)
    {
        if (booking.getExDate() != null)
            return event.getDate().equals(booking.getExDate().toLocalDate());

        return isNearby(event.getPaymentDate(), dateOf(booking));
    }

    private static boolean isNearby(LocalDate date, LocalDate other)
    {
        return Math.abs(ChronoUnit.DAYS.between(date, other)) <= AMBIGUOUS_PAYMENT_WINDOW_DAYS;
    }

    private static LocalDate dateOf(Transaction transaction)
    {
        return transaction.getDateTime().toLocalDate();
    }

    private static Quote toQuote(BigDecimal value)
    {
        return Quote.of(CurrencyUnit.EUR, toLong(value, Values.Quote.precision()));
    }

    private static Money toMoney(BigDecimal value)
    {
        return Money.of(CurrencyUnit.EUR, toLong(value, Values.Amount.precision()));
    }

    private static long toLong(BigDecimal value, int precision)
    {
        return value.movePointRight(precision).setScale(0, RoundingMode.HALF_UP).longValue();
    }
}
