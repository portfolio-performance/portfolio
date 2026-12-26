package name.abuchen.portfolio.ui.views.payments;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;

import org.eclipse.e4.core.di.annotations.Optional;
import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.ActionContributionItem;
import org.eclipse.jface.action.IContributionItem;
import org.eclipse.jface.action.IMenuManager;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.action.Separator;
import org.eclipse.jface.action.ToolBarManager;
import org.eclipse.jface.preference.IPreferenceStore;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;

import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.CostMethod;
import name.abuchen.portfolio.money.CurrencyConverterImpl;
import name.abuchen.portfolio.money.ExchangeRateProviderFactory;
import name.abuchen.portfolio.snapshot.filter.ClientFilter;
import name.abuchen.portfolio.ui.Images;
import name.abuchen.portfolio.ui.Messages;
import name.abuchen.portfolio.ui.UIConstants;
import name.abuchen.portfolio.ui.editor.AbstractFinanceView;
import name.abuchen.portfolio.ui.util.ClientFilterMenu;
import name.abuchen.portfolio.ui.util.DropDown;
import name.abuchen.portfolio.ui.util.LabelOnly;
import name.abuchen.portfolio.ui.util.SimpleAction;
import name.abuchen.portfolio.ui.views.panes.HistoricalPricesPane;
import name.abuchen.portfolio.ui.views.panes.InformationPanePage;
import name.abuchen.portfolio.ui.views.panes.SecurityEventsPane;
import name.abuchen.portfolio.ui.views.panes.SecurityPriceChartPane;
import name.abuchen.portfolio.ui.views.panes.TradesPane;
import name.abuchen.portfolio.ui.views.panes.TransactionsPane;
import name.abuchen.portfolio.ui.views.payments.PaymentsViewModel.Mode;
import name.abuchen.portfolio.util.TextUtil;

public class PaymentsView extends AbstractFinanceView
{
    @Inject
    private Client client;

    @Inject
    private IPreferenceStore preferences;

    @Inject
    private ExchangeRateProviderFactory factory;

    private PaymentsViewInput viewInput;
    private ClientFilterMenu clientFilterMenu;
    private DropDown clientFilterDropDown;
    private PaymentsViewModel model;

    private CTabFolder folder;

    @Inject
    @Optional
    public void setup(@Named(UIConstants.Parameter.VIEW_PARAMETER) PaymentsViewInput viewInput)
    {
        this.viewInput = viewInput;
    }

    @PostConstruct
    public void setupModel()
    {
        if (viewInput == null)
            viewInput = PaymentsViewInput.fromPreferences(preferences, client);

        CurrencyConverterImpl converter = new CurrencyConverterImpl(factory, client.getBaseCurrency());
        model = new PaymentsViewModel(converter, client);
        setToContext(PaymentsViewModel.class.getName(), model);

        // setup filter
        clientFilterMenu = new ClientFilterMenu(client, preferences, filter -> {
            viewInput.setClientFilterId(clientFilterMenu.getSelectedItem().getId());
            updateFilteredClient();
            model.recalculate();
        });
        clientFilterMenu.addDefinitionsChangedListener(this::dashboardFilterDefinitionChanged);

        // set initial Filter
        loadSavedFilterIdAndSetFilteredClientToModel();

        model.configure(viewInput.getYear(), viewInput.getMode(), viewInput.isUseGrossValue(),
                        viewInput.isUseConsolidateRetired(), viewInput.getCostMethod());

        model.setHideTotalsAtTheTop(preferences.getBoolean(PaymentsViewInput.TOP));
        model.setHideTotalsAtTheBottom(preferences.getBoolean(PaymentsViewInput.BOTTOM));

        model.addUpdateListener(() -> {
            viewInput.setYear(model.getStartYear());
            viewInput.setMode(model.getMode());
            viewInput.setUseGrossValue(model.usesGrossValue());
            viewInput.setUseConsolidateRetired(model.usesConsolidateRetired());
            viewInput.setCostMethod(model.getCostMethod());
        });
    }

    private void setFilteredClient(Client filteredClient)
    {
        model.setFilteredClient(filteredClient);
        setToContext(UIConstants.Context.FILTERED_CLIENT, filteredClient);
    }

    private void setFilteredClientToModel(ClientFilter filter)
    {
        setFilteredClient(filter.filter(client));
    }

    private void loadSavedFilterIdAndSetFilteredClientToModel()
    {
        // only the widget's own selection belongs in the menu; the dashboard
        // filter is applied separately and would otherwise show up as checked
        viewInput.getClientFilterId().filter(id -> !id.isEmpty())
                        .flatMap(clientFilterMenu::selectItemFromClientFilterId);

        updateFilteredClient();
    }

    private ClientFilterMenu.Item getDashboardFilterItem()
    {
        if (clientFilterMenu == null || viewInput == null)
            return null;
        return viewInput.getDashboardFilterId().filter(id -> !id.isEmpty())
                        .flatMap(id -> clientFilterMenu.getAllItems().filter(item -> item.getId().equals(id)).findAny())
                        .orElse(null);
    }

    private boolean hasActiveFilter()
    {
        return (clientFilterMenu != null && clientFilterMenu.hasActiveFilter()) || getDashboardFilterItem() != null;
    }

    private void updateFilterDisplay()
    {
        if (clientFilterDropDown != null)
            clientFilterDropDown.setImage(hasActiveFilter() ? Images.GROUPEDACCOUNTS_ON : Images.GROUPEDACCOUNTS);
        updateTitle(getDefaultTitle());
    }

    private void clearDashboardFilter()
    {
        viewInput.setDashboardFilterId(""); //$NON-NLS-1$
        updateFilteredClient();
        updateFilterDisplay();
        model.recalculate();
    }

    private void dashboardFilterDefinitionChanged(Set<String> changedFilterIds)
    {
        String dashboardFilterId = viewInput.getDashboardFilterId().orElse(""); //$NON-NLS-1$
        if (dashboardFilterId.isEmpty() || !changedFilterIds.contains(dashboardFilterId))
            return;

        // if the widget selected the same filter, its regular listener already
        // refreshed the view
        if (clientFilterMenu.getSelectedItem().getId().equals(dashboardFilterId))
            return;

        updateFilteredClient();
        if (folder != null && !folder.isDisposed())
            updateFilterDisplay();
        model.recalculate();
    }

    /**
     * Applies the widget filter on top of the dashboard filter, if both are
     * active. The dashboard filter remains the outer boundary, so the drill-down
     * includes only accounts and portfolios selected in both places. An explicit
     * widget filter narrows the result again even when it has the same ID as the
     * dashboard filter. Without a widget filter only the dashboard filter
     * applies.
     */
    private void updateFilteredClient()
    {
        ClientFilterMenu.Item widgetItem = clientFilterMenu.getSelectedItem();
        ClientFilterMenu.Item dashboardItem = getDashboardFilterItem();

        if (dashboardItem == null)
        {
            setFilteredClientToModel(widgetItem.getFilter());
        }
        else
        {
            setFilteredClient(
                            ClientFilterMenu.applyFilter(widgetItem.getFilter(), dashboardItem.getFilter(), client));
        }
    }

    @Override
    public void notifyModelUpdated()
    {
        // reload client filter, in case its data is outdated
        loadSavedFilterIdAndSetFilteredClientToModel();

        model.recalculate();

        if (folder != null && !folder.isDisposed())
            updateFilterDisplay();
    }

    @Override
    protected String getDefaultTitle()
    {
        if (clientFilterMenu == null)
            return model.getMode().getLabel();

        List<String> filters = new ArrayList<>();
        if (clientFilterMenu.hasActiveFilter())
            filters.add(clientFilterMenu.getSelectedItem().getLabel());

        ClientFilterMenu.Item dashboardItem = getDashboardFilterItem();
        if (dashboardItem != null)
            filters.add(MessageFormat.format(Messages.LabelClientFilterDashboard, dashboardItem.getLabel()));

        return filters.isEmpty() ? model.getMode().getLabel()
                        : model.getMode().getLabel() + " : " + String.join(" + ", filters); //$NON-NLS-1$ //$NON-NLS-2$
    }

    @Override
    protected void addViewButtons(ToolBarManager toolBarManager)
    {
        for (PaymentsViewModel.Mode mode : PaymentsViewModel.Mode.values())
        {
            ActionContributionItem item = new ActionContributionItem( //
                            new SimpleAction(TextUtil.tooltip(mode.getLabel()), a -> {
                                model.setMode(mode);
                                updateIcons(toolBarManager);
                                updateTitle(getDefaultTitle());
                            }));
            item.setMode(ActionContributionItem.MODE_FORCE_TEXT);
            toolBarManager.add(item);
        }

        updateIcons(toolBarManager);
    }

    private void updateIcons(ToolBarManager toolBarManager)
    {
        int index = 0;
        for (IContributionItem item : toolBarManager.getItems())
        {
            Images image = index == model.getMode().ordinal() ? Images.VIEW_SELECTED : Images.VIEW;
            ((ActionContributionItem) item).getAction().setImageDescriptor(image.descriptor());
            index++;
        }
    }

    @Override
    protected void addButtons(ToolBarManager toolBar)
    {
        toolBar.add(new StartYearSelectionDropDown(model));

        clientFilterDropDown = new DropDown(Messages.MenuChooseClientFilter,
                        hasActiveFilter() ? Images.GROUPEDACCOUNTS_ON : Images.GROUPEDACCOUNTS, SWT.NONE,
                        this::menuAboutToShowFilter);
        clientFilterDropDown.addDisposeListener(event -> clientFilterMenu.dispose());
        clientFilterMenu.addListener(f -> updateFilterDisplay());

        toolBar.add(clientFilterDropDown);

        toolBar.add(new DropDown(Messages.MenuExportData, Images.EXPORT, SWT.NONE, manager -> {
            final int itemCount = folder.getItemCount();
            for (int ii = 0; ii < itemCount; ii++)
            {
                PaymentsTab tab = (PaymentsTab) folder.getItem(ii).getData();
                if (tab != null)
                    tab.addExportActions(manager);
            }
        }));

        toolBar.add(new DropDown(Messages.MenuConfigureView, Images.CONFIG, SWT.NONE, manager -> {

            EnumSet<Mode> supportGrossValue = EnumSet.of(Mode.DIVIDENDS, Mode.INTEREST, Mode.EARNINGS);
            if (supportGrossValue.contains(model.getMode()))
            {
                Action action = new SimpleAction(Messages.LabelUseGrossValue,
                                a -> model.setUseGrossValue(!model.usesGrossValue()));
                action.setChecked(model.usesGrossValue());
                manager.add(action);
            }

            if (model.getMode().includesTradeProfitLoss())
            {
                var costMethodMenu = new MenuManager(Messages.LabelCostMethod);
                manager.add(costMethodMenu);

                var action = new SimpleAction(CostMethod.FIFO.getLabel(), //
                                a -> model.setCostMethod(CostMethod.FIFO));
                action.setChecked(model.getCostMethod().useFifo());
                costMethodMenu.add(action);

                action = new SimpleAction(CostMethod.MOVING_AVERAGE.getLabel(),
                                a -> model.setCostMethod(CostMethod.MOVING_AVERAGE));
                action.setChecked(!model.getCostMethod().useFifo());
                costMethodMenu.add(action);
            }

            manager.add(new Separator());

            Action action = new SimpleAction(Messages.LabelPaymentsUseConsolidateRetired,
                            a -> model.setUseConsolidateRetired(!model.usesConsolidateRetired()));
            action.setChecked(model.usesConsolidateRetired());
            manager.add(action);

            PaymentsTab tab = (PaymentsTab) folder.getSelection().getData();
            if (tab != null)
            {
                manager.add(new Separator());
                tab.addConfigActions(manager);
            }
        }));
    }

    private void menuAboutToShowFilter(IMenuManager manager)
    {
        ClientFilterMenu.Item dashboardItem = getDashboardFilterItem();
        if (dashboardItem != null)
        {
            manager.add(new LabelOnly(
                            MessageFormat.format(Messages.LabelClientFilterDashboard, dashboardItem.getLabel())));
            manager.add(new SimpleAction(Messages.LabelClientFilterClearDashboard, a -> clearDashboardFilter()));
            manager.add(new Separator());
        }

        clientFilterMenu.menuAboutToShow(manager);
    }

    @Override
    protected Control createBody(Composite parent)
    {
        folder = new CTabFolder(parent, SWT.BORDER);

        createTab(folder, Images.VIEW_TABLE, PaymentsPerMonthMatrixTab.class);
        createTab(folder, Images.VIEW_TABLE, PaymentsPerQuarterMatrixTab.class);
        createTab(folder, Images.VIEW_TABLE, PaymentsPerYearMatrixTab.class);
        createChartTab(folder, Images.VIEW_BARCHART, new PaymentsPerMonthChartBuilder());
        createChartTab(folder, Images.VIEW_BARCHART, new PaymentsPerQuarterChartBuilder());
        createChartTab(folder, Images.VIEW_BARCHART, new PaymentsPerYearChartBuilder());
        createChartTab(folder, Images.VIEW_LINECHART, new PaymentsAccumulatedChartBuilder());
        createTab(folder, Images.CALENDAR_OFF, PaymentsYearlyOverviewTab.class);
        createTab(folder, Images.VIEW_TABLE, TransactionsTab.class);

        int tab = viewInput.getTab();
        if (tab < 0 || tab > 7)
            tab = 0;
        folder.setSelection(tab);
        folder.addDisposeListener(e -> viewInput.setTab(folder.getSelectionIndex()));

        folder.addDisposeListener(e -> viewInput.writeToPreferences(preferences, client));

        return folder;
    }

    private void createTab(CTabFolder folder, Images image, Class<? extends PaymentsTab> tabClass)
    {
        PaymentsTab tab = this.make(tabClass, model);
        Control control = tab.createControl(folder);
        CTabItem item = new CTabItem(folder, SWT.NONE);
        item.setText(tab.getLabel());
        item.setControl(control);
        item.setData(tab);
        item.setImage(image.image());
    }

    private void createChartTab(CTabFolder folder, Images image, PaymentsChartBuilder chartBuilder)
    {
        PaymentsChartTab tab = this.make(PaymentsChartTab.class, model);
        tab.setChartBuilder(chartBuilder);
        Control control = tab.createControl(folder);
        CTabItem item = new CTabItem(folder, SWT.NONE);
        item.setText(tab.getLabel());
        item.setControl(control);
        item.setData(tab);
        item.setImage(image.image());
    }

    @Override
    protected void addPanePages(List<InformationPanePage> pages)
    {
        pages.add(make(PaymentsTooltipPane.class));
        pages.add(make(SecurityPriceChartPane.class));
        pages.add(make(HistoricalPricesPane.class));
        pages.add(make(TransactionsPane.class));
        pages.add(make(TradesPane.class));
        pages.add(make(SecurityEventsPane.class));
    }
}
