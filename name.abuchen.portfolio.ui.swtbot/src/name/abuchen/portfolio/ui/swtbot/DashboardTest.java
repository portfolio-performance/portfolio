package name.abuchen.portfolio.ui.swtbot;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.TextLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swtbot.swt.finder.finders.UIThreadRunnable;
import org.eclipse.swtbot.swt.finder.results.ListResult;
import org.eclipse.swtbot.swt.finder.results.Result;
import org.eclipse.swtbot.swt.finder.utils.SWTUtils;
import org.eclipse.swtbot.swt.finder.waits.Conditions;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotMenu;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotRootMenu;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

@SuppressWarnings("nls")
public class DashboardTest
{
    private static final String DASHBOARD = "Every widget";

    @Rule
    public final PortfolioBot app = new PortfolioBot();

    @Before
    public void createDashboard()
    {
        app.openSampleFile();
        app.selectMenu("View", "Performance");
        app.waitForViewTitle("Dashboard");

        app.window().toolbarButtonWithTooltip("New dashboard").click();
        var dialog = app.dialog();
        dialog.bot().textWithLabel("Name").setText(DASHBOARD);
        dialog.bot().radio("Blank dashboard").click();
        dialog.bot().button("OK").click();
        app.window().waitUntil(Conditions.shellCloses(dialog));
        app.waitForViewTitle(DASHBOARD);
    }

    @Test
    public void testAddEveryWidget()
    {
        var footer = findFooterOfEmptyColumn();
        var count = 0;

        for (var group : newWidgetMenu(footer).menuItems())
        {
            for (var type : newWidgetMenu(footer).menu(group).menuItems())
            {
                addWidget(footer, group, type);
                count++;

                var widgets = widgets(footer);
                assertEquals(type, count, widgets.size());
                // the spacer is the only widget that does not show its label
                if (!"Vertical Spacer".equals(type))
                    assertThat(String.join("\n", texts(widgets.getLast())), containsString(type));
                app.assertNoErrorLogged(type);
            }
        }

        assertEquals("adjust the number if a widget type was added", 63, count);
    }

    /** These values do not depend on the date, because the quotes and transactions of the sample file end in 2024. */
    @Test
    public void testWidgetsShowValues()
    {
        var footer = findFooterOfEmptyColumn();

        assertEquals("16,308.78", addIndicator(footer, "Total"));
        assertEquals("16,903.39", addIndicator(footer, "Invested capital (since first transaction)"));
        assertEquals("-594.61", addIndicator(footer, "Delta (since first transaction)"));
    }

    private String addIndicator(Composite footer, String type)
    {
        addWidget(footer, "Statement of Assets", type);
        return texts(widgets(footer).getLast()).getLast();
    }

    private void addWidget(Composite footer, String group, String type)
    {
        newWidgetMenu(footer).menu(group).menu(type).click();
    }

    private SWTBotMenu newWidgetMenu(Composite footer)
    {
        Result<Menu> query = footer::getMenu;
        return new SWTBotRootMenu(UIThreadRunnable.syncExec(query)).menu("New Widget");
    }

    /** The menu of a column belongs to the area below its widgets. */
    private Composite findFooterOfEmptyColumn()
    {
        Result<Composite> query = () -> {
            var footers = new ArrayList<Composite>();
            for (var shell : Display.getDefault().getShells())
                collectColumnFooters(shell, footers);
            return footers.stream().filter(f -> f.getParent().getChildren().length == 1).findFirst().orElse(null);
        };
        return UIThreadRunnable.syncExec(query);
    }

    private static void collectColumnFooters(Composite parent, List<Composite> footers)
    {
        for (var child : parent.getChildren())
        {
            if (child instanceof Composite composite && composite.isVisible())
            {
                if (composite.getMenu() != null && composite.getChildren().length == 0)
                {
                    composite.getMenu().notifyListeners(SWT.Show, new Event());
                    if (Arrays.stream(composite.getMenu().getItems()).anyMatch(i -> "New Widget".equals(i.getText())))
                        footers.add(composite);
                    composite.getMenu().notifyListeners(SWT.Hide, new Event());
                }
                collectColumnFooters(composite, footers);
            }
        }
    }

    private List<Control> widgets(Composite footer)
    {
        ListResult<Control> query = () -> Arrays.stream(footer.getParent().getChildren()).filter(c -> c != footer)
                        .toList();
        return UIThreadRunnable.syncExec(query);
    }

    private List<String> texts(Control widget)
    {
        ListResult<String> query = () -> {
            var texts = new ArrayList<String>();
            collectTexts(widget, texts);
            return texts;
        };
        return UIThreadRunnable.syncExec(query);
    }

    private static void collectTexts(Control control, List<String> texts)
    {
        var text = switch (control.getClass().getSimpleName())
        {
            case "ColoredLabel" -> (String) privateField(control, "text");
            case "StyledLabel" -> ((TextLayout) privateField(control, "textLayout")).getText();
            default -> SWTUtils.getText(control);
        };
        if (text != null && !text.isEmpty())
            texts.add(text);

        if (control instanceof Composite composite)
        {
            for (var child : composite.getChildren())
                collectTexts(child, texts);
        }
    }

    /** The labels that paint their text themselves have no getter for it. */
    private static Object privateField(Control control, String name)
    {
        try
        {
            var field = control.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(control);
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError(e);
        }
    }
}
