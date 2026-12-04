package name.abuchen.portfolio.ui.wizards.security;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.sameInstance;
import static org.hamcrest.MatcherAssert.assertThat;

import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.model.AttributeType;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ClientSettings;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.ui.wizards.security.EditSecurityModel.AttributeDesignation;

@SuppressWarnings("nls")
public class EditSecurityModelTest
{
    private final Client client = new Client();
    private final ClientSettings settings = client.getSettings();
    private final Security security = new Security("TEST", CurrencyUnit.EUR);

    @Before
    public void setUp()
    {
        client.addSecurity(security);

        // files created by older versions do not have the dark logo
        settings.getAttributeTypes().filter(t -> "logoDark".equals(t.getId())).toList()
                        .forEach(settings::removeAttributeType);
    }

    @Test
    public void testDarkLogoIsOfferedWithoutChangingTheFile()
    {
        var count = settings.getAttributeTypes().count();
        var model = new EditSecurityModel(client, security);

        assertThat(findDarkLogo(model).getName(), is(ClientSettings.LOGO_DARK_ATTRIBUTE_NAME));

        model.applyChanges();

        assertThat(settings.getAttributeTypes().count(), is(count));
    }

    @Test
    public void testDarkLogoIsAddedToTheFileWhenSaved()
    {
        var model = new EditSecurityModel(client, security);
        var type = findDarkLogo(model);
        model.getAttributes().add(new AttributeDesignation(type, "image"));

        assertThat(settings.getOptionalDarkLogoAttributeType(Security.class).isPresent(), is(false));

        model.applyChanges();

        var dark = settings.getOptionalDarkLogoAttributeType(Security.class).orElseThrow();
        assertThat(dark, sameInstance(type));
        assertThat(security.getAttributes().get(dark), is("image"));
    }

    @Test
    public void testExistingDarkLogoIsOfferedOnce()
    {
        var dark = settings.getOrCreateDarkLogoAttributeType(Security.class);

        assertThat(findDarkLogo(new EditSecurityModel(client, security)), sameInstance(dark));
    }

    private AttributeType findDarkLogo(EditSecurityModel model)
    {
        var types = model.getAvailableAttributeTypes().stream().filter(t -> "logoDark".equals(t.getId())).toList();
        assertThat(types.size(), is(1));
        return types.get(0);
    }
}
