package name.abuchen.portfolio.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

import name.abuchen.portfolio.money.CurrencyConverter;
import name.abuchen.portfolio.money.CurrencyConverterImpl;
import name.abuchen.portfolio.money.ExchangeRateProviderFactory;
import name.abuchen.portfolio.money.Quote;
import name.abuchen.portfolio.snapshot.filter.ClientSecurityFilter;
import name.abuchen.portfolio.snapshot.filter.ReadOnlyClient;
import name.abuchen.portfolio.snapshot.security.LazySecurityPerformanceRecord;
import name.abuchen.portfolio.snapshot.security.LazySecurityPerformanceSnapshot;
import name.abuchen.portfolio.util.Interval;

/**
 * Resolves a {@link LimitPrice} into an effective quote-scaled
 * {@link LimitPrice} evaluated against the security's FIFO purchase price in
 * the security's own currency.
 * <p>
 * Reuse instances per view or column rather than creating one per resolution:
 * the lazily built {@link CurrencyConverter} registers a listener on
 * {@link Client}.
 */
public class LimitPriceRelativeResolver
{
    private static final class ResolvedLimitPrice extends LimitPrice
    {
        private final String label;

        private ResolvedLimitPrice(LimitPriceRelative source, long resolvedValue)
        {
            super(source.getRelationalOperator(), resolvedValue);
            this.label = source.toString();
        }

        @Override
        public String toString()
        {
            return label;
        }

        @Override
        public int hashCode()
        {
            return Objects.hash(super.hashCode(), label);
        }

        @Override
        public boolean equals(Object obj)
        {
            return super.equals(obj) && Objects.equals(label, ((ResolvedLimitPrice) obj).label);
        }
    }

    private final Client client;
    private CurrencyConverter converter;

    public LimitPriceRelativeResolver(Client client, CurrencyConverter converter)
    {
        this.client = Objects.requireNonNull(client);
        this.converter = converter;
    }

    public LimitPriceRelativeResolver(Client client)
    {
        this(client, null);
    }

    private CurrencyConverter converter()
    {
        if (converter == null)
        {
            Client unwrapped = ReadOnlyClient.unwrap(client);
            converter = new CurrencyConverterImpl(new ExchangeRateProviderFactory(unwrapped),
                            unwrapped.getBaseCurrency());
        }
        return converter;
    }

    /**
     * Returns {@code limitPrice} unchanged for absolute limits, or a
     * quote-scaled {@link LimitPrice} preserving the relative display label.
     * Returns empty when the FIFO cost per share cannot be determined (e.g. an
     * index without currency, no shares held, or arithmetic overflow).
     */
    public Optional<LimitPrice> resolve(LimitPrice limitPrice, Security security)
    {
        if (!(limitPrice instanceof LimitPriceRelative relative))
            return Optional.of(limitPrice);

        return resolveRelative(relative, security);
    }

    private Optional<LimitPrice> resolveRelative(LimitPriceRelative limitPrice, Security security)
    {
        String currencyCode = security.getCurrencyCode();
        if (currencyCode == null)
            return Optional.empty();

        Optional<LazySecurityPerformanceRecord> record = LazySecurityPerformanceSnapshot
                        .create(new ClientSecurityFilter(security).filter(client), converter().with(currencyCode),
                                        Interval.of(LocalDate.MIN, LocalDate.now()))
                        .getRecord(security);

        if (record.isEmpty())
            return Optional.empty();

        Quote costPerShare = record.get().getCostPerSharesHeld(CostMethod.FIFO, TaxesAndFees.NOT_INCLUDED);
        if (costPerShare.isZero())
            return Optional.empty();

        try
        {
            // value is stored in hundredths of a percent (50% => 5000)
            long resolved = BigDecimal.valueOf(costPerShare.getAmount())
                            .multiply(BigDecimal.valueOf(limitPrice.getValue()))
                            .divide(BigDecimal.valueOf(10000), 0, RoundingMode.HALF_UP)
                            .longValueExact();
            return Optional.of(new ResolvedLimitPrice(limitPrice, resolved));
        }
        catch (ArithmeticException e)
        {
            return Optional.empty();
        }
    }
}
