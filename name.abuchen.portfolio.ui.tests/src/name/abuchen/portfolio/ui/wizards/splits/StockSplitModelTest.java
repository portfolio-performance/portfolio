package name.abuchen.portfolio.ui.wizards.splits;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.DividendReversalEntry;
import name.abuchen.portfolio.money.Values;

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
    public void testReversedDividendKeepsSameSharesAsReversal()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        var account = new AccountBuilder() //
                        .dividend("2025-06-01", Values.Amount.factorize(100), security) //$NON-NLS-1$
                        .dividend("2025-08-01", Values.Amount.factorize(100), security) //$NON-NLS-1$
                        .addTo(client);

        var beforeSplit = account.getTransactions().get(0);
        var afterSplit = account.getTransactions().get(1);
        beforeSplit.setShares(Values.Share.factorize(10));
        afterSplit.setShares(Values.Share.factorize(20));

        var first = new DividendReversalEntry(account, beforeSplit, LocalDate.of(2025, 9, 1));
        first.insert();
        var second = new DividendReversalEntry(account, afterSplit, LocalDate.of(2025, 9, 1));
        second.insert();

        var model = new StockSplitModel(client, security);
        model.setExDate(LocalDate.of(2025, 7, 1));
        model.setNewShares(new BigDecimal(2));
        model.setOldShares(new BigDecimal(1));
        model.setChangeTransactions(true);
        model.applyChanges();

        assertThat(beforeSplit.getShares(), is(Values.Share.factorize(20)));
        assertThat(first.getReversal().getShares(), is(Values.Share.factorize(20)));
        assertThat(afterSplit.getShares(), is(Values.Share.factorize(20)));
        assertThat(second.getReversal().getShares(), is(Values.Share.factorize(20)));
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

}
