package name.abuchen.portfolio.ui.util;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.RGBA;
import org.eclipse.swt.widgets.Display;

/**
 * Holds the default colors for the client data series shown in the dashboard
 * and performance charts.
 * <p>
 * The field initializers below are fallback values only. The authoritative
 * colors are defined in the CSS theme files (light.css / dark.css) under the
 * {@code DataSeries} selector and are applied via
 * {@code name.abuchen.portfolio.ui.theme.DataSeriesColorsCSS} when the theme
 * engine runs (see {@code ThemeAddon}). Because the theme is
 * always applied at startup, the CSS values - not these defaults - determine
 * what is rendered. When changing a default color, update the CSS as well.
 */
public final class DataSeriesColors
{
    private static final DataSeriesColors INSTANCE = new DataSeriesColors();

    private Color totalsColor = Colors.BLACK;

    private Color investedCapitalColor = Colors.getColor(235, 201, 52); // #EBC934;
    private Color absoluteInvestedCapitalColor = Colors.getColor(235, 201, 52); // #EBC934;

    private Color transferalsColor = Colors.DARK_GRAY;
    private Color transferalsAccumulatedColor = Display.getDefault().getSystemColor(SWT.COLOR_YELLOW);

    private Color taxesColor = Colors.RED;
    private Color taxesAccumulatedColor = Colors.RED;

    private Color absoluteDeltaColor = Display.getDefault().getSystemColor(SWT.COLOR_BLUE);
    private Color absoluteDeltaAllRecordColor = Display.getDefault().getSystemColor(SWT.COLOR_BLUE);

    private Color dividendsColor = Display.getDefault().getSystemColor(SWT.COLOR_DARK_MAGENTA);
    private Color dividendsAccumulatedColor = Display.getDefault().getSystemColor(SWT.COLOR_DARK_MAGENTA);

    private Color interestColor = Colors.DARK_GREEN;
    private Color interestAccumulatedColor = Colors.DARK_GREEN;

    private Color interestChargeColor = Colors.DARK_GREEN;
    private Color interestChargeAccumulatedColor = Colors.DARK_GREEN;

    private Color optionPremiumsColor = Colors.getColor(0, 109, 119);
    private Color optionPremiumsAccumulatedColor = Colors.getColor(0, 109, 119);

    private Color optionPremiumChargeColor = Colors.getColor(155, 86, 0);
    private Color optionPremiumChargeAccumulatedColor = Colors.getColor(155, 86, 0);

    private Color earningsColor = Colors.DARK_GREEN;
    private Color earningsAccumulatedColor = Colors.DARK_GREEN;

    private Color feesColor = Colors.GRAY;
    private Color feesAccumulatedColor = Colors.GRAY;

    private Color performanceEntirePortfolioColor = Colors.BLACK;

    private Color performancePositiveColor = Colors.BLACK;
    private Color performanceNegativeColor = Colors.BLACK;

    private DataSeriesColors()
    {
    }

    public static DataSeriesColors instance()
    {
        return INSTANCE;
    }

    public Color totalsColor()
    {
        return totalsColor;
    }

    public void setTotalsColor(RGBA color)
    {
        this.totalsColor = Colors.getColor(color.rgb);
    }

    public Color investedCapitalColor()
    {
        return investedCapitalColor;
    }

    public void setInvestedCapitalColor(RGBA color)
    {
        this.investedCapitalColor = Colors.getColor(color.rgb);
    }

    public Color absoluteInvestedCapitalColor()
    {
        return absoluteInvestedCapitalColor;
    }

    public void setAbsoluteInvestedCapitalColor(RGBA color)
    {
        this.absoluteInvestedCapitalColor = Colors.getColor(color.rgb);
    }

    public Color transferalsColor()
    {
        return transferalsColor;
    }

    public void setTransferalsColor(RGBA color)
    {
        this.transferalsColor = Colors.getColor(color.rgb);
    }

    public Color transferalsAccumulatedColor()
    {
        return transferalsAccumulatedColor;
    }

    public void setTransferalsAccumulatedColor(RGBA color)
    {
        this.transferalsAccumulatedColor = Colors.getColor(color.rgb);
    }

    public Color taxesColor()
    {
        return taxesColor;
    }

    public void setTaxesColor(RGBA color)
    {
        this.taxesColor = Colors.getColor(color.rgb);
    }

    public Color taxesAccumulatedColor()
    {
        return taxesAccumulatedColor;
    }

    public void setTaxesAccumulatedColor(RGBA color)
    {
        this.taxesAccumulatedColor = Colors.getColor(color.rgb);
    }

    public Color absoluteDeltaColor()
    {
        return absoluteDeltaColor;
    }

    public void setAbsoluteDeltaColor(RGBA color)
    {
        this.absoluteDeltaColor = Colors.getColor(color.rgb);
    }

    public Color absoluteDeltaAllRecordColor()
    {
        return absoluteDeltaAllRecordColor;
    }

    public void setAbsoluteDeltaAllRecordColor(RGBA color)
    {
        this.absoluteDeltaAllRecordColor = Colors.getColor(color.rgb);
    }

    public Color dividendsColor()
    {
        return dividendsColor;
    }

    public void setDividendsColor(RGBA color)
    {
        this.dividendsColor = Colors.getColor(color.rgb);
    }

    public Color dividendsAccumulatedColor()
    {
        return dividendsAccumulatedColor;
    }

    public void setDividendsAccumulatedColor(RGBA color)
    {
        this.dividendsAccumulatedColor = Colors.getColor(color.rgb);
    }

    public Color interestColor()
    {
        return interestColor;
    }

    public void setInterestColor(RGBA color)
    {
        this.interestColor = Colors.getColor(color.rgb);
    }

    public Color interestAccumulatedColor()
    {
        return interestAccumulatedColor;
    }

    public void setInterestAccumulatedColor(RGBA color)
    {
        this.interestAccumulatedColor = Colors.getColor(color.rgb);
    }

    public Color interestChargeColor()
    {
        return interestChargeColor;
    }

    public void setInterestChargeColor(RGBA color)
    {
        this.interestChargeColor = Colors.getColor(color.rgb);
    }

    public Color interestChargeAccumulatedColor()
    {
        return interestChargeAccumulatedColor;
    }

    public void setInterestChargeAccumulatedColor(RGBA color)
    {
        this.interestChargeAccumulatedColor = Colors.getColor(color.rgb);
    }

    public Color optionPremiumsColor()
    {
        return optionPremiumsColor;
    }

    public void setOptionPremiumsColor(RGBA color)
    {
        this.optionPremiumsColor = Colors.getColor(color.rgb);
    }

    public Color optionPremiumsAccumulatedColor()
    {
        return optionPremiumsAccumulatedColor;
    }

    public void setOptionPremiumsAccumulatedColor(RGBA color)
    {
        this.optionPremiumsAccumulatedColor = Colors.getColor(color.rgb);
    }

    public Color optionPremiumChargeColor()
    {
        return optionPremiumChargeColor;
    }

    public void setOptionPremiumChargeColor(RGBA color)
    {
        this.optionPremiumChargeColor = Colors.getColor(color.rgb);
    }

    public Color optionPremiumChargeAccumulatedColor()
    {
        return optionPremiumChargeAccumulatedColor;
    }

    public void setOptionPremiumChargeAccumulatedColor(RGBA color)
    {
        this.optionPremiumChargeAccumulatedColor = Colors.getColor(color.rgb);
    }

    public Color earningsColor()
    {
        return earningsColor;
    }

    public void setEarningsColor(RGBA color)
    {
        this.earningsColor = Colors.getColor(color.rgb);
    }

    public Color earningsAccumulatedColor()
    {
        return earningsAccumulatedColor;
    }

    public void setEarningsAccumulatedColor(RGBA color)
    {
        this.earningsAccumulatedColor = Colors.getColor(color.rgb);
    }

    public Color feesColor()
    {
        return feesColor;
    }

    public void setFeesColor(RGBA color)
    {
        this.feesColor = Colors.getColor(color.rgb);
    }

    public Color feesAccumulatedColor()
    {
        return feesAccumulatedColor;
    }

    public void setFeesAccumulatedColor(RGBA color)
    {
        this.feesAccumulatedColor = Colors.getColor(color.rgb);
    }

    public Color performanceEntirePortfolioColor()
    {
        return performanceEntirePortfolioColor;
    }

    public void setPerformanceEntirePortfolioColor(RGBA color)
    {
        this.performanceEntirePortfolioColor = Colors.getColor(color.rgb);
    }

    public Color performancePositiveColor()
    {
        return performancePositiveColor;
    }

    public void setPerformancePositiveColor(RGBA color)
    {
        this.performancePositiveColor = Colors.getColor(color.rgb);
    }

    public Color performanceNegativeColor()
    {
        return performanceNegativeColor;
    }

    public void setPerformanceNegativeColor(RGBA color)
    {
        this.performanceNegativeColor = Colors.getColor(color.rgb);
    }
}
