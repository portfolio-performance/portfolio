package name.abuchen.portfolio.snapshot.security;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;

import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.money.CurrencyConverter;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.MutableMoney;
import name.abuchen.portfolio.snapshot.SecurityPosition;
import name.abuchen.portfolio.snapshot.security.BaseSecurityPerformanceRecord.Periodicity;
import name.abuchen.portfolio.util.Dates;

/* package */class DividendCalculation extends Calculation
{
    public record DividendCalculationResult(Money sum, LocalDate lastDividendPayment, int numOfEvents,
                    Periodicity periodicity, double rateOfReturnPerYear)
    {
    }

    /**
     * A dividend payment.
     */
    private static class Payment
    {
        /**
         * Amount of the payment.
         */
        public final Money amount;
        /**
         * Date of the payment.
         */
        public final LocalDate date;
        /**
         * Year of the payment.
         */
        public final int year;
        /**
         * Rate of return for this payment. NaN if there is no moving average
         * cost.
         */
        public final double rateOfReturn;
        /**
         * Market value in term currency at the payment date. Only set if there
         * is no moving average cost, 0 if there is no quote either.
         */
        public final long marketValue;
        public final Object owner;
        /**
         * Number of shares the dividend is paid for.
         */
        public final long shares;
        /**
         * Number of shares held at the payment date. The moving average cost
         * covers only these.
         */
        public final long sharesHeld;

        /**
         * Constructs an instance.
         *
         * @param converter
         *            currency converter
         * @param t
         *            {@link DividendTransaction}
         * @param security
         *            {@link Security}
         */
        public Payment(CurrencyConverter converter, CalculationLineItem.DividendPayment t, Security security)
        {
            this.amount = t.getGrossValue().with(converter.at(t.getDateTime()));
            LocalDateTime time = t.getDateTime();
            this.year = time.getYear();
            this.date = time.toLocalDate();
            this.owner = t.getOwner();
            this.shares = t.getTransaction().map(Transaction::getShares).orElse(0L);
            this.sharesHeld = t.getTotalShares();

            // try to set rate of return, default is NaN
            double rr = Double.NaN;
            long value = 0;
            if (security != null)
            {
                // calculate the rate of return, but do NOT use the method on
                // the DividendPayment class. Why? The DividendPayment looks
                // only at the payment, but the payment might only be for a
                // partial position (for example if the security is held in
                // multiple accounts). The moving average cost is always the
                // total costs.

                Money movingAverageCost = t.getMovingAverageCost();
                if (movingAverageCost != null && !movingAverageCost.isZero())
                {
                    // Use converted amount (in term currency) instead of raw amount (in transaction currency)
                    // to ensure both values are in the same currency for correct calculation
                    rr = this.amount.getAmount() / (double) movingAverageCost.getAmount();
                }
                else
                {
                    // the position was sold before the payment, for example
                    // between ex-date and payment date
                    value = marketValueAtPayment(converter, t, security);
                }
            }
            this.rateOfReturn = rr;
            this.marketValue = value;
        }

        private long marketValueAtPayment(CurrencyConverter converter, CalculationLineItem.DividendPayment t,
                        Security security)
        {
            var value = SecurityPosition.calculateValue(shares, security.getSecurityPrice(date));

            var currencyCode = security.getCurrencyCode() != null ? security.getCurrencyCode()
                            : amount.getCurrencyCode();
            return Money.of(currencyCode, value).with(converter.at(t.getDateTime())).getAmount();
        }
    }

    private final List<Payment> payments = new ArrayList<>();
    private Periodicity periodicity;
    private MutableMoney sum;
    private double rateOfReturnPerYear;

    @Override
    public void finish(CurrencyConverter converter, List<CalculationLineItem> lineItems)
    {
        // no payments result in no periodicity
        if (payments.isEmpty())
        {
            this.periodicity = Periodicity.NONE;
            return;
        }

        // default is unknown periodicity
        this.periodicity = Periodicity.UNKNOWN;

        // first sort
        Collections.sort(payments, (r, l) -> r.date.compareTo(l.date));

        // get first and last payment
        LocalDate firstPayment = payments.get(0).date;
        LocalDate lastPayment = payments.get(payments.size() - 1).date;

        int significantCount = 0;
        int insignificantYears = 0;
        double sumRateOfReturn = 0;

        var sharesPerDay = sumPerDay(p -> p.shares);
        var marketValuePerDay = sumPerDay(p -> p.marketValue);

        // first calc total sum of all payments
        for (Payment p : payments)
        {
            // add to total sum
            sum.add(p.amount);

            if (!Double.isNaN(p.rateOfReturn))
            {
                // shares sold between ex-date and payment date receive the
                // dividend, but are no longer part of the cost
                long sharesPaid = sharesPerDay.get(p.date);
                sumRateOfReturn += sharesPaid > p.sharesHeld ? p.rateOfReturn * p.sharesHeld / sharesPaid
                                : p.rateOfReturn;
            }
            else if (p.marketValue != 0)
                sumRateOfReturn += p.amount.getAmount() / (double) marketValuePerDay.get(p.date);
        }

        int years = 0;

        // now walk through individual years
        for (int year = firstPayment.getYear(); year <= lastPayment.getYear(); year++)
        {
            years++;
            int countPerYear = 0;
            long sumPerYear = 0;
            LocalDate lastDate = null;

            // first calc sum only for this year
            for (Payment p : payments)
            {
                if (p.year == year)
                {
                    countPerYear++;
                    sumPerYear += p.amount.getAmount();
                }
            }

            // skip years with no dividend payments
            if (countPerYear == 0)
            {
                insignificantYears++;
                continue;
            }

            // calc expected amount for this year
            double expectedAmount = sumPerYear / (double) countPerYear;

            // then calc significance
            for (Payment p : payments)
            {
                if (p.year == year)
                {
                    // check if dividend contributes the expected amount (if
                    // it is not a very small extraordinary payment below 30% of
                    // the expected one)
                    double significance = p.amount.getAmount() / expectedAmount;
                    if (significance > 0.3)
                    {
                        // check, if dividends were recorded for multiple
                        // accounts at the same date
                        if (lastDate == null || !p.date.equals(lastDate))
                        {
                            significantCount++;
                        }
                    }
                    lastDate = p.date;
                }
            }
        }

        this.rateOfReturnPerYear = sumRateOfReturn / years;

        // determine periodicity?
        if (significantCount > 0)
        {
            // days in current time range
            int days = Dates.daysBetween(firstPayment, lastPayment) - (insignificantYears * 365);
            long daysBetweenPayments = Math.round(days / (double) (significantCount - 1));

            // just check payments inbetween one year
            if (daysBetweenPayments < 430)
            {
                if (daysBetweenPayments > 270)
                {
                    this.periodicity = Periodicity.ANNUAL;
                }
                else if (daysBetweenPayments > 130)
                {
                    this.periodicity = Periodicity.SEMIANNUAL;
                }
                else if (daysBetweenPayments > 60)
                {
                    this.periodicity = Periodicity.QUARTERLY;
                }
                else if (daysBetweenPayments > 20)
                {
                    this.periodicity = Periodicity.MONTHLY;
                }
            }
        }
    }

    /**
     * Counts the value once per account and day, because several distributions
     * (e.g. a regular and a special dividend) relate to the same shares.
     */
    private Map<LocalDate, Long> sumPerDay(ToLongFunction<Payment> value)
    {
        var perAccount = new HashMap<LocalDate, Map<Object, Long>>();
        for (Payment p : payments)
            perAccount.computeIfAbsent(p.date, d -> new HashMap<>()).merge(p.owner, value.applyAsLong(p), Math::max);

        return perAccount.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                        e -> e.getValue().values().stream().mapToLong(Long::longValue).sum()));
    }

    public DividendCalculationResult getResult()
    {
        return new DividendCalculationResult(sum.toMoney(), getLastDividendPayment(), payments.size(), periodicity,
                        rateOfReturnPerYear);
    }

    public LocalDate getLastDividendPayment()
    {
        return payments.isEmpty() ? null : payments.get(payments.size() - 1).date;
    }

    public int getNumOfEvents()
    {
        return payments.size();
    }

    public List<Payment> getPayments()
    {
        return payments;
    }

    public Periodicity getPeriodicity()
    {
        return periodicity;
    }

    public double getRateOfReturnPerYear()
    {
        return rateOfReturnPerYear;
    }

    public Money getSum()
    {
        return sum.toMoney();
    }

    @Override
    public void setTermCurrency(String termCurrency)
    {
        super.setTermCurrency(termCurrency);
        this.sum = MutableMoney.of(termCurrency);
    }

    @Override
    public void visit(CurrencyConverter converter, CalculationLineItem.DividendPayment t)
    {
        // construct new payment and add it to the list
        payments.add(new Payment(converter, t, getSecurity()));
    }
}
