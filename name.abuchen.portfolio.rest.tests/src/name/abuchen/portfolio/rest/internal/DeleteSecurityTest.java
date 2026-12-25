package name.abuchen.portfolio.rest.internal;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Assert;
import org.junit.Test;

import name.abuchen.portfolio.junit.PortfolioBuilder;
import name.abuchen.portfolio.junit.SecurityBuilder;
import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Taxonomy;
import name.abuchen.portfolio.model.Watchlist;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.rest.spi.WriteDetail.Kind;

@SuppressWarnings("nls")
public class DeleteSecurityTest
{
    @Test
    public void testUnreferencedSecurityIsDeleted()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);

        SecuritiesHandler.delete(client, security.getUUID());

        assertThat(client.getSecurities().isEmpty(), is(true));
    }

    @Test
    public void testUnreferencedSecurityMarksClientDirty()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        var dirty = new AtomicBoolean();
        client.addPropertyChangeListener("dirty", event -> dirty.set(true));

        SecuritiesHandler.delete(client, security.getUUID());

        assertThat(dirty.get(), is(true));
    }

    @Test
    public void testSecurityWithTransactionsIs409AndModelUnchanged()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        new PortfolioBuilder().buy(security, "2024-01-02", Values.Share.factorize(100), Values.Amount.factorize(1000))
                        .addTo(client);

        try
        {
            SecuritiesHandler.delete(client, security.getUUID());
            Assert.fail("expected ApiException");
        }
        catch (ApiException e)
        {
            assertThat(e.getStatus(), is(409));
            assertThat(e.getType(), is("delete-blocked"));
            assertThat(e.getErrors().get(0).field(), is("transactions"));
            assertThat(client.getSecurities().size(), is(1));
        }
    }

    /**
     * The block belongs before the question: nobody is asked to approve a deletion
     * that could not happen. Measured live on the sibling route, which asked first
     * and refused afterwards - the habit this is meant to avoid.
     */
    @Test
    public void testDescribeRefusesAReferencedSecurityBeforeAnyoneIsAsked()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        new PortfolioBuilder().buy(security, "2024-01-02", Values.Share.factorize(100), Values.Amount.factorize(1000))
                        .addTo(client);

        try
        {
            SecuritiesHandler.describeDeletion(client, security.getUUID(), "datei");
            Assert.fail("a deletion that cannot happen was accepted for the prompt");
        }
        catch (ApiException e)
        {
            assertThat(e.getStatus(), is(409));
            assertThat(e.getType(), is("delete-blocked"));
            assertThat(e.getErrors().get(0).field(), is("transactions"));
        }

        assertThat(client.getSecurities().size(), is(1));
    }

    /** the instrument leaves its watchlists and classes with it, so the prompt names them */
    @Test
    public void testDescribeNamesTheListsAndClassesThatLoseTheInstrument()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        var watchlist = new Watchlist();
        watchlist.setName("Core");
        watchlist.addSecurity(security);
        client.addWatchlist(watchlist);
        var other = new Watchlist();
        other.setName("Other");
        client.addWatchlist(other);
        var taxonomy = new Taxonomy("Regions");
        var root = new Classification("root", "Regions");
        taxonomy.setRootNode(root);
        var world = new Classification(root, "world", "World");
        root.addChild(world);
        world.addAssignment(new Classification.Assignment(security));
        client.addTaxonomy(taxonomy);

        assertThat(SecuritiesHandler.describeDeletion(client, security.getUUID(), "f").details(),
                        is(List.of(ApprovalDetail.item(Kind.LEFT_WATCHLIST, "Core"),
                                        ApprovalDetail.item(Kind.LEFT_CLASS, "Regions / World"))));
    }

    @Test
    public void testDescribeNamesTheInstrumentItWouldDelete()
    {
        var client = new Client();
        var security = new SecurityBuilder().addTo(client);
        security.setName("ACME");

        var facts = SecuritiesHandler.describeDeletion(client, security.getUUID(), "datei");

        assertThat(facts.fileLabel(), is("datei"));
        assertThat(facts.subjectType(), is("instrument"));
        assertThat(facts.subjectName(), is("ACME \u00B7 DE0001"));
        // a delete has no second side to name, and the describer does not decide
        // which operation a session grant is remembered under
        assertThat(facts.details().isEmpty(), is(true));
        assertThat(facts.operation(), is(nullValue()));

        assertThat("describing does not delete", client.getSecurities().size(), is(1));
    }

    /** an instrument the file does not have is turned away, not named by its uuid */
    @Test
    public void testDescribeRefusesAnInstrumentNobodyHas()
    {
        try
        {
            SecuritiesHandler.describeDeletion(new Client(), "00000000-0000-0000-0000-000000000000", "datei");
            Assert.fail("an unknown instrument was accepted for the prompt");
        }
        catch (ApiException e)
        {
            assertThat(e.getStatus(), is(404));
        }
    }
}
