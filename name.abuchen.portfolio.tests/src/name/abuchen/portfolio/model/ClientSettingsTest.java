package name.abuchen.portfolio.model;

import static org.hamcrest.CoreMatchers.instanceOf;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.not;
import static org.hamcrest.CoreMatchers.sameInstance;
import static org.hamcrest.MatcherAssert.assertThat;

import java.util.List;

import org.junit.Test;

import name.abuchen.portfolio.model.AttributeType.ImageConverter;

@SuppressWarnings("nls")
public class ClientSettingsTest
{
    private final Client client = new Client();
    private final ClientSettings settings = client.getSettings();

    @Test
    public void testDefaultLogoAttributeIsReused()
    {
        var count = settings.getAttributeTypes().count();
        var logo = settings.getOptionalLogoAttributeType(Security.class).orElseThrow();

        assertThat(settings.getOrCreateLogoAttributeType(Security.class), sameInstance(logo));
        assertThat(settings.getAttributeTypes().count(), is(count));
    }

    @Test
    public void testNewFileHasLogoAttributesForAllTargets()
    {
        for (var type : List.of(Security.class, Account.class, Portfolio.class, InvestmentPlan.class))
        {
            var logo = settings.getOptionalLogoAttributeType(type).orElseThrow();
            var dark = settings.getOptionalDarkLogoAttributeType(type).orElseThrow();

            assertThat(logo.getId(), is("logo"));
            assertThat(dark.getId(), is("logoDark"));
            assertThat(dark.getName(), is(ClientSettings.LOGO_DARK_ATTRIBUTE_NAME));
            assertThat(dark.getConverter(), instanceOf(ImageConverter.class));
        }
    }

    @Test
    public void testDarkLogoAttributeIsCreatedOnDemandPerTarget()
    {
        // files created by older versions
        settings.clearAttributeTypes();

        var dark = settings.getOrCreateDarkLogoAttributeType(Security.class);

        assertThat(dark.getId(), is("logoDark"));
        assertThat(settings.getOrCreateDarkLogoAttributeType(Security.class), sameInstance(dark));

        assertThat(settings.getOptionalDarkLogoAttributeType(Account.class).isPresent(), is(false));
        assertThat(settings.getOrCreateDarkLogoAttributeType(Account.class).getId(), is("logoDark"));
    }

    @Test
    public void testCreatedDarkLogoAttributeIsNotAddedToSettings()
    {
        settings.clearAttributeTypes();

        settings.createDarkLogoAttributeType(Security.class);

        assertThat(settings.getAttributeTypes().count(), is(0L));
    }

    @Test
    public void testRenamedLogoAttributeKeepsItsImage()
    {
        var security = new Security();
        var renamed = settings.getOptionalLogoAttributeType(Security.class).orElseThrow();
        security.getAttributes().put(renamed, "old");
        renamed.setName("Icon");

        var logo = settings.getOrCreateLogoAttributeType(Security.class);
        security.getAttributes().put(logo, "new");

        assertThat(logo.getId(), not(renamed.getId()));
        assertThat(security.getAttributes().get(renamed), is("old"));
        assertThat(security.getAttributes().get(logo), is("new"));
    }

    @Test
    public void testRenamedDarkLogoAttributeKeepsItsImage()
    {
        var security = new Security();
        var renamed = settings.getOrCreateDarkLogoAttributeType(Security.class);
        security.getAttributes().put(renamed, "old");
        renamed.setName("Icon");

        var dark = settings.getOrCreateDarkLogoAttributeType(Security.class);
        security.getAttributes().put(dark, "new");

        assertThat(dark.getId(), not(renamed.getId()));
        assertThat(security.getAttributes().get(renamed), is("old"));
        assertThat(security.getAttributes().get(dark), is("new"));
    }
}
