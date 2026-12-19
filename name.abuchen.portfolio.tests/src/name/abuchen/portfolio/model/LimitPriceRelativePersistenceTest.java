package name.abuchen.portfolio.model;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.notNullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.instanceOf;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.Test;

import name.abuchen.portfolio.junit.SecurityBuilder;

@SuppressWarnings("nls")
public class LimitPriceRelativePersistenceTest
{
    @Test
    public void testXStreamRoundTrip() throws IOException
    {
        var client = createClientWithRelativeLimitPrice();

        var xml = ClientTestUtilities.toString(client);
        var newClient = ClientFactory.load(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));

        assertRelativeLimitPriceSurvived(newClient);
    }

    @Test
    public void testProtobufRoundTrip() throws IOException
    {
        var client = createClientWithRelativeLimitPrice();

        var writer = new ProtobufWriter();
        var stream = new ByteArrayOutputStream();
        writer.save(client, stream);

        var newClient = writer.load(new ByteArrayInputStream(stream.toByteArray()));

        assertRelativeLimitPriceSurvived(newClient);
    }

    private Client createClientWithRelativeLimitPrice()
    {
        var client = new Client();
        var security = new SecurityBuilder("EUR").addTo(client);

        var attributeType = new AttributeType(UUID.randomUUID().toString());
        attributeType.setName("Relative Limit");
        attributeType.setColumnLabel("Relative Limit");
        attributeType.setTarget(Security.class);
        attributeType.setType(LimitPriceRelative.class);
        attributeType.setConverter(LimitPriceRelativeConverter.class);
        client.getSettings().addAttributeType(attributeType);

        security.getAttributes().put(attributeType,
                        new LimitPriceRelative(LimitPrice.RelationalOperator.SMALLER, 5000));

        return client;
    }

    private void assertRelativeLimitPriceSurvived(Client client)
    {
        var attributeType = client.getSettings().getAttributeTypes()
                        .filter(t -> t.getType() == LimitPriceRelative.class) //
                        .findFirst().orElse(null);
        assertThat(attributeType, notNullValue());
        assertThat(attributeType.getConverter().getClass(), is(LimitPriceRelativeConverter.class));

        var security = client.getSecurities().get(0);
        var value = security.getAttributes().get(attributeType);
        assertThat(value, instanceOf(LimitPriceRelative.class));

        var limit = (LimitPriceRelative) value;
        assertThat(limit.getRelationalOperator(), is(LimitPrice.RelationalOperator.SMALLER));
        assertThat(limit.getValue(), is(5000L));
    }
}
