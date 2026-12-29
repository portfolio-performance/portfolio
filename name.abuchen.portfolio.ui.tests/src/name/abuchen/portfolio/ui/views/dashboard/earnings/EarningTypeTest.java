package name.abuchen.portfolio.ui.views.dashboard.earnings;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import org.junit.Test;

import name.abuchen.portfolio.model.AccountTransaction;

public class EarningTypeTest
{
    @Test
    public void testDividendReversalIsPartOfDividends()
    {
        var tx = new AccountTransaction();
        tx.setType(AccountTransaction.Type.DIVIDEND_REVERSAL);

        assertThat(EarningType.EARNINGS.isIncluded(tx), is(true));
        assertThat(EarningType.DIVIDENDS.isIncluded(tx), is(true));
        assertThat(EarningType.INTEREST.isIncluded(tx), is(false));
    }

    @Test
    public void testWidgetAndPaymentsViewIncludeTheSameTransactions()
    {
        for (var type : AccountTransaction.Type.values())
        {
            var tx = new AccountTransaction();
            tx.setType(type);

            for (var earningType : EarningType.values())
                assertThat(earningType + " " + type, earningType.isIncluded(tx), //$NON-NLS-1$
                                is(earningType.getPaymentsViewModelMode().isAccountTxIncluded(tx)));
        }
    }
}
