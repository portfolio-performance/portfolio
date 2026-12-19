package name.abuchen.portfolio.ui.views;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.number.IsCloseTo.closeTo;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.eclipse.jface.preference.PreferenceStore;
import org.junit.BeforeClass;
import org.junit.Test;

import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.junit.TaxonomyBuilder;
import name.abuchen.portfolio.junit.TestCurrencyConverter;
import name.abuchen.portfolio.model.Classification.Assignment;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ClientFactory;
import name.abuchen.portfolio.model.CostMethod;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.TaxesAndFees;
import name.abuchen.portfolio.model.Taxonomy;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.MoneyCollectors;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.snapshot.ClientSnapshot;
import name.abuchen.portfolio.snapshot.filter.ClientFilter;
import name.abuchen.portfolio.snapshot.security.LazySecurityPerformanceRecord;
import name.abuchen.portfolio.snapshot.security.LazySecurityPerformanceSnapshot;
import name.abuchen.portfolio.ui.views.StatementOfAssetsViewer.Element;
import name.abuchen.portfolio.ui.views.StatementOfAssetsViewer.ElementValueProvider;
import name.abuchen.portfolio.util.Interval;

/**
 * Problem: if the statement of assets is grouped by classification and one
 * security is partially assigned to multiple classifications, the performance
 * indicators also must show partial numbers (e.g. capital gains).
 * <p>
 * The test file contains two taxonomies - one where the security is assigned to
 * one classification, another where the security is assigned to three
 * classifications.
 * <p>
 * See
 * https://www.wertpapier-forum.de/topic/38306-portfolio-performance-mein-neues-programm/?page=122#comment-1149392
 */
public class IssuePerformanceIndicatorsWithPartialAssignmentTest
{
    private static Client CLIENT;

    private static Interval REPORTING_PERIOD = Interval.of(LocalDate.parse("2017-07-14"), //$NON-NLS-1$
                    LocalDate.parse("2018-07-14")); //$NON-NLS-1$

    private static ClientSnapshot SNAPSHOT;

    private static Map<Security, LazySecurityPerformanceRecord> SECURITY2RECORD;

    private Function<Stream<Object>, Object> sum = objects -> objects.map(e -> (Money) e)
                    .collect(MoneyCollectors.sum(SNAPSHOT.getCurrencyConverter().getTermCurrency()));

    private ElementValueProvider function_market_value = new ElementValueProvider(
                    LazySecurityPerformanceRecord::getMarketValue, sum);
    private ElementValueProvider function_purchase_value = new ElementValueProvider(
                    record -> record.getCost(CostMethod.FIFO, TaxesAndFees.INCLUDED), sum);
    private ElementValueProvider function_delta = new ElementValueProvider( //
                    LazySecurityPerformanceRecord::getDelta, sum);
    private ElementValueProvider function_capital_gains = new ElementValueProvider(
                    record -> record.getCapitalGainsOnHoldings(CostMethod.FIFO), sum);
    private ElementValueProvider function_capical_gains_percent = new ElementValueProvider(
                    record -> record.getCapitalGainsOnHoldingsPercent(CostMethod.FIFO), null);

    @BeforeClass
    public static void setupClient() throws IOException
    {
        CLIENT = ClientFactory.load(IssuePerformanceIndicatorsWithPartialAssignmentTest.class
                        .getResourceAsStream("IssuePerformanceIndicatorsWithPartialAssignment.xml")); //$NON-NLS-1$

        TestCurrencyConverter converter = new TestCurrencyConverter();

        SNAPSHOT = ClientSnapshot.create(CLIENT, converter, LocalDate.parse("2018-07-14")); //$NON-NLS-1$

        var sps = LazySecurityPerformanceSnapshot.create(CLIENT, converter, REPORTING_PERIOD);

        SECURITY2RECORD = sps.getRecords().stream()
                        .collect(Collectors.toMap(LazySecurityPerformanceRecord::getSecurity, r -> r));
    }

    @Test
    public void testPartialAssignments()
    {
        // taxonomy - regions

        Taxonomy taxonomy = CLIENT.getTaxonomy("f8ffb083-774d-499e-a983-5c214eff7297"); //$NON-NLS-1$

        StatementOfAssetsViewer.Model model = new StatementOfAssetsViewer.Model(new PreferenceStore(), CLIENT,
                        ClientFilter.NO_FILTER, SNAPSHOT.getCurrencyConverter(), SNAPSHOT.getTime(), taxonomy);

        model.getElements().stream().map(Element.class::cast).filter(Element::isSecurity).forEach(e -> e
                        .setPerformance(CurrencyUnit.EUR, REPORTING_PERIOD, SECURITY2RECORD.get(e.getSecurity())));

        // check that element has only partial values

        checkValue(model.getElements().stream().map(Element.class::cast).filter(Element::isGroupByTaxonomy).findFirst()
                        .orElseThrow(IllegalArgumentException::new), 4556.07, 262.26, 355.26, 262.26, null);

        checkValue(model.getElements().stream().map(Element.class::cast).filter(Element::isCategory)
                        .filter(e -> e.getCategory().getClassification().getName().equals("Europa")).findFirst() //$NON-NLS-1$
                        .orElseThrow(IllegalArgumentException::new), 1093.46, 62.94, 85.26, 62.94, null);

        checkValue(model.getElements().stream().map(Element.class::cast).filter(Element::isSecurity).filter(
                        e -> e.getValuation().equals(Money.of(CurrencyUnit.EUR, Values.Amount.factorize(1156.40))))
                        .findFirst().orElseThrow(IllegalArgumentException::new), 1093.46, 62.94, 85.26, 62.94, 0.0576);
    }

    @Test
    public void testFullAssignments()
    {
        // taxonomy - regions

        Taxonomy taxonomy = CLIENT.getTaxonomy("21baca92-db77-41f2-96d4-64e31ff4b4f5"); //$NON-NLS-1$

        StatementOfAssetsViewer.Model model = new StatementOfAssetsViewer.Model(new PreferenceStore(), CLIENT,
                        ClientFilter.NO_FILTER, SNAPSHOT.getCurrencyConverter(), SNAPSHOT.getTime(), taxonomy);

        model.getElements().stream().map(Element.class::cast).filter(Element::isSecurity).forEach(e -> e
                        .setPerformance(CurrencyUnit.EUR, REPORTING_PERIOD, SECURITY2RECORD.get(e.getSecurity())));

        // check that element has full values

        checkValue(model.getElements().stream().map(Element.class::cast).filter(Element::isGroupByTaxonomy).findFirst()
                        .orElseThrow(IllegalArgumentException::new), 4556.07, 262.26, 355.26, 262.26, null);

        checkValue(model.getElements().stream().map(Element.class::cast).filter(Element::isCategory)
                        .filter(e -> e.getCategory().getClassification().getName().equals("Welt")).findFirst() //$NON-NLS-1$
                        .orElseThrow(IllegalArgumentException::new), 4556.07, 262.26, 355.26, 262.26, null);

        checkValue(model.getElements().stream().map(Element.class::cast).filter(Element::isSecurity).findFirst()
                        .orElseThrow(IllegalArgumentException::new), 4556.07, 262.26, 355.26, 262.26, 0.0576);
    }

    @Test
    public void testNotionalExposureKeepsMarketValue()
    {
        Taxonomy taxonomy = CLIENT.getTaxonomy("21baca92-db77-41f2-96d4-64e31ff4b4f5"); //$NON-NLS-1$
        Security security = CLIENT.getSecurities().get(0);
        security.setMultiplier(BigDecimal.valueOf(2));

        try
        {
            StatementOfAssetsViewer.Model model = new StatementOfAssetsViewer.Model(new PreferenceStore(), CLIENT,
                            ClientFilter.NO_FILTER, SNAPSHOT.getCurrencyConverter(), SNAPSHOT.getTime(), taxonomy);

            Element root = model.getElements().stream().filter(Element::isGroupByTaxonomy).findFirst()
                            .orElseThrow(IllegalArgumentException::new);
            Element position = model.getElements().stream().filter(Element::isSecurity).findFirst()
                            .orElseThrow(IllegalArgumentException::new);

            assertThat(root.getValuation(), is(SNAPSHOT.getMonetaryAssets()));
            assertThat(position.getNotionalValuation(), is(position.getValuation().multiply(2)));
            assertThat(root.getNotionalValuation(), is(root.getValuation().add(position.getValuation())));
        }
        finally
        {
            security.setMultiplier(null);
        }
    }

    /**
     * 200,000 shares with a gain of 40,000.00, assigned to two classifications
     * with 75% and 25%. With 8 decimal places for shares, the product of amount
     * and shares does not fit into a long.
     */
    @Test
    public void testPartialAssignmentOfManyShares()
    {
        Client client = new Client();

        Security security = new SecurityBuilder() //
                        .addPrice("2018-01-02", Values.Quote.factorize(0.1)) //$NON-NLS-1$
                        .addPrice("2018-07-13", Values.Quote.factorize(0.3)) //$NON-NLS-1$
                        .addTo(client);

        new PortfolioBuilder() //
                        .buy(security, "2018-01-02", Values.Share.factorize(200000), Values.Amount.factorize(20000)) //$NON-NLS-1$
                        .addTo(client);

        Taxonomy taxonomy = new TaxonomyBuilder().addClassification("A").addClassification("B").addTo(client); //$NON-NLS-1$ //$NON-NLS-2$
        taxonomy.getClassificationById("A").addAssignment(new Assignment(security, 75 * Values.Weight.factor())); //$NON-NLS-1$
        taxonomy.getClassificationById("B").addAssignment(new Assignment(security, 25 * Values.Weight.factor())); //$NON-NLS-1$

        TestCurrencyConverter converter = new TestCurrencyConverter();

        StatementOfAssetsViewer.Model model = new StatementOfAssetsViewer.Model(new PreferenceStore(), client,
                        ClientFilter.NO_FILTER, converter, REPORTING_PERIOD.getEnd(), taxonomy);

        LazySecurityPerformanceRecord performance = LazySecurityPerformanceSnapshot
                        .create(client, converter, REPORTING_PERIOD).getRecord(security)
                        .orElseThrow(IllegalArgumentException::new);

        model.getElements().stream().map(Element.class::cast).filter(Element::isSecurity)
                        .forEach(e -> e.setPerformance(CurrencyUnit.EUR, REPORTING_PERIOD, performance));

        checkValue(model.getElements().stream().map(Element.class::cast).filter(Element::isCategory)
                        .filter(e -> "A".equals(e.getCategory().getClassification().getId())).findFirst() //$NON-NLS-1$
                        .orElseThrow(IllegalArgumentException::new), 15000, 30000, 30000, 30000, null);

        checkValue(model.getElements().stream().map(Element.class::cast).filter(Element::isCategory)
                        .filter(e -> "B".equals(e.getCategory().getClassification().getId())).findFirst() //$NON-NLS-1$
                        .orElseThrow(IllegalArgumentException::new), 5000, 10000, 10000, 10000, null);

        checkValue(model.getElements().stream().map(Element.class::cast).filter(Element::isGroupByTaxonomy).findFirst()
                        .orElseThrow(IllegalArgumentException::new), 20000, 40000, 40000, 40000, null);
    }

    private void checkValue(Element element, double purchaseValue, double profitLoss, double delta,
                    double capital_gains, Double capital_gains_percent)
    {
        Money market = (Money) function_market_value.getValue(element, CurrencyUnit.EUR, REPORTING_PERIOD);
        Money purchase = (Money) function_purchase_value.getValue(element, CurrencyUnit.EUR, REPORTING_PERIOD);

        assertThat(purchase, is(Money.of(CurrencyUnit.EUR, Values.Amount.factorize(purchaseValue))));

        // profit/loss is the market value minus the purchase value
        assertThat(market.subtract(purchase),
                        is(Money.of(CurrencyUnit.EUR, Values.Amount.factorize(profitLoss))));

        // includes dividend payments
        assertThat((Money) function_delta.getValue(element, CurrencyUnit.EUR, REPORTING_PERIOD),
                        is(Money.of(CurrencyUnit.EUR, Values.Amount.factorize(delta))));

        assertThat((Money) function_capital_gains.getValue(element, CurrencyUnit.EUR, REPORTING_PERIOD),
                        is(Money.of(CurrencyUnit.EUR, Values.Amount.factorize(capital_gains))));

        if (capital_gains_percent == null)
        {
            assertThat((Double) function_capical_gains_percent.getValue(element, CurrencyUnit.EUR, REPORTING_PERIOD),
                            nullValue());
        }
        else
        {
            assertThat((Double) function_capical_gains_percent.getValue(element, CurrencyUnit.EUR, REPORTING_PERIOD),
                            closeTo(capital_gains_percent, 0.0001));
        }
    }
}
