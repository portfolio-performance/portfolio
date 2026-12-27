package name.abuchen.portfolio.ui.views.payments;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.time.LocalDateTime;

import org.junit.Test;

import name.abuchen.portfolio.junit.TestCurrencyConverter;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.AccountTransaction.Type;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.CostMethod;
import name.abuchen.portfolio.model.Transaction.Unit;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.ui.util.searchfilter.TransactionFilterCriteria;
import name.abuchen.portfolio.ui.views.payments.PaymentsViewModel.Mode;

public class OptionPremiumPaymentsTest
{
    @Test
    public void testOptionPremiumsAreSeparateFromInterestAndFees()
    {
        var client = new Client();
        client.setBaseCurrency(CurrencyUnit.EUR);
        var account = new Account();
        client.addAccount(account);
        var january = LocalDateTime.of(2023, 1, 10, 0, 0);
        var received = new AccountTransaction(january, CurrencyUnit.EUR, 9000, null, Type.OPTION_PREMIUM);
        received.addUnit(new Unit(Unit.Type.TAX, Money.of(CurrencyUnit.EUR, 1000)));
        account.addTransaction(received);
        account.addTransaction(new AccountTransaction(january.plusMonths(1), CurrencyUnit.EUR, 4000, null,
                        Type.OPTION_PREMIUM_CHARGE));
        account.addTransaction(new AccountTransaction(january, CurrencyUnit.EUR, 500, null, Type.INTEREST));
        account.addTransaction(new AccountTransaction(january, CurrencyUnit.EUR, 130, null, Type.INTEREST_CHARGE));
        account.addTransaction(new AccountTransaction(january, CurrencyUnit.EUR, 100, null, Type.FEES));

        var model = new PaymentsViewModel(new TestCurrencyConverter(), client);
        model.configure(2023, Mode.OPTION_PREMIUMS, true, false, CostMethod.FIFO);
        assertEquals(2, model.getTransactions().size());
        assertEquals(1, model.getLines().size());
        assertSame(account, model.getLines().getFirst().getVehicle());
        assertEquals(10000, model.getSum().getValue(0));
        assertEquals(-4000, model.getSum().getValue(1));
        assertEquals(6000, model.getSum().getSum());

        model.setUseGrossValue(false);
        assertEquals(5000, model.getSum().getSum());
        model.setMode(Mode.INTEREST);
        assertEquals(370, model.getSum().getSum());
        model.setMode(Mode.EARNINGS);
        assertEquals(5370, model.getSum().getSum());
        model.setUseGrossValue(true);
        assertEquals(6370, model.getSum().getSum());
        model.setMode(Mode.FEES);
        assertEquals(-100, model.getSum().getSum());
        model.setMode(Mode.TAXES);
        assertEquals(-1000, model.getSum().getSum());
        model.setMode(Mode.ALL);
        assertEquals(5270, model.getSum().getSum());
        model.setMode(Mode.SAVING);
        assertEquals(0, model.getSum().getSum());
    }

    @Test
    public void testTransactionFilters()
    {
        for (var type : new Type[] { Type.OPTION_PREMIUM, Type.OPTION_PREMIUM_CHARGE })
        {
            var tx = new AccountTransaction(type);
            assertTrue(TransactionFilterCriteria.OPTION_PREMIUMS.matches(tx));
            assertFalse(TransactionFilterCriteria.INTEREST.matches(tx));
            assertFalse(TransactionFilterCriteria.SECURITY_TRANSACTIONS.matches(tx));
        }

        for (var type : new Type[] { Type.INTEREST, Type.INTEREST_CHARGE, Type.FEES, Type.DIVIDENDS })
            assertFalse(TransactionFilterCriteria.OPTION_PREMIUMS.matches(new AccountTransaction(type)));
    }
}
