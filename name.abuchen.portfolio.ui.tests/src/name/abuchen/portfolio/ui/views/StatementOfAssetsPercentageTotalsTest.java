package name.abuchen.portfolio.ui.views;

import static name.abuchen.portfolio.junit.PortfolioBuilder.amountOf;
import static name.abuchen.portfolio.junit.PortfolioBuilder.quoteOf;
import static name.abuchen.portfolio.junit.PortfolioBuilder.sharesOf;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.number.IsCloseTo.closeTo;

import java.time.LocalDate;
import java.util.function.Predicate;

import org.eclipse.jface.preference.PreferenceStore;
import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.junit.TaxonomyBuilder;
import name.abuchen.portfolio.junit.TestCurrencyConverter;
import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Classification.Assignment;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.CostMethod;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.snapshot.filter.ClientFilter;
import name.abuchen.portfolio.snapshot.security.LazySecurityPerformanceRecord;
import name.abuchen.portfolio.snapshot.security.LazySecurityPerformanceSnapshot;
import name.abuchen.portfolio.ui.views.StatementOfAssetsViewer.Element;
import name.abuchen.portfolio.ui.views.StatementOfAssetsViewer.PercentageValueProvider;
import name.abuchen.portfolio.util.Interval;

/**
 * <pre>
 * first security:  cost 1,000, value 1,500             -> A
 * second security: cost 3,000, value 2,700, dividend 100 -> 50% A, 25% B, 25% unassigned
 * account:         100                                 -> C
 * </pre>
 */
@SuppressWarnings("nls")
public class StatementOfAssetsPercentageTotalsTest
{
    private static final double TOLERANCE = 1e-10;

    private static final Interval PERIOD = Interval.of(LocalDate.parse("2017-12-31"), LocalDate.parse("2018-12-31"));

    private final PercentageValueProvider capitalGainsFIFO = new PercentageValueProvider(
                    record -> record.getCapitalGainsOnHoldingsPercent(CostMethod.FIFO),
                    record -> record.getCapitalGainsOnCost(CostMethod.FIFO));
    private final PercentageValueProvider capitalGainsMovingAverage = new PercentageValueProvider(
                    record -> record.getCapitalGainsOnHoldingsPercent(CostMethod.MOVING_AVERAGE),
                    record -> record.getCapitalGainsOnCost(CostMethod.MOVING_AVERAGE));
    private final PercentageValueProvider delta = new PercentageValueProvider(
                    LazySecurityPerformanceRecord::getDeltaPercent, LazySecurityPerformanceRecord::getDeltaOnCost);

    private Security first;
    private Security second;
    private StatementOfAssetsViewer.Model model;

    @Before
    public void setup()
    {
        var client = new Client();

        first = new SecurityBuilder().addPrice("2018-12-31", quoteOf(150)).addTo(client);
        second = new SecurityBuilder().addPrice("2018-12-31", quoteOf(90)).addTo(client);

        var account = new AccountBuilder().dividend("2018-06-01", amountOf(100), second).addTo(client);

        new PortfolioBuilder() //
                        .inbound_delivery(first, "2018-01-02", sharesOf(10), amountOf(1000))
                        .inbound_delivery(second, "2018-01-02", sharesOf(30), amountOf(3000)).addTo(client);

        var taxonomy = new TaxonomyBuilder().addClassification("A").addClassification("B").addClassification("C")
                        .addTo(client);
        taxonomy.getClassificationById("A").addAssignment(new Assignment(first, 100 * Values.Weight.factor()));
        taxonomy.getClassificationById("A").addAssignment(new Assignment(second, 50 * Values.Weight.factor()));
        taxonomy.getClassificationById("B").addAssignment(new Assignment(second, 25 * Values.Weight.factor()));
        taxonomy.getClassificationById("C").addAssignment(new Assignment(account, 100 * Values.Weight.factor()));

        var converter = new TestCurrencyConverter();

        model = new StatementOfAssetsViewer.Model(new PreferenceStore(), client, ClientFilter.NO_FILTER, converter,
                        PERIOD.getEnd(), taxonomy);

        var snapshot = LazySecurityPerformanceSnapshot.create(client, converter, PERIOD);
        model.getElements().stream().map(Element.class::cast).filter(Element::isSecurity)
                        .forEach(e -> e.setPerformance(CurrencyUnit.EUR, PERIOD,
                                        snapshot.getRecord(e.getSecurity()).orElseThrow()));
    }

    private Element find(Predicate<Element> predicate)
    {
        return model.getElements().stream().map(Element.class::cast).filter(predicate).findFirst().orElseThrow();
    }

    private Element category(String id)
    {
        return find(e -> e.isCategory() && id.equals(e.getCategory().getClassification().getId()));
    }

    private void assertPercentages(Element element, double capitalGains, double absolutePerformance)
    {
        assertThat((Double) capitalGainsFIFO.getValue(element, CurrencyUnit.EUR, PERIOD),
                        closeTo(capitalGains, TOLERANCE));
        assertThat((Double) capitalGainsMovingAverage.getValue(element, CurrencyUnit.EUR, PERIOD),
                        closeTo(capitalGains, TOLERANCE));
        assertThat((Double) delta.getValue(element, CurrencyUnit.EUR, PERIOD),
                        closeTo(absolutePerformance, TOLERANCE));
    }

    @Test
    public void testSecurities()
    {
        assertPercentages(find(e -> e.isSecurity() && first.equals(e.getSecurity())), 0.5, 0.5);
        assertPercentages(find(e -> e.isSecurity() && second.equals(e.getSecurity())), -0.1, -200d / 3000);
    }

    @Test
    public void testCategories()
    {
        assertPercentages(category("A"), (500d - 150) / (1000 + 1500), (500d - 100) / (1000 + 1500));
        assertPercentages(category("B"), -0.1, -200d / 3000);
        assertPercentages(category(Classification.UNASSIGNED_ID), -0.1, -200d / 3000);
    }

    @Test
    public void testTotal()
    {
        assertPercentages(find(Element::isGroupByTaxonomy), 200d / 4000, 300d / 4000);
    }

    @Test
    public void testCategoryWithoutSecurities()
    {
        var category = category("C");
        assertThat(category.getChildren().count(), is(1L));

        assertThat(capitalGainsFIFO.getValue(category, CurrencyUnit.EUR, PERIOD), nullValue());
        assertThat(delta.getValue(category, CurrencyUnit.EUR, PERIOD), nullValue());
    }
}
