package name.abuchen.portfolio.datatransfer.actions;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

import java.math.BigDecimal;

import org.junit.Test;

import name.abuchen.portfolio.datatransfer.ImportAction.Status;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Transaction.Unit;
import name.abuchen.portfolio.money.Money;

@SuppressWarnings("nls")
public class CheckValidTypesActionTest
{
    CheckValidTypesAction action = new CheckValidTypesAction();

    @Test
    public void testAccountTransaction()
    {
        Account account = new Account();
        account.setCurrencyCode("EUR");

        AccountTransaction t = new AccountTransaction();
        t.setMonetaryAmount(Money.of("EUR", 1_00));

        t.setType(AccountTransaction.Type.BUY);
        assertThat(action.process(t, account).getCode(), is(Status.Code.ERROR));
        t.setType(AccountTransaction.Type.SELL);
        assertThat(action.process(t, account).getCode(), is(Status.Code.ERROR));
        t.setType(AccountTransaction.Type.TRANSFER_IN);
        assertThat(action.process(t, account).getCode(), is(Status.Code.ERROR));
        t.setType(AccountTransaction.Type.TRANSFER_OUT);
        assertThat(action.process(t, account).getCode(), is(Status.Code.ERROR));

        t.setType(AccountTransaction.Type.DEPOSIT);
        assertThat(action.process(t, account).getCode(), is(Status.Code.OK));
        t.setType(AccountTransaction.Type.DIVIDENDS);
        assertThat(action.process(t, account).getCode(), is(Status.Code.OK));
        t.setType(AccountTransaction.Type.FEES);
        assertThat(action.process(t, account).getCode(), is(Status.Code.OK));
        t.setType(AccountTransaction.Type.FEES_REFUND);
        assertThat(action.process(t, account).getCode(), is(Status.Code.OK));
        t.setType(AccountTransaction.Type.INTEREST);
        assertThat(action.process(t, account).getCode(), is(Status.Code.OK));
        t.setType(AccountTransaction.Type.INTEREST_CHARGE);
        assertThat(action.process(t, account).getCode(), is(Status.Code.OK));
        t.setType(AccountTransaction.Type.REMOVAL);
        assertThat(action.process(t, account).getCode(), is(Status.Code.OK));
        t.setType(AccountTransaction.Type.TAX_REFUND);
        assertThat(action.process(t, account).getCode(), is(Status.Code.OK));
        t.setType(AccountTransaction.Type.TAXES);
        assertThat(action.process(t, account).getCode(), is(Status.Code.OK));
    }

    @Test
    public void testPremiumUnitsAndSecurity()
    {
        var account = new Account();
        var securityCheck = new CheckSecurityRelatedValuesAction();
        for (var type : new AccountTransaction.Type[] { AccountTransaction.Type.OPTION_PREMIUM,
                        AccountTransaction.Type.OPTION_PREMIUM_CHARGE })
        {
            var t = new AccountTransaction(type);
            t.setMonetaryAmount(Money.of("EUR", 100_00));
            assertThat(action.process(t, account).getCode(), is(Status.Code.OK));
            assertThat(securityCheck.process(t, account).getCode(), is(Status.Code.OK));

            t.addUnit(new Unit(Unit.Type.TAX, Money.of("EUR", 25_00)));
            assertThat(action.process(t, account).getCode(), is(type.isCredit() ? Status.Code.OK : Status.Code.ERROR));
            t.clearUnits();
            t.addUnit(new Unit(Unit.Type.FEE, Money.of("EUR", 1_00)));
            assertThat(action.process(t, account).getCode(), is(Status.Code.ERROR));
            t.clearUnits();

            t.setShares(1);
            assertThat(securityCheck.process(t, account).getCode(), is(Status.Code.ERROR));
            t.setShares(0);
            t.setSecurity(new Security("Test", "EUR"));
            assertThat(securityCheck.process(t, account).getCode(), is(Status.Code.ERROR));
        }
    }

    @Test
    public void testPortfolioTransaction()
    {
        Portfolio portfolio = new Portfolio();

        Security security = new Security("", "EUR");

        PortfolioTransaction t = new PortfolioTransaction();
        t.setMonetaryAmount(Money.of("EUR", 1_00));
        t.setSecurity(security);

        t.setType(PortfolioTransaction.Type.BUY);
        assertThat(action.process(t, portfolio).getCode(), is(Status.Code.ERROR));
        t.setType(PortfolioTransaction.Type.SELL);
        assertThat(action.process(t, portfolio).getCode(), is(Status.Code.ERROR));
        t.setType(PortfolioTransaction.Type.TRANSFER_IN);
        assertThat(action.process(t, portfolio).getCode(), is(Status.Code.ERROR));
        t.setType(PortfolioTransaction.Type.TRANSFER_OUT);
        assertThat(action.process(t, portfolio).getCode(), is(Status.Code.ERROR));

        t.setType(PortfolioTransaction.Type.DELIVERY_INBOUND);
        assertThat(action.process(t, portfolio).getCode(), is(Status.Code.OK));
        t.setType(PortfolioTransaction.Type.DELIVERY_OUTBOUND);
        assertThat(action.process(t, portfolio).getCode(), is(Status.Code.OK));
    }

    @Test
    public void testBuySellEntry()
    {
        Account account = new Account();
        account.setCurrencyCode("EUR");

        Portfolio portfolio = new Portfolio();

        Security security = new Security("", "EUR");

        BuySellEntry entry = new BuySellEntry(portfolio, account);
        entry.setMonetaryAmount(Money.of("EUR", 1_00));
        entry.setSecurity(security);

        // set the type on the portfolio transaction directly because
        // BuySellEntry#setType rejects the delivery types
        entry.getPortfolioTransaction().setType(PortfolioTransaction.Type.BUY);
        assertThat(action.process(entry, account, portfolio).getCode(), is(Status.Code.OK));
        entry.getPortfolioTransaction().setType(PortfolioTransaction.Type.SELL);
        assertThat(action.process(entry, account, portfolio).getCode(), is(Status.Code.OK));

        entry.getPortfolioTransaction().setType(PortfolioTransaction.Type.TRANSFER_IN);
        assertThat(action.process(entry, account, portfolio).getCode(), is(Status.Code.ERROR));
        entry.getPortfolioTransaction().setType(PortfolioTransaction.Type.TRANSFER_OUT);
        assertThat(action.process(entry, account, portfolio).getCode(), is(Status.Code.ERROR));
        entry.getPortfolioTransaction().setType(PortfolioTransaction.Type.DELIVERY_INBOUND);
        assertThat(action.process(entry, account, portfolio).getCode(), is(Status.Code.ERROR));
        entry.getPortfolioTransaction().setType(PortfolioTransaction.Type.DELIVERY_OUTBOUND);
        assertThat(action.process(entry, account, portfolio).getCode(), is(Status.Code.ERROR));
    }

    @Test
    public void testAccountTransactionUnits()
    {
        Account account = new Account();
        account.setCurrencyCode("EUR");

        AccountTransaction t = new AccountTransaction();
        t.setMonetaryAmount(Money.of("EUR", 10_00));
        t.addUnit(new Unit(Unit.Type.TAX, Money.of("EUR", 1_00)));

        t.setType(AccountTransaction.Type.DIVIDENDS);
        assertThat(action.process(t, account).getCode(), is(Status.Code.OK));
        t.setType(AccountTransaction.Type.INTEREST);
        assertThat(action.process(t, account).getCode(), is(Status.Code.OK));

        t.setType(AccountTransaction.Type.TAXES);
        assertThat(action.process(t, account).getCode(), is(Status.Code.ERROR));
        t.setType(AccountTransaction.Type.DEPOSIT);
        assertThat(action.process(t, account).getCode(), is(Status.Code.ERROR));

        t.clearUnits();
        t.addUnit(new Unit(Unit.Type.FEE, Money.of("EUR", 1_00)));

        t.setType(AccountTransaction.Type.DIVIDENDS);
        assertThat(action.process(t, account).getCode(), is(Status.Code.OK));

        t.setType(AccountTransaction.Type.INTEREST);
        assertThat(action.process(t, account).getCode(), is(Status.Code.ERROR));
        t.setType(AccountTransaction.Type.TAXES);
        assertThat(action.process(t, account).getCode(), is(Status.Code.ERROR));
        t.setType(AccountTransaction.Type.DEPOSIT);
        assertThat(action.process(t, account).getCode(), is(Status.Code.ERROR));

        // a gross value unit (e.g. the forex amount) is allowed on all types
        t.clearUnits();
        t.addUnit(new Unit(Unit.Type.GROSS_VALUE, Money.of("EUR", 9_90), Money.of("USD", 11_00),
                        BigDecimal.valueOf(0.9)));

        t.setType(AccountTransaction.Type.TAXES);
        assertThat(action.process(t, account).getCode(), is(Status.Code.OK));
    }
}
