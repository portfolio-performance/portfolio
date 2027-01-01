package name.abuchen.portfolio.ui.wizards.splits;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransferEntry;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class StockSplitModelTest
{

    @Test
    public void testCalculateNewQuoteAndStock()
    {
        StockSplitModel model = new StockSplitModel(null, null);
        // 2 shares for 1
        model.setNewShares(new BigDecimal(2));
        model.setOldShares(new BigDecimal(1));
        assertThat(model.calculateNewQuote(4), is(2L)); // quote is halved
        assertThat(model.calculateNewStock(4), is(8L)); // stock is doubled

        // 1 shares for 3
        model.setNewShares(new BigDecimal(1));
        model.setOldShares(new BigDecimal(3));
        assertThat(model.calculateNewQuote(5), is(15L)); // quote multiplied by 3
        assertThat(model.calculateNewStock(12), is(4L)); // stock is divided by 3
        
        // 3 shares for 1
        model.setNewShares(new BigDecimal(3));
        model.setOldShares(new BigDecimal(1));
        assertThat(model.calculateNewQuote(6), is(2L)); // quote is divided by 3
        assertThat(model.calculateNewStock(3), is(9L)); // stock is multiplied by 3
    }

    @Test
    public void testReverseSplitNoRoundingError()
    {
        // Reproduces issue #5317: 119 shares with 3:1 reverse split
        var model = new StockSplitModel(null, null);

        // 1:3 reverse split (1 new share for every 3 old shares)
        model.setNewShares(new BigDecimal(1));
        model.setOldShares(new BigDecimal(3));

        long shares357 = Values.Share.factorize(357);
        assertThat(model.calculateNewStock(shares357), is(Values.Share.factorize(119)));
    }

    @Test
    public void testRoundTripSplitAndReverseSplit()
    {
        var model = new StockSplitModel(null, null);

        long originalShares = Values.Share.factorize(119);

        // 1:3 forward split (multiply shares by 3)
        model.setNewShares(new BigDecimal(3));
        model.setOldShares(new BigDecimal(1));
        long afterSplit = model.calculateNewStock(originalShares);
        assertThat(afterSplit, is(Values.Share.factorize(357)));

        // 3:1 reverse split (divide shares by 3)
        model.setNewShares(new BigDecimal(1));
        model.setOldShares(new BigDecimal(3));
        long afterReverse = model.calculateNewStock(afterSplit);
        assertThat(afterReverse, is(originalShares));
    }

    @Test
    public void testNonTrivialRatios()
    {
        var model = new StockSplitModel(null, null);

        // 10:12 split
        model.setNewShares(new BigDecimal(10));
        model.setOldShares(new BigDecimal(12));
        long shares120 = Values.Share.factorize(120);
        assertThat(model.calculateNewStock(shares120), is(Values.Share.factorize(100)));
        assertThat(model.calculateNewQuote(100L), is(120L));

        // 7:3 split
        model.setNewShares(new BigDecimal(7));
        model.setOldShares(new BigDecimal(3));
        long shares30 = Values.Share.factorize(30);
        assertThat(model.calculateNewStock(shares30), is(Values.Share.factorize(70)));
        assertThat(model.calculateNewQuote(70L), is(30L));
    }

    @Test
    public void testLargeValuesKeepFullPrecision()
    {
        var model = new StockSplitModel(null, null);

        model.setNewShares(new BigDecimal(8));
        model.setOldShares(new BigDecimal(9));
        assertThat(model.calculateNewStock(Values.Share.factorize(1250)), is(111111111111L));
        assertThat(model.calculateNewStock(Values.Share.factorize(10000)), is(888888888889L));

        model.setNewShares(new BigDecimal(9));
        model.setOldShares(new BigDecimal(8));
        assertThat(model.calculateNewQuote(Values.Quote.factorize(1251.23)), is(111220444444L));
    }

    @Test
    public void testClosedPositionIsEmptyAfterSplit()
    {
        // Reproduces issue #5254: 3 x 4.44444444 is less than 13.33333333
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        var portfolio = new PortfolioBuilder(new Account()) //
                        .buy(security, "2025-01-02", Values.Share.factorize(5), 100_00)
                        .buy(security, "2025-02-03", Values.Share.factorize(5), 100_00)
                        .buy(security, "2025-03-03", Values.Share.factorize(5), 100_00)
                        .sell(security, "2025-04-01", Values.Share.factorize(15), 300_00) //
                        .addTo(client);

        split(client, security, 8, 9);

        assertThat(sharesOf(portfolio, 0), is(444444444L));
        assertThat(sharesOf(portfolio, 3), is(1333333332L));
    }

    @Test
    public void testSaleIsProcessedAfterPurchaseOfTheSameDay()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        var portfolio = new PortfolioBuilder(new Account()) //
                        .sell(security, "2025-04-01", Values.Share.factorize(15), 300_00)
                        .buy(security, "2025-04-01T10:00", Values.Share.factorize(5), 100_00)
                        .buy(security, "2025-04-01", Values.Share.factorize(5), 100_00)
                        .buy(security, "2025-04-01", Values.Share.factorize(5), 100_00) //
                        .addTo(client);

        split(client, security, 8, 9);

        assertThat(sharesOf(portfolio, 0), is(1333333332L));
    }

    @Test
    public void testTransferHasSameSharesOnBothSides()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        var source = new PortfolioBuilder(new Account()) //
                        .buy(security, "2025-01-02", Values.Share.factorize(5), 100_00)
                        .buy(security, "2025-02-03", Values.Share.factorize(5), 100_00)
                        .buy(security, "2025-03-03", Values.Share.factorize(5), 100_00) //
                        .addTo(client);
        var target = new PortfolioBuilder(new Account()) //
                        .sell(security, "2025-05-02", Values.Share.factorize(15), 300_00) //
                        .addTo(client);

        var transfer = transfer(security, source, target);

        split(client, security, 8, 9);

        assertThat(transfer.getSourceTransaction().getShares(), is(1333333332L));
        assertThat(transfer.getTargetTransaction().getShares(), is(1333333332L));
        assertThat(sharesOf(target, 0), is(1333333332L));
    }

    @Test
    public void testChainOfTransfersOnTheSameDay()
    {
        // the transactions are collected in the order of the portfolios
        for (var isSourceFirst : new boolean[] { true, false })
        {
            var client = new Client();
            var security = new SecurityBuilder().addTo(client);
            var intermediate = new Portfolio();
            var target = new Portfolio();
            var builder = new PortfolioBuilder(new Account()) //
                            .buy(security, "2025-01-02", Values.Share.factorize(5), 100_00)
                            .buy(security, "2025-02-03", Values.Share.factorize(5), 100_00)
                            .buy(security, "2025-03-03", Values.Share.factorize(5), 100_00);

            if (!isSourceFirst)
                client.addPortfolio(intermediate);
            var source = builder.addTo(client);
            if (isSourceFirst)
                client.addPortfolio(intermediate);
            client.addPortfolio(target);

            var first = transfer(security, source, intermediate);
            var second = transfer(security, intermediate, target);

            split(client, security, 8, 9);

            assertThat(first.getSourceTransaction().getShares(), is(1333333332L));
            assertThat(second.getSourceTransaction().getShares(), is(1333333332L));
            assertThat(second.getTargetTransaction().getShares(), is(1333333332L));
        }
    }

    @Test
    public void testSaleWithTimeOnTheDayOfTheTransfer()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        var source = new PortfolioBuilder(new Account()) //
                        .buy(security, "2025-01-02", Values.Share.factorize(5), 100_00)
                        .buy(security, "2025-02-03", Values.Share.factorize(5), 100_00)
                        .buy(security, "2025-03-03", Values.Share.factorize(5), 100_00) //
                        .addTo(client);
        var target = new PortfolioBuilder(new Account()) //
                        .sell(security, "2025-04-01T10:00", Values.Share.factorize(15), 300_00) //
                        .addTo(client);
        var transfer = transfer(security, source, target);

        split(client, security, 8, 9);

        assertThat(transfer.getSourceTransaction().getShares(), is(1333333332L));
        assertThat(sharesOf(target, 0), is(1333333332L));
    }

    @Test
    public void testTransferClosesShortPosition()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        var source = new PortfolioBuilder(new Account()) //
                        .buy(security, "2025-01-02", Values.Share.factorize(20), 400_00) //
                        .addTo(client);
        var target = new PortfolioBuilder(new Account()) //
                        .sell(security, "2025-01-02", Values.Share.factorize(5), 100_00)
                        .sell(security, "2025-02-03", Values.Share.factorize(5), 100_00)
                        .sell(security, "2025-03-03", Values.Share.factorize(5), 100_00) //
                        .addTo(client);
        var transfer = transfer(security, source, target);

        split(client, security, 8, 9);

        assertThat(transfer.getSourceTransaction().getShares(), is(1333333332L));
        assertThat(transfer.getTargetTransaction().getShares(), is(1333333332L));
    }

    @Test
    public void testOnlyClosingTransactionsBeforeExDateAreAdjusted()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        var portfolio = new PortfolioBuilder(new Account()) //
                        .buy(security, "2025-01-02", Values.Share.factorize(15), 300_00)
                        .sell(security, "2025-02-03", Values.Share.factorize(5), 100_00)
                        .sell(security, "2025-12-09", Values.Share.factorize(5), 100_00) //
                        .addTo(client);
        var account = new AccountBuilder() //
                        .dividend("2025-03-03", 10_00, security) //
                        .addTo(client);
        account.getTransactions().get(0).setShares(Values.Share.factorize(10));

        split(client, security, 8, 9);

        assertThat(sharesOf(portfolio, 0), is(1333333333L));
        assertThat(sharesOf(portfolio, 1), is(444444444L));
        assertThat(sharesOf(portfolio, 2), is(Values.Share.factorize(5)));
        assertThat(account.getTransactions().get(0).getShares(), is(888888889L));
    }

    private PortfolioTransferEntry transfer(Security security, Portfolio source, Portfolio target)
    {
        var transfer = new PortfolioTransferEntry(source, target);
        transfer.setSecurity(security);
        transfer.setDate(LocalDate.parse("2025-04-01").atStartOfDay());
        transfer.setShares(Values.Share.factorize(15));
        transfer.insert();
        return transfer;
    }

    private void split(Client client, Security security, int newShares, int oldShares)
    {
        var model = new StockSplitModel(client, security);
        model.setExDate(LocalDate.parse("2025-12-09"));
        model.setNewShares(new BigDecimal(newShares));
        model.setOldShares(new BigDecimal(oldShares));
        model.applyChanges();
    }

    private long sharesOf(Portfolio portfolio, int index)
    {
        return portfolio.getTransactions().get(index).getShares();
    }

}
