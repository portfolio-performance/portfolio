package name.abuchen.portfolio.snapshot;

import static name.abuchen.portfolio.junit.PortfolioBuilder.amountOf;
import static name.abuchen.portfolio.junit.PortfolioBuilder.quoteOf;
import static name.abuchen.portfolio.junit.PortfolioBuilder.sharesOf;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.number.IsCloseTo.closeTo;
import static org.junit.Assert.assertThrows;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.junit.TestCurrencyConverter;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.CostMethod;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.PortfolioTransferEntry;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.TaxesAndFees;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.MonetaryException;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.MoneyCollectors;
import name.abuchen.portfolio.snapshot.ClientPerformanceSnapshot.CategoryType;
import name.abuchen.portfolio.snapshot.security.LazySecurityPerformanceRecord;
import name.abuchen.portfolio.snapshot.security.LazySecurityPerformanceSnapshot;
import name.abuchen.portfolio.snapshot.trades.Trade;
import name.abuchen.portfolio.snapshot.trades.TradeCollector;
import name.abuchen.portfolio.snapshot.trades.TradeCollectorException;
import name.abuchen.portfolio.util.Interval;

/**
 * Runs one small portfolio through all calculations (client, security, trades)
 * and compares the result with values worked out by hand:
 *
 * <pre>
 * 2020-06-01  deposit                        +10,000.00
 * 2020-07-01  buy  100 @ 40, fee 10           -4,010.00
 * 2020-12-31  start: 5,990 cash + 100 @ 50  = 10,990.00
 * 2021-03-01  buy   50 @ 60, fee 12           -3,012.00
 * 2021-06-01  dividend 150 gross, tax 30        +120.00
 * 2021-09-01  sell 120 @ 70, fee 20, tax 80   +8,300.00
 * 2021-12-31  deposit                         +5,000.00
 * 2022-06-01  account fee                        -15.00
 * 2022-12-31  end: 16,383 cash + 30 @ 80    = 18,783.00
 * </pre>
 *
 * The period has 2 x 365 days with the deposit exactly in the middle. The IRR
 * of the client is therefore the root of a quadratic equation.
 */
@SuppressWarnings("nls")
public class HandComputedPortfolioTest
{
    private enum Variation
    {
        NONE,
        /** same trades, booked in two parts that divide without rounding */
        SPLIT_TRADES,
        /** the remaining shares are moved to a second portfolio */
        TRANSFER,
        /** the 80.00 tax of the sale is booked as fee */
        SALE_TAX_AS_FEE,
        /** the dividend is missing */
        NO_DIVIDEND,
        /** 80.01 instead of 80.00 */
        LAST_PRICE_ONE_CENT_HIGHER
    }

    private static final double TOLERANCE = 1e-7;

    private static final LocalDate START = LocalDate.parse("2020-12-31");
    private static final LocalDate MIDDLE = LocalDate.parse("2021-12-31");
    private static final LocalDate END = LocalDate.parse("2022-12-31");
    private static final Interval PERIOD = Interval.of(START, END);

    private static Client createClient(Variation variation)
    {
        var client = new Client();

        var lastPrice = variation == Variation.LAST_PRICE_ONE_CENT_HIGHER ? 80.01 : 80;

        var security = new SecurityBuilder() //
                        .addPrice("2020-07-01", quoteOf(40)) //
                        .addPrice("2020-12-31", quoteOf(50)) //
                        .addPrice("2021-03-01", quoteOf(60)) //
                        .addPrice("2021-09-01", quoteOf(70)) //
                        .addPrice("2022-12-31", quoteOf(lastPrice)) //
                        .addTo(client);

        var accountBuilder = new AccountBuilder() //
                        .deposit_("2020-06-01", amountOf(10000)) //
                        .deposit_("2021-12-31", amountOf(5000)) //
                        .fees____("2022-06-01", amountOf(15));
        if (variation != Variation.NO_DIVIDEND)
            accountBuilder.dividend("2021-06-01", amountOf(120), amountOf(30), security);
        var account = accountBuilder.addTo(client);

        var portfolioBuilder = new PortfolioBuilder(account) //
                        .buy(security, "2020-07-01", sharesOf(100), amountOf(4010), amountOf(10), 0);

        switch (variation)
        {
            case SPLIT_TRADES -> portfolioBuilder
                            .buy(security, "2021-03-01", sharesOf(20), amountOf(1204.80), amountOf(4.80), 0)
                            .buy(security, "2021-03-01", sharesOf(30), amountOf(1807.20), amountOf(7.20), 0)
                            .sell(security, "2021-09-01", sharesOf(48), amountOf(3320), amountOf(8), amountOf(32))
                            .sell(security, "2021-09-01", sharesOf(72), amountOf(4980), amountOf(12), amountOf(48));
            case SALE_TAX_AS_FEE -> portfolioBuilder
                            .buy(security, "2021-03-01", sharesOf(50), amountOf(3012), amountOf(12), 0)
                            .sell(security, "2021-09-01", sharesOf(120), amountOf(8300), amountOf(100), 0);
            default -> portfolioBuilder.buy(security, "2021-03-01", sharesOf(50), amountOf(3012), amountOf(12), 0)
                            .sell(security, "2021-09-01", sharesOf(120), amountOf(8300), amountOf(20), amountOf(80));
        }

        var portfolio = portfolioBuilder.addTo(client);

        if (variation == Variation.TRANSFER)
            transfer(portfolio, new PortfolioBuilder(account).addTo(client), security, "2022-02-01", 30, 70);

        return client;
    }

    private static void transfer(Portfolio source, Portfolio target, Security security, String date, double shares,
                    double price)
    {
        var entry = new PortfolioTransferEntry(source, target);
        entry.setDate(LocalDate.parse(date).atStartOfDay());
        entry.setSecurity(security);
        entry.setShares(sharesOf(shares));
        entry.setAmount(amountOf(shares * price));
        entry.setCurrencyCode(CurrencyUnit.EUR);
        entry.insert();
    }

    private static Money eur(double amount)
    {
        return Money.of(CurrencyUnit.EUR, amountOf(amount));
    }

    private static ClientPerformanceSnapshot performance(Client client, Interval interval, boolean useFifo)
    {
        return new ClientPerformanceSnapshot(client, new TestCurrencyConverter(), interval, useFifo);
    }

    private static PerformanceIndex index(Client client, Interval interval)
    {
        var warnings = new ArrayList<Exception>();
        var index = PerformanceIndex.forClient(client, new TestCurrencyConverter(), interval, warnings);
        assertThat(warnings.toString(), warnings.isEmpty(), is(true));
        return index;
    }

    private static LazySecurityPerformanceRecord record(Client client)
    {
        return LazySecurityPerformanceSnapshot.create(client, new TestCurrencyConverter(), PERIOD)
                        .getRecord(client.getSecurities().get(0)).orElseThrow();
    }

    private static List<Trade> trades(Client client) throws TradeCollectorException
    {
        return new TradeCollector(client, new TestCurrencyConverter()).collect(client.getSecurities().get(0));
    }

    private static void assertClient(Client client)
    {
        var fifo = performance(client, PERIOD, true);

        assertThat(fifo.getValue(CategoryType.INITIAL_VALUE), is(eur(5990 + 100 * 50)));
        // sold: 100 @ 50 (value at start) + 20 @ 60
        assertThat(fifo.getValue(CategoryType.REALIZED_CAPITAL_GAINS), is(eur(8400 - 5000 - 1200)));
        assertThat(fifo.getValue(CategoryType.CAPITAL_GAINS), is(eur(30 * (80 - 60))));
        assertThat(fifo.getValue(CategoryType.EARNINGS), is(eur(150)));
        assertThat(fifo.getValue(CategoryType.FEES), is(eur(12 + 20 + 15)));
        assertThat(fifo.getValue(CategoryType.TAXES), is(eur(30 + 80)));
        assertThat(fifo.getValue(CategoryType.CURRENCY_GAINS), is(eur(0)));
        assertThat(fifo.getValue(CategoryType.TRANSFERS), is(eur(5000)));
        assertThat(fifo.getValue(CategoryType.FINAL_VALUE), is(eur(16383 + 30 * 80)));
        assertThat(fifo.getAbsoluteDelta(), is(eur(2793)));

        // average cost: (100 * 50 + 50 * 60) / 150 = 53.33 per share
        var movingAverage = performance(client, PERIOD, false);

        assertThat(movingAverage.getValue(CategoryType.REALIZED_CAPITAL_GAINS), is(eur(8400 - 6400)));
        assertThat(movingAverage.getValue(CategoryType.CAPITAL_GAINS), is(eur(2400 - 1600)));
        assertThat(movingAverage.getAbsoluteDelta(), is(eur(2793)));

        // 10,990 x^2 + 5,000 x = 18,783 with x = 1 + IRR
        var irr = (-5000 + Math.sqrt(5000d * 5000d + 4d * 10990d * 18783d)) / (2 * 10990d) - 1;
        assertThat(irr, closeTo(0.0994892, TOLERANCE));
        assertThat(fifo.getPerformanceIRR(), closeTo(irr, TOLERANCE));

        // before the deposit: 11,398 cash + 30 @ 70 = 13,498
        assertThat(index(client, PERIOD).getFinalAccumulatedPercentage(),
                        closeTo(13498d / 10990d * 18783d / (13498d + 5000d) - 1, TOLERANCE));
    }

    private static void assertSecurity(Client client)
    {
        var record = record(client);

        assertThat(record.getSharesHeld(), is(sharesOf(30)));
        assertThat(record.getMarketValue(), is(eur(2400)));

        // 30 of the 50 shares bought for 3,012
        assertThat(record.getCost(CostMethod.FIFO, TaxesAndFees.INCLUDED), is(eur(1807.20)));
        assertThat(record.getCost(CostMethod.FIFO, TaxesAndFees.NOT_INCLUDED), is(eur(1800)));
        // 30 of 150 shares with a total cost of 5,000 + 3,012
        assertThat(record.getCost(CostMethod.MOVING_AVERAGE, TaxesAndFees.INCLUDED), is(eur(1602.40)));
        assertThat(record.getCost(CostMethod.MOVING_AVERAGE, TaxesAndFees.NOT_INCLUDED), is(eur(1600)));

        assertThat(record.getSumOfDividends(), is(eur(150)));
        assertThat(record.getFees(), is(eur(12 + 20)));
        assertThat(record.getTaxes(), is(eur(30 + 80)));

        assertThat(record.getDelta(), is(eur(2400 + 8300 + 120 - 5000 - 3012)));
        assertThat(record.getDeltaPercent(), closeTo(2808d / 8012d, TOLERANCE));

        // before taxes and after fees
        assertThat(record.getTrueTimeWeightedRateOfReturn(), closeTo(9000d / (5000 + 3012) // purchase
                        * (9000 + 150) / 9000 // dividend
                        * (2100 + 8300 + 80) / 9000 // sale
                        * 2400 / 2100 - 1, TOLERANCE));

        // the IRR is the rate that discounts the payments (60, 152, 244 and 730
        // days after the start) to zero
        double growth = 1 + record.getIrr();
        assertThat(-5000 - 3012 / Math.pow(growth, 60 / 365d) //
                        + 150 / Math.pow(growth, 152 / 365d) //
                        + 8380 / Math.pow(growth, 244 / 365d) //
                        + 2400 / Math.pow(growth, 730 / 365d), closeTo(0, 0.001));
        assertThat(record.getIrr(), closeTo(0.4438345, TOLERANCE));
    }

    private static void assertTrades(Client client) throws TradeCollectorException
    {
        var trades = trades(client);

        // since the first purchase, i.e. 100 shares for 4,010 and 20 of 50
        // shares for 3,012
        assertThat(sum(trades.stream().filter(Trade::isClosed).map(Trade::getEntryValue)), is(eur(4010 + 1204.80)));
        assertThat(sum(trades.stream().filter(Trade::isClosed).map(Trade::getProfitLoss)),
                        is(eur(8300 - 4010 - 1204.80)));
        assertThat(sum(trades.stream().filter(Trade::isClosed).map(Trade::getProfitLossWithoutTaxesAndFees)),
                        is(eur(8400 - 4000 - 1200)));
        assertThat(sum(trades.stream().filter(t -> !t.isClosed()).map(Trade::getEntryValue)), is(eur(1807.20)));
        assertThat(sum(trades.stream().filter(t -> !t.isClosed()).map(Trade::getProfitLoss)),
                        is(eur(2400 - 1807.20)));
    }

    private static Money sum(Stream<Money> values)
    {
        return values.collect(MoneyCollectors.sum(CurrencyUnit.EUR));
    }

    @Test
    public void testHandComputedValues() throws TradeCollectorException
    {
        var client = createClient(Variation.NONE);

        assertClient(client);
        assertSecurity(client);
        assertTrades(client);

        var closed = trades(client).stream().filter(Trade::isClosed).toList();
        assertThat(closed.size(), is(1));
        assertThat(closed.get(0).getShares(), is(sharesOf(120)));
        // (100 * 427 days + 20 * 184 days) / 120 = 386.5
        assertThat(closed.get(0).getHoldingPeriod(), is(387L));
    }

    @Test
    public void testSplittingTradesDoesNotChangeAnything() throws TradeCollectorException
    {
        var client = createClient(Variation.SPLIT_TRADES);

        assertClient(client);
        assertSecurity(client);
        assertTrades(client);
    }

    @Test
    public void testTransferBetweenPortfoliosDoesNotChangeAnything() throws TradeCollectorException
    {
        var client = createClient(Variation.TRANSFER);
        assertThat(client.getPortfolios().get(1).getTransactions().size(), is(1));

        assertClient(client);
        assertSecurity(client);
        assertTrades(client);
    }

    @Test
    public void testPartsAddUpToChangeInValue()
    {
        for (var variation : Variation.values())
        {
            var client = createClient(variation);

            for (var useFifo : List.of(true, false))
            {
                var snapshot = performance(client, PERIOD, useFifo);

                assertThat(variation.name(), snapshot.getValue(CategoryType.INITIAL_VALUE) //
                                .add(snapshot.getValue(CategoryType.CAPITAL_GAINS))
                                .add(snapshot.getValue(CategoryType.REALIZED_CAPITAL_GAINS))
                                .add(snapshot.getValue(CategoryType.EARNINGS))
                                .subtract(snapshot.getValue(CategoryType.FEES))
                                .subtract(snapshot.getValue(CategoryType.TAXES))
                                .add(snapshot.getValue(CategoryType.CURRENCY_GAINS))
                                .add(snapshot.getValue(CategoryType.TRANSFERS)),
                                is(snapshot.getValue(CategoryType.FINAL_VALUE)));

                // only the account fee is not related to the security
                assertThat(variation.name(), snapshot.getAbsoluteDelta(),
                                is(record(client).getDelta().subtract(eur(15))));
            }
        }
    }

    @Test
    public void testConsecutivePeriodsAddUp()
    {
        var client = createClient(Variation.NONE);

        var first = Interval.of(START, MIDDLE);
        var second = Interval.of(MIDDLE, END);

        // 18,498 - 10,990 - 5,000 and 18,783 - 18,498
        assertThat(performance(client, first, true).getAbsoluteDelta(), is(eur(2508)));
        assertThat(performance(client, second, true).getAbsoluteDelta(), is(eur(285)));

        assertThat((1 + index(client, first).getFinalAccumulatedPercentage())
                        * (1 + index(client, second).getFinalAccumulatedPercentage()) - 1,
                        closeTo(index(client, PERIOD).getFinalAccumulatedPercentage(), TOLERANCE));

        // one year without deposits or removals: IRR and TTWROR are the same
        assertThat(performance(client, second, true).getPerformanceIRR(), closeTo(285d / 18498d, TOLERANCE));
        assertThat(index(client, second).getFinalAccumulatedPercentage(), closeTo(285d / 18498d, TOLERANCE));
    }

    /** Taxes count for the client, but not for the rates of the security. */
    @Test
    public void testTaxBookedAsFeeLowersRatesOfSecurityOnly()
    {
        var client = createClient(Variation.NONE);
        var taxAsFee = createClient(Variation.SALE_TAX_AS_FEE);

        assertThat(performance(taxAsFee, PERIOD, true).getAbsoluteDelta(), is(eur(2793)));
        assertThat(performance(taxAsFee, PERIOD, true).getPerformanceIRR(),
                        closeTo(performance(client, PERIOD, true).getPerformanceIRR(), TOLERANCE));
        assertThat(index(taxAsFee, PERIOD).getFinalAccumulatedPercentage(),
                        closeTo(index(client, PERIOD).getFinalAccumulatedPercentage(), TOLERANCE));

        assertThat(record(taxAsFee).getDelta(), is(record(client).getDelta()));
        assertThat((1 + record(taxAsFee).getTrueTimeWeightedRateOfReturn())
                        / (1 + record(client).getTrueTimeWeightedRateOfReturn()),
                        closeTo((2100d + 8300) / (2100 + 8380), TOLERANCE));
        assertThat(record(taxAsFee).getIrr() < record(client).getIrr(), is(true));
    }

    /**
     * Buys on a Saturday, i.e. the rate of Friday applies: 1 EUR = 1.1813 USD
     */
    @Test
    public void testForeignCurrencyWithPurchaseOnWeekend()
    {
        var client = new Client();

        var security = new SecurityBuilder(CurrencyUnit.USD) //
                        .addPrice("2015-01-09", quoteOf(59.065)) //
                        .addPrice("2015-01-16", quoteOf(69.528)) //
                        .addTo(client);

        var account = new AccountBuilder(CurrencyUnit.USD) //
                        .deposit_("2015-01-02", amountOf(1204.30)) //
                        .addTo(client);

        var portfolio = new PortfolioBuilder(account).addTo(client);

        var purchase = new BuySellEntry(portfolio, account);
        purchase.setType(PortfolioTransaction.Type.BUY);
        purchase.setDate(LocalDate.parse("2015-01-10").atStartOfDay());
        purchase.setSecurity(security);
        purchase.setShares(sharesOf(10));
        purchase.setMonetaryAmount(Money.of(CurrencyUnit.USD, amountOf(590.65)));
        purchase.insert();

        for (var useFifo : List.of(true, false))
        {
            var snapshot = performance(client,
                            Interval.of(LocalDate.parse("2015-01-02"), LocalDate.parse("2015-01-16")), useFifo);

            // 1,204.30 / 1.2043
            assertThat(snapshot.getValue(CategoryType.INITIAL_VALUE), is(eur(1000)));
            // 695.28 / 1.1588 - 590.65 / 1.1813
            assertThat(snapshot.getValue(CategoryType.CAPITAL_GAINS), is(eur(600 - 500)));
            // thereof currency: 590.65 / 1.1588 - 590.65 / 1.1813
            assertThat(snapshot.getCategoryByType(CategoryType.CAPITAL_GAINS).getPositions().get(0).getForexGain(),
                            is(eur(509.71 - 500)));
            // (1,204.30 - 590.65) / 1.1588 - (1,000 - 500)
            assertThat(snapshot.getValue(CategoryType.CURRENCY_GAINS), is(eur(529.56 - 500)));
            assertThat(snapshot.getValue(CategoryType.FINAL_VALUE), is(eur(600 + 529.56)));
            assertThat(snapshot.getAbsoluteDelta(), is(eur(129.56)));
        }
    }

    @Test
    public void testSellingMoreThanHeldIsRefused()
    {
        var client = new Client();
        var security = new SecurityBuilder().addPrice("2021-01-04", quoteOf(10)).addTo(client);
        new PortfolioBuilder() //
                        .buy(security, "2021-01-04", sharesOf(10), amountOf(100))
                        .sell(security, "2021-01-05", sharesOf(11), amountOf(110)).addTo(client);

        var exception = assertThrows(TradeCollectorException.class, () -> trades(client));
        assertThat(exception.getReason(), is(TradeCollectorException.Reason.MISSING_HOLDINGS_FOR_SELL));
    }

    @Test
    public void testTransferringMoreThanHeldIsRefused()
    {
        var client = new Client();
        var security = new SecurityBuilder().addPrice("2021-01-04", quoteOf(10)).addTo(client);
        var source = new PortfolioBuilder().buy(security, "2021-01-04", sharesOf(10), amountOf(100)).addTo(client);
        var target = new PortfolioBuilder().addTo(client);

        transfer(source, target, security, "2021-01-05", 11, 10);
        var exception = assertThrows(TradeCollectorException.class, () -> trades(client));
        assertThat(exception.getReason(), is(TradeCollectorException.Reason.MISSING_HOLDINGS_FOR_TRANSFER));

        // on 2021-01-03, there are no holdings at all
        transfer(source, target, security, "2021-01-03", 5, 10);
        exception = assertThrows(TradeCollectorException.class, () -> trades(client));
        assertThat(exception.getReason(), is(TradeCollectorException.Reason.NO_HOLDINGS_FOR_TRANSFER));
    }

    @Test
    public void testMixingCurrenciesIsRefused()
    {
        var usd = Money.of(CurrencyUnit.USD, amountOf(1));

        assertThrows(MonetaryException.class, () -> eur(1).add(usd));
        assertThrows(MonetaryException.class, () -> eur(1).subtract(usd));
        assertThrows(MonetaryException.class, () -> sum(Stream.of(eur(1), usd)));
    }
}
