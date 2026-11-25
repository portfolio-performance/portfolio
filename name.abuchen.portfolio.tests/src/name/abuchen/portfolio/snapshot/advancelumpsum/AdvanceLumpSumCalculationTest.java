package name.abuchen.portfolio.snapshot.advancelumpsum;

import static name.abuchen.portfolio.junit.PortfolioBuilder.amountOf;
import static name.abuchen.portfolio.junit.PortfolioBuilder.sharesOf;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.junit.TestCurrencyConverter;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransferEntry;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityEvent.DividendEvent;
import name.abuchen.portfolio.model.SecurityPrice;
import name.abuchen.portfolio.money.CurrencyConverter;
import name.abuchen.portfolio.money.CurrencyConverterImpl;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.ExchangeRateProviderFactory;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.snapshot.advancelumpsum.AdvanceLumpSumCalculation.Item;
import name.abuchen.portfolio.snapshot.advancelumpsum.AdvanceLumpSumCalculation.Result;
import name.abuchen.portfolio.snapshot.advancelumpsum.BaseInterestRate.Source;

@SuppressWarnings("nls")
public class AdvanceLumpSumCalculationTest
{
    private static final BigDecimal TAX_RATE = new BigDecimal("0.26375");
    private static final LocalDate END_OF_2023 = LocalDate.parse("2023-12-31");

    private Client client;
    private Account account;

    @Before
    public void setUp()
    {
        var defaultLocale = Locale.getDefault();
        try
        {
            Locale.setDefault(Locale.GERMANY);
            client = new Client();
        }
        finally
        {
            Locale.setDefault(defaultLocale);
        }
        account = new AccountBuilder().addTo(client);
    }

    private Security fund(double partialExemption, Map<String, Double> prices)
    {
        var builder = new SecurityBuilder();
        prices.forEach((date, price) -> builder.addPrice(date, Values.Quote.factorize(price)));
        var security = builder.addTo(client);
        var attribute = client.getSettings().getOptionalPartialExemptionAttributeType().orElseThrow();
        security.getAttributes().put(attribute, partialExemption);
        return security;
    }

    private Security fund(double partialExemption, double priceEnd)
    {
        return fund(partialExemption, Map.of("2022-12-30", 100d, "2023-01-02", 100d, "2023-12-29", priceEnd));
    }

    private Result calculate(CurrencyConverter converter, int year, String rate, LocalDate valuationDate,
                    Map<Portfolio, Long> lossBalances, Map<Portfolio, Long> exemptionOrders)
    {
        var baseInterestRate = new BaseInterestRate(year, new BigDecimal(rate), Source.MANUAL);
        return new AdvanceLumpSumCalculation(client, converter).calculate(baseInterestRate, TAX_RATE, valuationDate,
                        lossBalances, exemptionOrders);
    }

    private Result calculate(CurrencyConverter converter, int year, String rate, LocalDate valuationDate)
    {
        return calculate(converter, year, rate, valuationDate, Map.of(), Map.of());
    }

    private Result calculate(int year, String rate, LocalDate valuationDate)
    {
        return calculate(new TestCurrencyConverter(), year, rate, valuationDate);
    }

    private Result calculate2023(Map<Portfolio, Long> lossBalances, Map<Portfolio, Long> exemptionOrders)
    {
        return calculate(new TestCurrencyConverter(), 2023, "2.55", END_OF_2023, lossBalances, exemptionOrders);
    }

    private Result calculate2023()
    {
        return calculate2023(Map.of(), Map.of());
    }

    private static Money euro(double amount)
    {
        return Money.of(CurrencyUnit.EUR, Values.Amount.factorize(amount));
    }

    @Test
    public void testAccumulatingFund()
    {
        var fund = fund(0.3, 110);
        new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)).addTo(client);

        var result = calculate2023();

        assertThat(result.items(), hasSize(1));
        var item = result.items().getFirst();
        assertThat(item.shares(), is(sharesOf(10)));
        assertThat(item.baseYieldPerShare().getAmount(), is(Values.Quote.factorize(1.785)));
        // 100 * 2.55% * 0.7 = 1.785 per share
        assertThat(item.advanceLumpSum(), is(euro(17.85)));
        // 30% partial exemption
        assertThat(item.taxableAmount(), is(euro(12.50)));
        assertThat(item.tax(), is(euro(3.30)));
        assertThat(item.hasMissingPrices(), is(false));
        assertThat(item.hasOutdatedPrices(), is(false));
        assertThat(item.priceStartDate(), is(LocalDate.parse("2022-12-30")));
        assertThat(item.priceEndDate(), is(LocalDate.parse("2023-12-29")));
        assertThat(result.total(Item::tax), is(euro(3.30)));
    }

    @Test
    public void testPricesFarFromTurnOfYearAreFlaggedButStillUsed()
    {
        var staleStart = fund(0.3, Map.of("2022-11-30", 100d, "2023-02-01", 105d, "2023-12-29", 110d));
        var lateFirstPrice = fund(0.3, Map.of("2023-03-01", 100d, "2023-12-29", 110d));
        var staleEnd = fund(0.3, Map.of("2022-12-30", 100d, "2023-01-02", 100d, "2023-11-30", 110d));
        for (var fund : List.of(staleStart, lateFirstPrice, staleEnd))
            new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)).addTo(client);

        var items = calculate2023().items();

        assertThat(items, hasSize(3));
        for (var item : items)
        {
            assertThat(item.hasOutdatedPrices(), is(true));
            assertThat(item.hasMissingPrices(), is(false));
            assertThat(item.advanceLumpSum(), is(euro(17.85)));
        }
    }

    @Test
    public void testFirstPriceOfYearReplacesOutdatedOpeningPrice()
    {
        var fund = fund(0.3, Map.of("2022-11-30", 80d, "2023-01-02", 100d, "2023-12-29", 110d));
        new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)).addTo(client);

        var item = calculate2023().items().getFirst();

        assertThat(item.priceStartDate(), is(LocalDate.parse("2023-01-02")));
        assertThat(item.hasOutdatedPrices(), is(false));
        assertThat(item.advanceLumpSum(), is(euro(17.85)));
    }

    @Test
    public void testCurrentYearEndPriceIsComparedWithValuationDate()
    {
        var fund = fund(0.3, Map.of("2022-12-30", 100d, "2023-01-02", 100d, "2023-11-20", 110d));
        new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)).addTo(client);

        var recent = calculate(2023, "2.55", LocalDate.parse("2023-11-27")).items().getFirst();
        var outdated = calculate(2023, "2.55", LocalDate.parse("2023-12-05")).items().getFirst();

        assertThat(recent.hasOutdatedPrices(), is(false));
        assertThat(outdated.hasOutdatedPrices(), is(true));
    }

    @Test
    public void testDistributionsReduceAdvanceLumpSum()
    {
        var fund = fund(0.3, 110);
        new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)).addTo(client);
        // gross distribution of 1.00 per share (net 8.00 + taxes 2.00)
        new AccountBuilder().dividend("2023-06-15", amountOf(8), amountOf(2), fund).addTo(client);

        var item = calculate2023().items().getFirst();

        assertThat(item.distributionsPerShare().getAmount(), is(Values.Quote.factorize(1)));
        assertThat(item.advanceLumpSum(), is(euro(7.85)));
    }

    @Test
    public void testLocalDistributionBeforePurchaseReducesAdvanceLumpSumOnce()
    {
        var fund = fund(0.3, 110);
        var exDate = LocalDate.parse("2023-02-13");
        var paymentDate = LocalDate.parse("2023-02-15");
        fund.addEvent(new DividendEvent(exDate, paymentDate, euro(1), "first"));
        fund.addEvent(new DividendEvent(exDate, paymentDate, euro(1), "second"));
        fund.addEvent(new DividendEvent(LocalDate.parse("2023-12-29"), LocalDate.parse("2024-01-03"), euro(2),
                        "first"));
        new PortfolioBuilder(account).buy(fund, "2023-07-01", sharesOf(10), amountOf(1000)).addTo(client);

        var item = calculate2023().items().getFirst();

        assertThat(item.distributionsPerShare().getAmount(), is(Values.Quote.factorize(1)));
        assertThat(item.advanceLumpSum(), is(euro(3.93)));
    }

    @Test
    public void testLocalDistributionNearBookingWithoutExDateIsNotAdded()
    {
        var fund = fund(0.3, 110);
        fund.addEvent(new DividendEvent(LocalDate.parse("2023-02-13"), LocalDate.parse("2023-02-15"), euro(1),
                        "first"));
        var broker = new AccountBuilder().dividend("2023-02-22", amountOf(10), fund).addTo(client);
        broker.getTransactions().getFirst().setShares(sharesOf(10));
        new PortfolioBuilder(broker).buy(fund, "2023-07-01", sharesOf(10), amountOf(1000)).addTo(client);

        var item = calculate2023().items().getFirst();

        assertThat(item.distributionsPerShare().getAmount(), is(Values.Quote.factorize(1)));
        assertThat(item.advanceLumpSum(), is(euro(3.93)));
    }

    @Test
    public void testSameDistributionBookedOnDifferentDays()
    {
        var fund = fund(0.3, 110);
        var firstBroker = new AccountBuilder().dividend("2023-01-05", amountOf(10), fund).addTo(client);
        var secondBroker = new AccountBuilder().dividend("2023-01-09", amountOf(20), fund).addTo(client);
        var exDate = LocalDateTime.parse("2022-12-29T00:00");
        var firstPayment = firstBroker.getTransactions().getFirst();
        firstPayment.setExDate(exDate);
        firstPayment.setShares(sharesOf(10));
        var secondPayment = secondBroker.getTransactions().getFirst();
        secondPayment.setExDate(exDate);
        secondPayment.setShares(sharesOf(20));
        new PortfolioBuilder(firstBroker).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)).addTo(client);
        new PortfolioBuilder(secondBroker).buy(fund, "2022-06-01", sharesOf(20), amountOf(2000)).addTo(client);

        var result = calculate2023();

        assertThat(result.items(), hasSize(2));
        for (var item : result.items())
            assertThat(item.distributionsPerShare().getAmount(), is(Values.Quote.factorize(1)));
        assertThat(result.total(Item::advanceLumpSum), is(euro(23.55)));
    }

    @Test
    public void testDistributionWithoutExDateBookedByTwoBrokersOnDifferentDaysIsUnresolved()
    {
        var fund = fund(0.3, 110);
        var firstBroker = new AccountBuilder().dividend("2023-01-05", amountOf(10), fund).addTo(client);
        var secondBroker = new AccountBuilder().dividend("2023-01-09", amountOf(20), fund).addTo(client);
        firstBroker.getTransactions().getFirst().setShares(sharesOf(10));
        secondBroker.getTransactions().getFirst().setShares(sharesOf(20));
        new PortfolioBuilder(firstBroker).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)).addTo(client);
        new PortfolioBuilder(secondBroker).buy(fund, "2022-06-01", sharesOf(20), amountOf(2000)).addTo(client);

        var result = calculate2023();

        assertThat(result.items(), hasSize(2));
        for (var item : result.items())
            assertThat(item.hasUnresolvedDistributions(), is(true));
        assertThat(result.total(Item::tax), is(euro(0)));
    }

    @Test
    public void testDistributionsWithoutExDateBookedByTwoBrokersOnTheSameTwoDaysAreAdditive()
    {
        var fund = fund(0.3, 110);
        var firstBroker = new AccountBuilder().dividend("2023-01-05", amountOf(2.5), fund)
                        .dividend("2023-01-09", amountOf(7.5), fund).addTo(client);
        var secondBroker = new AccountBuilder().dividend("2023-01-05", amountOf(5), fund)
                        .dividend("2023-01-09", amountOf(15), fund).addTo(client);
        firstBroker.getTransactions().forEach(tx -> tx.setShares(sharesOf(10)));
        secondBroker.getTransactions().forEach(tx -> tx.setShares(sharesOf(20)));
        new PortfolioBuilder(firstBroker).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)).addTo(client);
        new PortfolioBuilder(secondBroker).buy(fund, "2022-06-01", sharesOf(20), amountOf(2000)).addTo(client);

        var result = calculate2023();

        assertThat(result.items(), hasSize(2));
        for (var item : result.items())
        {
            assertThat(item.hasUnresolvedDistributions(), is(false));
            assertThat(item.distributionsPerShare().getAmount(), is(Values.Quote.factorize(1)));
        }
        // (1.785 - 1.00) * 30 shares
        assertThat(result.total(Item::advanceLumpSum), is(euro(23.55)));
    }

    @Test
    public void testSeveralBookingsForTheSameSharesOnOneDayAreAdditive()
    {
        var fund = fund(0.3, 110);
        new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)).addTo(client);
        var dividends = new AccountBuilder().dividend("2023-06-15", amountOf(4), fund)
                        .dividend("2023-06-15", amountOf(6), fund).addTo(client);
        dividends.getTransactions().forEach(tx -> tx.setShares(sharesOf(10)));

        var item = calculate2023().items().getFirst();

        assertThat(item.distributionsPerShare().getAmount(), is(Values.Quote.factorize(1)));
        assertThat(item.advanceLumpSum(), is(euro(7.85)));
    }

    @Test
    public void testBookingsOfTwoPortfoliosInOneAccountCountTheSharesOfBoth()
    {
        var fund = fund(0.3, 110);
        new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)).addTo(client);
        new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)).addTo(client);
        var dividends = new AccountBuilder().dividend("2023-06-15", amountOf(10), fund)
                        .dividend("2023-06-15", amountOf(10), fund).addTo(client);
        dividends.getTransactions().forEach(tx -> tx.setShares(sharesOf(10)));

        for (var item : calculate2023().items())
            assertThat(item.distributionsPerShare().getAmount(), is(Values.Quote.factorize(1)));
    }

    @Test
    public void testDistributionWithoutSharesUsesHoldingsBeforeExDate()
    {
        var fund = fund(0.3, 105);
        new PortfolioBuilder(account) //
                        .buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)) //
                        .sell(fund, "2023-06-01", sharesOf(5), amountOf(500)).addTo(client);
        var dividendAccount = new AccountBuilder().dividend("2023-06-15", amountOf(5), 0, fund).addTo(client);
        dividendAccount.getTransactions().getFirst().setExDate(LocalDateTime.parse("2023-06-01T00:00"));

        var item = calculate2023().items().getFirst();

        assertThat(item.distributionsPerShare().getAmount(), is(Values.Quote.factorize(0.5)));
        assertThat(item.advanceLumpSum(), is(euro(6.43)));
    }

    @Test
    public void testNoAdvanceLumpSumInLossYear()
    {
        var fund = fund(0.3, 95);
        new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)).addTo(client);

        var item = calculate2023().items().getFirst();

        assertThat(item.advanceLumpSum(), is(euro(0)));
    }

    @Test
    public void testGainLimitUsesFirstPriceInCalendarYear()
    {
        var fund = fund(0.3, 103);
        fund.addPrice(new SecurityPrice(LocalDate.parse("2023-01-02"), Values.Quote.factorize(102)));
        new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)).addTo(client);

        var item = calculate2023().items().getFirst();

        assertThat(item.advanceLumpSum(), is(euro(10)));
    }

    @Test
    public void testNoAdvanceLumpSumWithNegativeBaseInterestRate()
    {
        var fund = fund(0.3, 110);
        new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)).addTo(client);

        var item = calculate(2023, "-0.45", END_OF_2023).items().getFirst();

        assertThat(item.advanceLumpSum(), is(euro(0)));
    }

    @Test
    public void testPartialSaleUsesFifo()
    {
        var fund = fund(0, 110);
        new PortfolioBuilder(account) //
                        .buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)) //
                        .buy(fund, "2023-07-10", sharesOf(10), amountOf(1000)) //
                        .sell(fund, "2023-09-01", sharesOf(15), amountOf(1500)) //
                        .addTo(client);

        var item = calculate2023().items().getFirst();

        // remaining 5 shares were acquired in July: 5 * 1.785 * 6/12
        assertThat(item.shares(), is(sharesOf(5)));
        assertThat(item.advanceLumpSum(), is(euro(4.46)));
        assertThat(item.taxableAmount(), is(euro(4.46)));
    }

    @Test
    public void testSaleAfterTransferUsesOriginalAcquisitionDateForFifo()
    {
        var fund = fund(0.3, 110);
        var source = new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000))
                        .addTo(client);
        var target = new PortfolioBuilder(account) //
                        .buy(fund, "2023-04-01", sharesOf(10), amountOf(1000)) //
                        .sell(fund, "2023-06-01", sharesOf(10), amountOf(1000)) //
                        .addTo(client);

        var transfer = new PortfolioTransferEntry(source, target);
        transfer.setDate(LocalDateTime.parse("2023-05-01T00:00"));
        transfer.setSecurity(fund);
        transfer.setShares(sharesOf(10));
        transfer.setAmount(amountOf(1000));
        transfer.setCurrencyCode(CurrencyUnit.EUR);
        transfer.insert();

        var result = calculate2023();

        assertThat(result.items(), hasSize(1));
        var item = result.items().getFirst();
        assertThat(item.portfolio(), is(target));
        assertThat(item.advanceLumpSum(), is(euro(13.39)));
    }

    @Test
    public void testGeneralLossBalanceIsExhaustedAcrossFundsBeforeExemptionOrder()
    {
        var builder = new PortfolioBuilder(account);
        for (var ii = 0; ii < 3; ii++)
            builder.buy(fund(0.3, 110), "2022-06-01", sharesOf(10), amountOf(1000));
        var portfolio = builder.addTo(client);

        var items = calculate2023(Map.of(portfolio, amountOf(20)), Map.of(portfolio, amountOf(15))).items();

        // taxable amount is 12.50 per fund
        assertThat(items.stream().map(Item::usedLoss).toList(), is(List.of(euro(12.5), euro(7.5), euro(0))));
        assertThat(items.stream().map(Item::usedExemption).toList(), is(List.of(euro(0), euro(5), euro(10))));
        assertThat(items.stream().map(Item::taxableAmount).toList(), is(List.of(euro(0), euro(0), euro(2.5))));
        assertThat(items.stream().map(Item::tax).toList(), is(List.of(euro(0), euro(0), euro(0.66))));
    }

    @Test
    public void testDeductionsApplyToTheirPortfolioOnly()
    {
        var fund = fund(0.3, 110);
        var withLoss = new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000))
                        .addTo(client);
        var withOrder = new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000))
                        .addTo(client);

        var result = calculate2023(Map.of(withLoss, amountOf(20)), Map.of(withOrder, amountOf(10)));

        var lossItem = result.getItemsByPortfolio().get(withLoss).getFirst();
        assertThat(lossItem.usedLoss(), is(euro(12.50)));
        assertThat(lossItem.usedExemption(), is(euro(0)));
        var orderItem = result.getItemsByPortfolio().get(withOrder).getFirst();
        assertThat(orderItem.usedLoss(), is(euro(0)));
        assertThat(orderItem.usedExemption(), is(euro(10)));
    }

    @Test
    public void testSaleAtTransferTimestampInEitherPortfolioOrder()
    {
        for (boolean targetFirst : new boolean[] { false, true })
        {
            setUp();
            var fund = fund(0.3, 110);
            var source = new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(1), amountOf(100));
            var target = new PortfolioBuilder(account).sell(fund, "2023-06-01", sharesOf(1), amountOf(110));
            var first = (targetFirst ? target : source).addTo(client);
            var second = (targetFirst ? source : target).addTo(client);

            var transfer = new PortfolioTransferEntry(targetFirst ? second : first, targetFirst ? first : second);
            transfer.setDate(LocalDateTime.parse("2023-06-01T00:00"));
            transfer.setSecurity(fund);
            transfer.setShares(sharesOf(1));
            transfer.setAmount(amountOf(110));
            transfer.setCurrencyCode(CurrencyUnit.EUR);
            transfer.insert();

            assertThat(calculate2023().items(), hasSize(0));
        }
    }

    @Test
    public void testPostYearCutoffDoesNotIncludeNextYearPurchasesOrPrices()
    {
        var fund = fund(0.3, 110);
        fund.addPrice(new SecurityPrice(LocalDate.parse("2024-01-03"), Values.Quote.factorize(90)));
        new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000))
                        .buy(fund, "2024-01-03", sharesOf(10), amountOf(900)).addTo(client);

        assertThat(calculate(2023, "2.55", LocalDate.parse("2024-01-31")), is(calculate2023()));
    }

    @Test
    public void testTaxEstimateDoesNotDependOnClientCurrency()
    {
        var fund = fund(0.3, Map.of("2014-12-31", 100d, "2015-01-02", 100d, "2015-01-16", 102d));
        new PortfolioBuilder(account).buy(fund, "2014-06-01", sharesOf(10), amountOf(1000)).addTo(client);
        var cutoff = LocalDate.parse("2015-01-16");
        var expected = calculate(2015, "1.00", cutoff);

        client.setBaseCurrency(CurrencyUnit.USD);
        var result = calculate(new TestCurrencyConverter(CurrencyUnit.USD), 2015, "1.00", cutoff);

        assertThat(expected.total(Item::tax), is(euro(1.29)));
        assertThat(result, is(expected));
    }

    @Test
    public void testNonzeroDividendWithUnknownSharesDoesNotProduceTaxEstimate()
    {
        var fund = fund(0.3, 110);
        new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000))
                        .sell(fund, "2023-06-01", sharesOf(10), amountOf(1100))
                        .buy(fund, "2023-07-01", sharesOf(10), amountOf(1100)).addTo(client);
        new AccountBuilder().dividend("2023-06-15", amountOf(1), 0, fund).addTo(client);

        var item = calculate2023().items().getFirst();

        assertThat(item.hasUnresolvedDistributions(), is(true));
        assertThat(item.hasMissingExchangeRates(), is(false));
        assertThat(item.tax(), is(euro(0)));
    }

    @Test
    public void testSecurityWithoutPartialExemptionIsIgnored()
    {
        var stock = new SecurityBuilder() //
                        .addPrice("2022-12-30", Values.Quote.factorize(100)) //
                        .addPrice("2023-12-29", Values.Quote.factorize(110)) //
                        .addTo(client);
        new PortfolioBuilder(account).buy(stock, "2022-06-01", sharesOf(10), amountOf(1000)).addTo(client);

        assertThat(calculate2023().items(), hasSize(0));
    }

    @Test
    public void testPriorYearPriceDoesNotCountAsPriceInValuationYear()
    {
        var fund = fund(0.3, Map.of("2022-12-30", 100d, "2024-01-02", 110d));
        new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)).addTo(client);

        var item = calculate2023().items().getFirst();

        assertThat(item.hasMissingPrices(), is(true));
        assertThat(item.priceStart().getAmount(), is(Values.Quote.factorize(100)));
        assertThat(item.priceEnd().getAmount(), is(0L));
        assertThat(item.advanceLumpSum(), is(euro(0)));
    }

    @Test
    public void testEstimateIgnoresTransactionsAfterValuationDate()
    {
        var fund = fund(0.3, 110);
        fund.addPrice(new SecurityPrice(LocalDate.parse("2023-06-30"), Values.Quote.factorize(110)));
        new PortfolioBuilder(account) //
                        .buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)) //
                        .buy(fund, "2023-07-01", sharesOf(10), amountOf(1100)) //
                        .addTo(client);
        new AccountBuilder().dividend("2023-07-01", amountOf(20), 0, fund).addTo(client);

        var item = calculate(2023, "2.55", LocalDate.parse("2023-06-30")).items().getFirst();

        assertThat(item.shares(), is(sharesOf(10)));
        assertThat(item.distributionsPerShare().getAmount(), is(0L));
        assertThat(item.advanceLumpSum(), is(euro(17.85)));
    }

    @Test
    public void testForeignPricesAndDistributionsUseTheirOwnDates()
    {
        var fund = fund(0.3, Map.of("2014-12-31", 115.88, "2015-01-02", 115.88, "2015-01-16", 127.468));
        fund.setCurrencyCode(CurrencyUnit.USD);
        new PortfolioBuilder(account).buy(fund, "2014-06-01", sharesOf(10), amountOf(1000)).addTo(client);
        new AccountBuilder(CurrencyUnit.USD).dividend("2015-01-05", amountOf(1.19), 0, fund).addTo(client);

        var item = calculate(2015, "1.00", LocalDate.parse("2015-01-16")).items().getFirst();

        assertThat(item.priceEnd().getAmount(), is(Values.Quote.factorize(110)));
        // USD 1.19 converts to EUR 1.00 on the payment date, not EUR 1.03 at year end.
        assertThat(item.distributionsPerShare().getAmount(), is(Values.Quote.factorize(0.1)));
        // USD 115.88 at 1.2141 on the opening quote date yields a base return of EUR 6.68.
        assertThat(item.advanceLumpSum(), is(euro(5.68)));
    }

    @Test
    public void testMissingExchangeRateDoesNotProduceTaxEstimate()
    {
        var fund = fund(0.3, 110);
        fund.setCurrencyCode("XTS");
        new PortfolioBuilder(account).buy(fund, "2022-06-01", sharesOf(10), amountOf(1000)).addTo(client);
        var converter = new CurrencyConverterImpl(new ExchangeRateProviderFactory(client), CurrencyUnit.EUR);

        var item = calculate(converter, 2023, "2.55", END_OF_2023).items().getFirst();

        assertThat(item.hasMissingExchangeRates(), is(true));
        assertThat(item.tax(), is(euro(0)));
    }
}
