package name.abuchen.portfolio.ui.util.viewers;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.TransactionPair;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class SharesEditingSupportTest
{
    private static final long SHARES = Values.Share.factorize(10);

    @Test
    public void zeroSharesAreRejectedForPortfolioTransaction() throws Exception
    {
        var support = new SharesEditingSupport();

        var tx = new PortfolioTransaction();
        tx.setType(PortfolioTransaction.Type.BUY);
        tx.setShares(SHARES);
        var element = new TransactionPair<>(new Portfolio(), tx);

        assertThrows(IllegalArgumentException.class, () -> support.setValue(element, "0"));
        assertThat(tx.getShares(), is(SHARES));

        support.setValue(element, "5");
        assertThat(tx.getShares(), is(Values.Share.factorize(5)));
    }

    @Test
    public void zeroSharesAreAcceptedForDividend() throws Exception
    {
        var tx = new AccountTransaction();
        tx.setType(AccountTransaction.Type.DIVIDENDS);
        tx.setShares(SHARES);

        new SharesEditingSupport().setValue(new TransactionPair<>(new Account(), tx), "0");

        assertThat(tx.getShares(), is(0L));
    }
}
