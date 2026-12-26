package name.abuchen.portfolio.ui.swtbot;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.eclipse.swtbot.swt.finder.widgets.SWTBotTree;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotTreeItem;
import org.junit.Rule;
import org.junit.Test;

@SuppressWarnings("nls")
public class TaxonomyTest
{
    private static final String SECURITY = "NVIDIA Corp.";
    private static final String UNASSIGNED = "Without Classification";

    @Rule
    public final PortfolioBot app = new PortfolioBot();

    @Test
    public void testAssignSecurity()
    {
        app.openSampleFile();
        app.selectMenu("View", "Asset Allocation");
        app.waitForViewTitle("Asset Allocation");

        var tree = app.window().tree();
        var unassigned = tree.expandNode(UNASSIGNED);
        assertTrue(unassigned.getNodes().contains(SECURITY));
        var value = value(tree, unassigned.getNode(SECURITY));
        var target = tree.expandNode("Asset Allocation").getNode("Risk-Based Portfolio Part (World Portfolio)");
        var before = value(tree, target);

        target.select();
        target.contextMenu("Assign").menu(SECURITY).click();

        assertTrue(target.getNodes().contains(SECURITY));
        assertFalse(tree.expandNode(UNASSIGNED).getNodes().contains(SECURITY));
        assertTrue(value > 0);
        assertEquals(before + value, value(tree, target), 0.011);
        app.assertNoErrorLogged("assignment");
    }

    private double value(SWTBotTree tree, SWTBotTreeItem item)
    {
        return Double.parseDouble(item.cell(tree.columns().indexOf("ACTUAL Value")).replace(",", ""));
    }
}
