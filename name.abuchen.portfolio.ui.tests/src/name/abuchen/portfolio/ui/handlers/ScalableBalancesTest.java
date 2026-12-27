package name.abuchen.portfolio.ui.handlers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.datatransfer.scalable.ScalableData.Report;
import name.abuchen.portfolio.datatransfer.scalable.ScalableImport.Status;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.PortfolioTransaction.Type;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class ScalableBalancesTest
{
    private static final String ISIN = "DE0007164600";
    private static final LocalDate DATE = LocalDate.of(2025, 1, 23);
    private final Client client = new Client();
    private final Account cash = new Account("Cash");
    private final Portfolio depot = new Portfolio("Portfolio");
    private final Security security = new Security("Example", "EUR");

    @Before
    public void setup()
    {
        cash.setCurrencyCode("EUR");
        depot.setReferenceAccount(cash);
        security.setIsin(ISIN);
        client.addAccount(cash);
        client.addPortfolio(depot);
        client.addSecurity(security);
    }

    private void trade(Type type, int offset, double shares)
    {
        depot.addTransaction(new PortfolioTransaction(DATE.plusDays(offset).atStartOfDay(), "EUR", 100, security,
                        Values.Share.factorize(shares), type, 0, 0));
    }

    private Report report(Map<String, BigDecimal> positions)
    {
        return new Report("test", DATE, BigDecimal.ZERO, positions, List.of(), false);
    }

    @Test
    public void onlyAvailableEuroReferenceAccounts()
    {
        assertEquals(List.of(depot), ScalableBalances.targets(client));
        cash.setCurrencyCode("USD");
        assertTrue(ScalableBalances.targets(client).isEmpty());
        cash.setCurrencyCode("EUR");
        cash.setRetired(true);
        assertTrue(ScalableBalances.targets(client).isEmpty());
        cash.setRetired(false);
        depot.setRetired(true);
        assertTrue(ScalableBalances.targets(client).isEmpty());
    }

    @Test
    public void comparesFullInventoryAndCashUpToEndOfDay()
    {
        trade(Type.BUY, -500, 7.5);
        trade(Type.TRANSFER_OUT, -10, 4);
        trade(Type.DELIVERY_INBOUND, 0, 1);
        trade(Type.SELL, 1, 1);
        cash.addTransaction(new AccountTransaction(DATE.atTime(22, 30), "EUR", 607, null, AccountTransaction.Type.FEES));
        var result = ScalableBalances.compare(depot, report(Map.of(ISIN, new BigDecimal("4.5"))), DATE);
        assertEquals(new BigDecimal("-6.07"), result.cash());
        assertEquals(1, result.holdings().size());
        assertEquals(0, result.holdings().getFirst().difference().signum());
        assertFalse(result.noOverlap());
    }

    @Test
    public void missingAndUnexpectedSecuritiesRemainVisible()
    {
        trade(Type.BUY, 0, 7);
        var result = ScalableBalances.compare(depot, report(Map.of("US0378331005", BigDecimal.TEN)), DATE);
        assertEquals(2, result.holdings().size());
        assertTrue(result.noOverlap());
        assertTrue(result.holdings().stream().allMatch(h -> h.difference().signum() != 0));
    }

    @Test
    public void distinguishIdenticalTargetNamesInSelectionAndPreview()
    {
        var other = new Portfolio(depot.getName());
        other.setReferenceAccount(cash);
        var targets = List.of(depot, other);
        assertEquals("Portfolio  ·  Cash", ScalableSelectionDialog.targetLabel(depot, List.of(depot)));
        assertFalse(ScalableSelectionDialog.targetLabel(depot, targets)
                        .equals(ScalableSelectionDialog.targetLabel(other, targets)));
    }

    @Test
    public void labelsAndMaskedIdentifiers()
    {
        for (var status : Status.values())
            assertFalse(ScalablePreviewDialog.status(status).isBlank());
        assertFalse(ScalableSelectionDialog.masked("PRIVATE-123456").contains("PRIVATE"));
        assertTrue(ScalableSelectionDialog.masked("PRIVATE-123456").endsWith("123456"));
    }
}
