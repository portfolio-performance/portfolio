package name.abuchen.portfolio.ui.wizards.datatransfer;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import org.junit.Test;

import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.ui.wizards.datatransfer.NewSecurityDialog.NewSecurityModel;

@SuppressWarnings("nls")
public class NewSecurityModelTest
{
    private final Client client = new Client();

    @Test
    public void testMissingOrUnknownCurrencyFallsBackToTheBaseCurrency()
    {
        assertThat(new NewSecurityModel(client, new Security("A", null)).getCurrencyCode(),
                        is(client.getBaseCurrency()));
        assertThat(new NewSecurityModel(client, new Security("A", "???")).getCurrencyCode(),
                        is(client.getBaseCurrency()));
        assertThat(new NewSecurityModel(client, new Security("A", CurrencyUnit.USD)).getCurrencyCode(),
                        is(CurrencyUnit.USD));
    }

    @Test
    public void testSecurityIsChangedOnlyWhenApplied()
    {
        var security = new Security(null, CurrencyUnit.EUR);
        var model = new NewSecurityModel(client, security);

        model.setName(" New security ");
        model.setCurrencyCode(CurrencyUnit.USD);
        assertThat(security.getCurrencyCode(), is(CurrencyUnit.EUR));

        model.applyChanges();
        assertThat(security.getName(), is("New security"));
        assertThat(security.getCurrencyCode(), is(CurrencyUnit.USD));
    }
}
