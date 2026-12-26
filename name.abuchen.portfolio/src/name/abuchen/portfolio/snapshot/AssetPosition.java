package name.abuchen.portfolio.snapshot;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;

import name.abuchen.portfolio.model.InvestmentVehicle;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.money.CurrencyConverter;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.util.TextUtil;

public class AssetPosition
{
    public static final class ByDescription implements Comparator<AssetPosition>
    {
        @Override
        public int compare(AssetPosition p1, AssetPosition p2)
        {
            return TextUtil.compare(p1.getDescription(), p2.getDescription());
        }
    }

    private final SecurityPosition position;
    private final CurrencyConverter converter;
    private final LocalDate date;
    private final Money totalAssets;
    private final Money valuation;

    /* package */ AssetPosition(SecurityPosition position, CurrencyConverter converter, LocalDate date,
                    Money totalAssets)
    {
        this.position = position;
        this.converter = converter;
        this.date = date;
        this.totalAssets = totalAssets;
        this.valuation = position.calculateValue();
    }

    public Money getValuation()
    {
        return converter.convert(date, valuation);
    }

    /**
     * Returns the valuation divided by the number of shares held.
     */
    public Money getValuationPerShare()
    {
        var value = getValuation();
        if (position.getShares() == 0)
            return Money.of(value.getCurrencyCode(), 0);

        var perShare = BigDecimal.valueOf(value.getAmount()) //
                        .movePointRight(Values.Share.precision()) //
                        .divide(BigDecimal.valueOf(position.getShares()), 0, RoundingMode.HALF_UP).longValue();
        return Money.of(value.getCurrencyCode(), perShare);
    }

    public double getShare()
    {
        return (double) getValuation().getAmount() / (double) this.totalAssets.getAmount();
    }

    public String getDescription()
    {
        return position.getInvestmentVehicle().getName();
    }

    public Security getSecurity()
    {
        return position.getSecurity();
    }

    public SecurityPosition getPosition()
    {
        return position;
    }

    public InvestmentVehicle getInvestmentVehicle()
    {
        return position.getInvestmentVehicle();
    }

    @SuppressWarnings("nls")
    @Override
    public String toString()
    {
        return "AssetPosition [" + position.getInvestmentVehicle() + ", date=" + date + ", valuation=" + valuation
                        + "]";
    }

}
