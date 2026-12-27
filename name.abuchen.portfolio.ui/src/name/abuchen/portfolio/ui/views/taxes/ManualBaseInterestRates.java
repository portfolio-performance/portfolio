package name.abuchen.portfolio.ui.views.taxes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

import org.eclipse.jface.preference.IPreferenceStore;

import name.abuchen.portfolio.snapshot.advancelumpsum.BaseInterestRate;

/**
 * Base interest rates entered by the user, stored per portfolio file.
 */
/* package */ class ManualBaseInterestRates
{
    private static final String PREF_PREFIX = AdvanceLumpSumView.class.getSimpleName()
                    + "-manual-base-interest-rate-"; //$NON-NLS-1$

    private final IPreferenceStore preferences;

    /* package */ ManualBaseInterestRates(IPreferenceStore preferences)
    {
        this.preferences = preferences;
    }

    /* package */ Optional<BigDecimal> get(int year)
    {
        var value = preferences.getString(PREF_PREFIX + year);
        return value.isEmpty() ? Optional.empty() : Optional.of(new BigDecimal(value));
    }

    /**
     * Stores the rate unless it is the official one, so that the dialog can be
     * confirmed without turning the official rate into a manual one.
     */
    /* package */ void put(int year, BigDecimal rate)
    {
        var isOfficial = BaseInterestRate.resolve(year, Optional.empty())
                        .filter(official -> official.rate().compareTo(rate) == 0).isPresent();
        if (isOfficial)
            remove(year);
        else
            preferences.setValue(PREF_PREFIX + year, rate.toPlainString());
    }

    /* package */ void remove(int year)
    {
        preferences.setToDefault(PREF_PREFIX + year);
    }

    /** Returns null if the text is not a number. */
    /* package */ static BigDecimal parsePercent(String text)
    {
        try
        {
            var number = text.replace(',', '.').replaceFirst("%\\s*$", "").strip(); //$NON-NLS-1$ //$NON-NLS-2$
            return new BigDecimal(number).setScale(2, RoundingMode.HALF_UP);
        }
        catch (NumberFormatException e)
        {
            return null;
        }
    }
}
