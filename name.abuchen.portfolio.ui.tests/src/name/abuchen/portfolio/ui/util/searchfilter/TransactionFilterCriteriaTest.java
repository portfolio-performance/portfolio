package name.abuchen.portfolio.ui.util.searchfilter;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.stream.Collectors;

import org.junit.Test;

import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Transaction.Unit;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;

public class TransactionFilterCriteriaTest
{
    private AccountTransaction createReversal()
    {
        var tx = new AccountTransaction();
        tx.setType(AccountTransaction.Type.DIVIDEND_REVERSAL);
        tx.setMonetaryAmount(Money.of(CurrencyUnit.EUR, Values.Amount.factorize(75)));
        return tx;
    }

    private EnumSet<TransactionFilterCriteria> getMatches(AccountTransaction tx)
    {
        return Arrays.stream(TransactionFilterCriteria.values()).filter(c -> c.matches(tx))
                        .collect(Collectors.toCollection(() -> EnumSet.noneOf(TransactionFilterCriteria.class)));
    }

    @Test
    public void testDividendReversalIsFoundWithDividends()
    {
        assertThat(getMatches(createReversal()), is(EnumSet.of(TransactionFilterCriteria.NONE,
                        TransactionFilterCriteria.SECURITY_TRANSACTIONS, TransactionFilterCriteria.DIVIDEND)));
    }

    @Test
    public void testDividendReversalWithTaxesIsFoundWithTaxes()
    {
        var tx = createReversal();
        tx.addUnit(new Unit(Unit.Type.TAX, Money.of(CurrencyUnit.EUR, Values.Amount.factorize(25))));

        assertThat(TransactionFilterCriteria.WITH_TAX.matches(tx), is(true));
        assertThat(TransactionFilterCriteria.WITH_FEES.matches(tx), is(false));
    }
}
