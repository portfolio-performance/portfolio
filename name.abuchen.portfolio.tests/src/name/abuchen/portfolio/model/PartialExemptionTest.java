package name.abuchen.portfolio.model;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

import java.io.IOException;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import name.abuchen.portfolio.Messages;

@SuppressWarnings("nls")
public class PartialExemptionTest
{
    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private Locale defaultLocale;

    @Before
    public void setupLocale()
    {
        defaultLocale = Locale.getDefault();
        Locale.setDefault(Locale.GERMANY);
    }

    @After
    public void resetLocale()
    {
        Locale.setDefault(defaultLocale);
    }

    @Test
    public void testNewFileHasAttributeForGermanLocale()
    {
        var expectations = Map.of(Locale.GERMANY, true, Locale.GERMAN, true, Locale.forLanguageTag("en-DE"), true,
                        Locale.forLanguageTag("de-AT"), false, Locale.US, false);
        expectations.forEach((locale, expected) -> {
            Locale.setDefault(locale);
            assertThat(locale.toLanguageTag(), countAttributes(new Client()), is(expected ? 1L : 0L));
        });
    }

    @Test
    public void testLoadingAddsMissingAttributeOnce() throws IOException
    {
        for (var flags : List.of(EnumSet.of(SaveFlag.XML), EnumSet.of(SaveFlag.BINARY, SaveFlag.COMPRESSED)))
        {
            Locale.setDefault(Locale.US);
            var file = tempFolder.newFile();
            ClientFactory.saveAs(new Client(), file, null, flags);
            assertThat(countAttributes(ClientFactory.load(file, null, new NullProgressMonitor())), is(0L));

            Locale.setDefault(Locale.GERMANY);
            var client = ClientFactory.load(file, null, new NullProgressMonitor());
            assertThat(countAttributes(client), is(1L));

            ClientFactory.saveAs(client, file, null, flags);
            assertThat(countAttributes(ClientFactory.load(file, null, new NullProgressMonitor())), is(1L));
        }
    }

    private long countAttributes(Client client)
    {
        return client.getSettings().getAttributeTypes().filter(ClientSettings::isPartialExemption).count();
    }

    @Test
    public void testSelectionCoversStatutoryRatesOnly()
    {
        var rates = new Double[] { 0.0, 0.15, 0.3, 0.6, 0.8 };
        assertThat(PartialExemption.getLabels().length, is(rates.length));
        for (var index = 0; index < rates.length; index++)
        {
            assertThat(PartialExemption.valueAt(index), is(rates[index]));
            assertThat(PartialExemption.indexOf(rates[index]), is(index));
        }

        assertThat(PartialExemption.getLabels()[2], is("30,00% - " + Messages.PartialExemptionEquityFund));
        assertThat(PartialExemption.indexOf(0.25), is(-1));
        assertThat(PartialExemption.indexOf(null), is(-1));
        assertThat(PartialExemption.valueAt(-1), is(nullValue()));
    }
}
