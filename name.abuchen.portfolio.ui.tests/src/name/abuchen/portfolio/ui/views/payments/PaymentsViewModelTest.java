package name.abuchen.portfolio.ui.views.payments;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.time.LocalDate;

import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.junit.TestCurrencyConverter;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.CostMethod;
import name.abuchen.portfolio.model.Transaction.Unit;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.ui.views.payments.PaymentsViewModel.Mode;

@SuppressWarnings("nls")
public class PaymentsViewModelTest
{
    private static final int JUNE = 5;
    private static final int SEPTEMBER = 8;

    private Client client;

    /**
     * Dividend: gross 100, taxes 20, fees 5. Reversal: gross 60, taxes 12, fees
     * 3.
     */
    @Before
    public void setup()
    {
        client = new Client();
        var security = new SecurityBuilder().addTo(client);
        var account = new AccountBuilder().addTo(client);

        account.addTransaction(create("2024-06-01", AccountTransaction.Type.DIVIDENDS, 75, 20, 5));
        account.addTransaction(create("2024-09-01", AccountTransaction.Type.DIVIDEND_REVERSAL, 45, 12, 3));
        account.getTransactions().forEach(t -> t.setSecurity(security));
    }

    private AccountTransaction create(String date, AccountTransaction.Type type, int amount, int taxes, int fees)
    {
        var tx = new AccountTransaction(LocalDate.parse(date).atStartOfDay(), CurrencyUnit.EUR,
                        Values.Amount.factorize(amount), null, type);
        tx.addUnit(new Unit(Unit.Type.TAX, Money.of(CurrencyUnit.EUR, Values.Amount.factorize(taxes))));
        tx.addUnit(new Unit(Unit.Type.FEE, Money.of(CurrencyUnit.EUR, Values.Amount.factorize(fees))));
        return tx;
    }

    private void assertPayments(Mode mode, boolean useGrossValue, int june, int september)
    {
        var model = new PaymentsViewModel(new TestCurrencyConverter(), client);
        model.configure(2024, mode, useGrossValue, false, CostMethod.FIFO);

        assertThat(model.getSum().getValue(JUNE), is(Values.Amount.factorize(june)));
        assertThat(model.getSum().getValue(SEPTEMBER), is(Values.Amount.factorize(september)));
        assertThat(model.getSum().getSum(), is(Values.Amount.factorize(june + (double) september)));

        // the reversal is listed next to the dividend
        assertThat(model.getTransactions().size(), is(2));
        assertThat(model.getLines().size(), is(1));
    }

    @Test
    public void testDividendsAndEarnings()
    {
        for (var mode : new Mode[] { Mode.DIVIDENDS, Mode.EARNINGS })
        {
            assertPayments(mode, true, 100, -60);
            assertPayments(mode, false, 75, -45);
        }
    }

    @Test
    public void testTaxesAndFeesAreReturned()
    {
        assertPayments(Mode.TAXES, true, -20, 12);
        assertPayments(Mode.FEES, true, -5, 3);
    }

    @Test
    public void testAll()
    {
        assertPayments(Mode.ALL, true, 75, -45);
    }

    @Test
    public void testInterestAndSavingsIgnoreReversal()
    {
        for (var mode : new Mode[] { Mode.INTEREST, Mode.SAVING })
        {
            var model = new PaymentsViewModel(new TestCurrencyConverter(), client);
            model.configure(2024, mode, true, false, CostMethod.FIFO);

            assertThat(model.getSum().getSum(), is(0L));
            assertThat(model.getTransactions().isEmpty(), is(true));
        }
    }
}
