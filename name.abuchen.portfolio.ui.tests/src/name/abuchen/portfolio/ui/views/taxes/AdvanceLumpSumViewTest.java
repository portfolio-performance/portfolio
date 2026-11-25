package name.abuchen.portfolio.ui.views.taxes;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.arrayContaining;
import static org.hamcrest.Matchers.emptyArray;
import static org.hamcrest.Matchers.is;

import java.text.MessageFormat;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.TestCurrencyConverter;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.ExchangeRate;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.ui.Messages;

@SuppressWarnings("nls")
public class AdvanceLumpSumViewTest
{
    private static Locale defaultLocale;

    @BeforeClass
    public static void setupLocale()
    {
        defaultLocale = Locale.getDefault();
        Locale.setDefault(Locale.GERMANY);
    }

    @AfterClass
    public static void resetLocale()
    {
        Locale.setDefault(defaultLocale);
    }

    @Test
    public void testSummaryShowsTaxableAmountBeforeListingUsedDeductions()
    {
        var zero = Money.of(CurrencyUnit.EUR, 0);
        var summary = " | " + Messages.LabelTaxableBeforeDeductions + ": <strong>EUR 100,00</strong>";
        var deductions = " | " + MessageFormat.format(Messages.MsgAdvanceLumpSumLossUsed, "<strong>EUR 30,00</strong>")
                        + " | " + MessageFormat.format(Messages.MsgAdvanceLumpSumExemptionOrderUsed,
                                        "<strong>EUR 20,00</strong>");

        assertThat(AdvanceLumpSumView.formatTaxableSummary(Money.of(CurrencyUnit.EUR, 10000), zero, zero), is(summary));
        assertThat(AdvanceLumpSumView.formatTaxableSummary(Money.of(CurrencyUnit.EUR, 5000),
                        Money.of(CurrencyUnit.EUR, 3000), Money.of(CurrencyUnit.EUR, 2000)), is(summary + deductions));
    }

    @Test
    public void testBalanceDateIsCappedAtToday()
    {
        var today = LocalDate.parse("2026-11-19");

        assertThat(AdvanceLumpSumView.balanceDate(2025, today), is(LocalDate.parse("2026-01-01")));
        assertThat(AdvanceLumpSumView.balanceDate(2026, today), is(today));
    }

    @Test
    public void testReferenceBalanceRequiresExchangeRate()
    {
        var client = new Client();
        var date = LocalDate.parse("2015-01-16");
        var converter = new TestCurrencyConverter()
        {
            @Override
            public Optional<ExchangeRate> findRate(LocalDate rateDate, String currencyCode)
            {
                return "ARS".equals(currencyCode) ? Optional.empty() : super.findRate(rateDate, currencyCode);
            }
        };
        var euro = new AccountBuilder().deposit_("2015-01-02", Values.Amount.factorize(100)).addTo(client);
        var dollar = new AccountBuilder(CurrencyUnit.USD).deposit_("2015-01-02", Values.Amount.factorize(100))
                        .addTo(client);
        var peso = new AccountBuilder("ARS").deposit_("2015-01-02", Values.Amount.factorize(100)).addTo(client);

        assertThat(AdvanceLumpSumView.referenceBalance(euro, converter, date),
                        is(Optional.of(Money.of(CurrencyUnit.EUR, Values.Amount.factorize(100)))));
        assertThat(AdvanceLumpSumView.referenceBalance(dollar, converter, date), is(Optional.of(
                        converter.convert(date, Money.of(CurrencyUnit.USD, Values.Amount.factorize(100))))));
        assertThat(AdvanceLumpSumView.referenceBalance(peso, converter, date), is(Optional.empty()));
    }

    @Test
    public void testBlankAmountClearsDeduction()
    {
        assertThat(AdvanceLumpSumView.parseAmount("2.500,50"), is(Values.Amount.factorize(2500.5)));
        assertThat(AdvanceLumpSumView.parseAmount(" "), is(0L));
    }

    @Test
    public void testCsvExportReadsCurrentReportRoots()
    {
        var provider = new AdvanceLumpSumView.ContentProvider();
        var roots = List.of("Depot A", "Depot B");
        provider.inputChanged(null, null, roots);

        assertThat(provider.getElements(roots), arrayContaining("Depot A", "Depot B"));
        assertThat(provider.getElements(null), arrayContaining("Depot A", "Depot B"));

        provider.inputChanged(null, roots, List.of());
        assertThat(provider.getElements(null), emptyArray());
    }
}
