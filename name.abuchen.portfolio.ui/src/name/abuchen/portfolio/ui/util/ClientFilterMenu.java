package name.abuchen.portfolio.ui.util;

import java.lang.ref.WeakReference;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.eclipse.jface.action.IMenuListener;
import org.eclipse.jface.action.IMenuManager;
import org.eclipse.jface.action.Separator;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.preference.IPreferenceStore;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.widgets.Display;

import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ConfigurationSet;
import name.abuchen.portfolio.model.ConfigurationSet.Configuration;
import name.abuchen.portfolio.model.ConfigurationSet.WellKnownConfigurationSets;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.snapshot.filter.ClientFilter;
import name.abuchen.portfolio.snapshot.filter.PortfolioClientFilter;
import name.abuchen.portfolio.snapshot.filter.ReadOnlyAccount;
import name.abuchen.portfolio.snapshot.filter.ReadOnlyPortfolio;
import name.abuchen.portfolio.ui.Messages;
import name.abuchen.portfolio.ui.PortfolioPlugin;
import name.abuchen.portfolio.ui.dialogs.EditClientFilterDialog;
import name.abuchen.portfolio.ui.dialogs.ListSelectionDialog;
import name.abuchen.portfolio.ui.util.action.MenuContribution;
import name.abuchen.portfolio.ui.util.viewers.LocaleSenstiveViewerComparator;

public final class ClientFilterMenu implements IMenuListener
{
    private static final Map<Client, List<WeakReference<ClientFilterMenu>>> MENUS = new WeakHashMap<>();

    public static class Item
    {
        /** unique and stable identifier for a filter */
        private final String id;

        /** user-provided label or automatically constructed label */
        private String label;

        /** comma separated list of account or portfolio uuids */
        private String uuids;

        // transient to avoid Gson serialization
        private transient ClientFilter filter; // NOSONAR

        public Item(String id, String label, String uuids, ClientFilter filter)
        {
            this.id = id;
            this.label = label;
            this.uuids = Objects.requireNonNull(uuids);
            this.filter = filter;
        }

        public String getId()
        {
            return id;
        }

        public String getLabel()
        {
            return label;
        }

        public void setLabel(String label)
        {
            this.label = label;
        }

        public String getUUIDs()
        {
            return uuids;
        }

        public void setUUIDs(String uuids)
        {
            this.uuids = uuids;
        }

        public ClientFilter getFilter()
        {
            return filter;
        }

        @Override
        public String toString()
        {
            return label;
        }
    }

    private record ReloadResult(boolean selectedChanged, Set<String> changedFilterIds)
    {
    }

    private final Client client;
    private final IPreferenceStore preferences;
    private final List<Consumer<ClientFilter>> listeners = new ArrayList<>();
    private final List<Consumer<Set<String>>> definitionListeners = new ArrayList<>();

    private List<Item> defaultItems = new ArrayList<>();
    private LinkedList<Item> customItems = new LinkedList<>();
    private Item selectedItem;
    private ConfigurationSet filterConfig;

    public ClientFilterMenu(Client client, IPreferenceStore preferences)
    {
        this.client = client;
        this.preferences = preferences;
        this.filterConfig = client.getSettings()
                        .getConfigurationSet(WellKnownConfigurationSets.CLIENT_FILTER_DEFINITIONS);

        selectedItem = new Item("", Messages.PerformanceChartLabelEntirePortfolio, "", //$NON-NLS-1$ //$NON-NLS-2$
                        ClientFilter.NO_FILTER);
        defaultItems.add(selectedItem);

        client.getActivePortfolios().forEach(portfolio -> {
            defaultItems.add(new Item(portfolio.getUUID(), portfolio.getName(), portfolio.getUUID(),
                            new PortfolioClientFilter(portfolio)));
            defaultItems.add(new Item(portfolio.getUUID() + "," + portfolio.getReferenceAccount().getUUID(), //$NON-NLS-1$
                            portfolio.getName() + " + " + portfolio.getReferenceAccount().getName(), //$NON-NLS-1$
                            portfolio.getUUID() + "," + portfolio.getReferenceAccount().getUUID(), //$NON-NLS-1$
                            new PortfolioClientFilter(portfolio, portfolio.getReferenceAccount())));
        });

        loadCustomItems();
        register(this);
    }

    public ClientFilterMenu(Client client, IPreferenceStore preferences, Consumer<ClientFilter> listener)
    {
        this(client, preferences);
        this.listeners.add(listener);
    }

    private static void register(ClientFilterMenu menu)
    {
        synchronized (MENUS)
        {
            var menus = MENUS.computeIfAbsent(menu.client, c -> new ArrayList<>());
            menus.removeIf(ref -> ref.get() == null);
            menus.add(new WeakReference<>(menu));
        }
    }

    private static List<ClientFilterMenu> getRegisteredMenus(Client client)
    {
        List<ClientFilterMenu> result = new ArrayList<>();
        synchronized (MENUS)
        {
            var menus = MENUS.get(client);
            if (menus == null)
                return result;

            var iterator = menus.iterator();
            while (iterator.hasNext())
            {
                ClientFilterMenu menu = iterator.next().get();
                if (menu == null)
                    iterator.remove();
                else
                    result.add(menu);
            }
        }
        return result;
    }

    private void loadCustomItems()
    {
        reloadCustomItems();
    }

    /**
     * Replaces the cached custom items with the persisted definitions while
     * keeping the shared list instance and the current selection intact.
     */
    private ReloadResult reloadCustomItems()
    {
        Item previous = selectedItem;
        boolean wasCustomSelected = customItems.contains(previous);

        Map<String, Item> existing = new HashMap<>();
        customItems.forEach(item -> existing.put(item.getId(), item));

        Set<String> changedFilterIds = new HashSet<>();
        List<Item> loaded = new ArrayList<>();
        filterConfig.getConfigurations().forEach(conf -> {
            buildItem(conf.getUUID(), conf.getName(), conf.getData(), client).ifPresent(item -> {
                Item old = existing.remove(item.getId());
                if (old != null && Objects.equals(old.getLabel(), item.getLabel())
                                && Objects.equals(old.getUUIDs(), item.getUUIDs()))
                {
                    loaded.add(old);
                }
                else
                {
                    changedFilterIds.add(item.getId());
                    loaded.add(item);
                }
            });
        });
        changedFilterIds.addAll(existing.keySet());

        customItems.clear();
        customItems.addAll(loaded);

        if (!wasCustomSelected)
            return new ReloadResult(false, changedFilterIds);

        String previousId = previous.getId();
        Item refreshed = customItems.stream().filter(item -> item.getId().equals(previousId)).findAny().orElse(null);
        if (refreshed == null)
        {
            selectedItem = defaultItems.get(0);
            return new ReloadResult(true, changedFilterIds);
        }

        selectedItem = refreshed;
        return new ReloadResult(previous != refreshed, changedFilterIds);
    }

    private void persistCustomItems()
    {
        // keep in mind: filters could be deleted or filter data changed. So
        // first delete all stored filters and store current ones
        filterConfig.clear();
        customItems.forEach(cf -> filterConfig.add(new Configuration(cf.getId(), cf.getLabel(), cf.getUUIDs())));
    }

    /**
     * Stores the current custom items and refreshes all other menus of the same
     * client. Used by views that edit the shared custom items directly.
     */
    public void storeCustomItems()
    {
        persistCustomItems();
        refreshMenus(this, false);
    }

    /**
     * Unregisters this menu from cross-menu refreshes. Must be called when the
     * owning view or widget is disposed.
     */
    public void dispose()
    {
        synchronized (MENUS)
        {
            var menus = MENUS.get(client);
            if (menus != null)
            {
                menus.removeIf(ref -> {
                    ClientFilterMenu menu = ref.get();
                    return menu == null || menu == this;
                });
                if (menus.isEmpty())
                    MENUS.remove(client);
            }
        }

        listeners.clear();
        definitionListeners.clear();
    }

    private void refreshMenus(ClientFilterMenu source, boolean notifySource)
    {
        List<ClientFilterMenu> menus = getRegisteredMenus(client);
        List<ReloadResult> results = new ArrayList<>(menus.size());

        // reload all menus before notifying any listener so that update tasks
        // started by a listener already see the new filter definitions
        for (ClientFilterMenu menu : menus)
        {
            try
            {
                results.add(menu.reloadCustomItems());
            }
            catch (RuntimeException e)
            {
                PortfolioPlugin.log(e);
                results.add(new ReloadResult(false, Collections.emptySet()));
            }
        }

        for (int ii = 0; ii < menus.size(); ii++)
        {
            ClientFilterMenu menu = menus.get(ii);
            ReloadResult result = results.get(ii);

            if (result.selectedChanged() || (notifySource && menu == source))
                notifySelectedListeners(menu);

            if (menu != source && !result.changedFilterIds().isEmpty())
                notifyDefinitionListeners(menu, result.changedFilterIds());
        }

        client.touch();
    }

    private static void notifySelectedListeners(ClientFilterMenu menu)
    {
        for (var listener : new ArrayList<>(menu.listeners))
        {
            try
            {
                listener.accept(menu.selectedItem.filter);
            }
            catch (RuntimeException e)
            {
                PortfolioPlugin.log(e);
            }
        }
    }

    private static void notifyDefinitionListeners(ClientFilterMenu menu, Set<String> changedFilterIds)
    {
        for (var listener : new ArrayList<>(menu.definitionListeners))
        {
            try
            {
                listener.accept(changedFilterIds);
            }
            catch (RuntimeException e)
            {
                PortfolioPlugin.log(e);
            }
        }
    }

    @Override
    public void menuAboutToShow(IMenuManager manager)
    {
        reloadCustomItems();

        defaultItems.forEach(item -> {
            manager.add(new MenuContribution(item.label, () -> {
                selectedItem = item;
                listeners.forEach(l -> l.accept(item.filter));
            }, item.equals(selectedItem)));
        });

        manager.add(new Separator());
        customItems.forEach(item -> {
            manager.add(new MenuContribution(item.label, () -> {
                selectedItem = item;
                listeners.forEach(l -> l.accept(item.filter));
            }, item.equals(selectedItem)));
        });

        manager.add(new Separator());
        manager.add(new SimpleAction(Messages.LabelClientFilterNew, a -> createCustomFilter()));
        manager.add(new SimpleAction(Messages.LabelClientFilterManage, a -> editCustomFilter()));
    }

    public void editCustomFilter()
    {
        reloadCustomItems();

        if (customItems.isEmpty())
        {
            MessageDialog.openInformation(Display.getDefault().getActiveShell(), Messages.LabelInfo, MessageFormat
                            .format(Messages.LabelClientFilterNoCustomFilterExisting, Messages.LabelClientFilterNew));
            return;
        }

        final boolean isCustomItemSelected = customItems.contains(selectedItem);

        EditClientFilterDialog dialog = new EditClientFilterDialog(Display.getDefault().getActiveShell(), client,
                        preferences);
        dialog.setItems(customItems);
        dialog.open();

        // previously selected custom filter was deleted in dialog --> select
        // default filter item
        if (isCustomItemSelected && !customItems.contains(selectedItem))
            selectedItem = defaultItems.get(0);

        persistCustomItems();

        // Always update listeners because filter definitions may also be applied
        // indirectly, for example as the dashboard filter of a drill-down, even
        // when this menu keeps a different selection.
        refreshMenus(this, true);
    }

    /**
     * Opens a dialog to create a new custom filter. Optionally returns the
     * newly created filter.
     */
    public Optional<Item> createCustomFilter()
    {
        reloadCustomItems();

        LabelProvider labelProvider = new LabelProvider()
        {
            @Override
            public Image getImage(Object element)
            {
                return LogoManager.instance().getDefaultColumnImage(element, client.getSettings());
            }
        };
        ListSelectionDialog dialog = new ListSelectionDialog(Display.getDefault().getActiveShell(), labelProvider);

        dialog.setTitle(Messages.LabelClientFilterDialogTitle);
        dialog.setMessage(Messages.LabelClientFilterDialogMessage);
        dialog.setPropertyLabel(Messages.ColumnName);
        dialog.setViewerComparator(new LocaleSenstiveViewerComparator(labelProvider));

        List<Object> elements = new ArrayList<>();
        elements.addAll(client.getPortfolios());
        elements.addAll(client.getAccounts());
        dialog.setElements(elements);

        if (dialog.open() == Window.OK)
        {
            Object[] selected = dialog.getResult();
            if (selected.length > 0)
            {
                Item newItem = buildItem(UUID.randomUUID().toString(), dialog.getProperty(), selected);

                String label = dialog.getProperty();
                if (!label.isEmpty())
                    newItem.label = label;

                selectedItem = newItem;
                customItems.add(newItem);

                filterConfig.add(new Configuration(newItem.getId(), newItem.getLabel(), newItem.getUUIDs()));
                refreshMenus(this, true);

                return Optional.of(newItem);
            }
        }

        return Optional.empty();
    }

    public static Optional<Item> buildItem(String id, String name, String uuids, Client client)
    {
        if (uuids == null || uuids.isEmpty())
            return Optional.empty();

        String[] tokens = uuids.split(","); //$NON-NLS-1$
        if (tokens.length == 0)
            return Optional.empty();

        Map<String, Object> uuid2object = new HashMap<>();
        client.getPortfolios().forEach(p -> uuid2object.put(p.getUUID(), p));
        client.getAccounts().forEach(a -> uuid2object.put(a.getUUID(), a));

        // lenient parsing: a token is "uuid" or "uuid:weight". An unknown UUID
        // is dropped; a malformed or out-of-range weight is ignored (element
        // kept at 100%). The persistence layer must never throw when loading.
        var elements = new ArrayList<Object>();
        var weights = new HashMap<Object, Integer>();

        for (var token : tokens)
        {
            String uuid = token;
            Integer weight = null;

            int separator = token.indexOf(':');
            if (separator >= 0)
            {
                uuid = token.substring(0, separator);
                weight = parseWeight(token.substring(separator + 1));
            }

            var element = uuid2object.get(uuid);
            if (element == null)
                continue;

            elements.add(element);
            if (weight != null)
                weights.put(element, weight);
        }

        if (elements.isEmpty())
            return Optional.empty();

        return Optional.of(buildItem(id, name, elements.toArray(), weights));
    }

    private static Integer parseWeight(String value)
    {
        try
        {
            int weight = Integer.parseInt(value.trim());
            if (weight < 1 || weight > Classification.ONE_HUNDRED_PERCENT)
                return null;
            return weight;
        }
        catch (NumberFormatException e)
        {
            return null;
        }
    }

    private static Item buildItem(String ident, String label, Object[] selected)
    {
        return buildItem(ident, label, selected, Collections.emptyMap());
    }

    private static Item buildItem(String ident, String label, Object[] selected, Map<Object, Integer> weights)
    {
        List<Portfolio> portfolios = Arrays.stream(selected).filter(Portfolio.class::isInstance).map(o -> (Portfolio) o)
                        .toList();
        List<Account> accounts = Arrays.stream(selected).filter(Account.class::isInstance).map(o -> (Account) o)
                        .toList();

        if (label.isEmpty())
            label = Arrays.stream(selected).map(String::valueOf).collect(Collectors.joining(", ")); //$NON-NLS-1$

        PortfolioClientFilter filter = new PortfolioClientFilter(portfolios, accounts, weights);

        return new Item(ident, label, buildUUIDs(filter), filter);
    }

    /**
     * Serializes the elements of the filter as a comma-separated list of
     * {@code uuid} or {@code uuid:weight} tokens. The weight suffix is only
     * emitted when the element is weighted below 100%, keeping the string clean
     * and backward-compatible.
     */
    public static String buildUUIDs(PortfolioClientFilter filter)
    {
        return Arrays.stream(filter.getAllElements()).map(o -> {
            String uuid = o instanceof Account account ? account.getUUID() : ((Portfolio) o).getUUID();
            int weight = filter.getWeight(o);
            return weight == Classification.ONE_HUNDRED_PERCENT ? uuid : uuid + ":" + weight; //$NON-NLS-1$
        }).collect(Collectors.joining(",")); //$NON-NLS-1$
    }

    /**
     * Applies the inner filter on top of the outer filter against the original
     * client. When both filters are {@link PortfolioClientFilter}s, their
     * elements are intersected and weights are combined without scaling
     * already scaled transactions twice.
     */
    public static Client applyFilter(ClientFilter filter, ClientFilter outerFilter, Client client)
    {
        ClientFilter inner = filter == null ? ClientFilter.NO_FILTER : filter;
        ClientFilter outer = outerFilter == null ? ClientFilter.NO_FILTER : outerFilter;

        if (inner == ClientFilter.NO_FILTER)
            return outer.filter(client);
        if (outer == ClientFilter.NO_FILTER)
            return inner.filter(client);

        if (inner instanceof PortfolioClientFilter innerPortfolio
                        && outer instanceof PortfolioClientFilter outerPortfolio)
            return compose(outerPortfolio, innerPortfolio).filter(client);

        return inner.filter(outer.filter(client));
    }

    private static PortfolioClientFilter compose(PortfolioClientFilter outer, PortfolioClientFilter inner)
    {
        Map<Object, Object> innerElements = new HashMap<>();
        for (Object element : inner.getAllElements())
            innerElements.put(unwrapElement(element), element);

        var portfolios = new ArrayList<Portfolio>();
        var accounts = new ArrayList<Account>();
        var weights = new HashMap<Object, Integer>();

        for (Object outerElement : outer.getAllElements())
        {
            Object original = unwrapElement(outerElement);
            Object innerElement = innerElements.get(original);
            if (innerElement == null)
                continue;

            int weight = Math.min(outer.getWeight(outerElement), inner.getWeight(innerElement));
            if (original instanceof Portfolio portfolio)
            {
                portfolios.add(portfolio);
                if (weight < Classification.ONE_HUNDRED_PERCENT)
                    weights.put(portfolio, weight);
            }
            else if (original instanceof Account account)
            {
                accounts.add(account);
                if (weight < Classification.ONE_HUNDRED_PERCENT)
                    weights.put(account, weight);
            }
        }

        return new PortfolioClientFilter(portfolios, accounts, weights);
    }

    private static Object unwrapElement(Object element)
    {
        if (element instanceof Portfolio portfolio)
            return ReadOnlyPortfolio.unwrap(portfolio);
        if (element instanceof Account account)
            return ReadOnlyAccount.unwrap(account);
        return element;
    }

    public boolean hasActiveFilter()
    {
        return defaultItems.indexOf(selectedItem) != 0;
    }

    public ClientFilter getSelectedFilter()
    {
        return selectedItem.filter;
    }

    public Item getSelectedItem()
    {
        return selectedItem;
    }

    public void addListener(Consumer<ClientFilter> listener)
    {
        listeners.add(listener);
    }

    /**
     * Registers a listener that is notified with the changed filter IDs when a
     * custom filter definition changes, even if this menu's own selection is
     * unaffected.
     */
    public void addDefinitionsChangedListener(Consumer<Set<String>> listener)
    {
        definitionListeners.add(listener);
    }

    public Stream<Item> getAllItems()
    {
        return Stream.concat(defaultItems.stream(), customItems.stream());
    }

    public List<Item> getCustomItems()
    {
        return Collections.unmodifiableList(customItems);
    }

    public LinkedList<Item> getModifiableCustomItems()
    {
        return customItems;
    }

    public ConfigurationSet getfilterConfig()
    {
        return filterConfig;
    }

    public void select(Item item)
    {
        selectedItem = item;
    }

    public void trackSelectedFilterConfigurationKey(String key)
    {
        selectClientFilter(key);

        this.addListener(filter -> saveSelectedFilter(client, key, this.getSelectedItem().getId()));
    }

    public void selectClientFilter(String configurationKey)
    {
        getSelectedFilterId(client, configurationKey).ifPresent(clientFilterId -> this.getAllItems()
                        .filter(item -> item.getId().equals(clientFilterId)).findAny().ifPresent(this::select));
    }

    public Optional<Item> selectItemFromClientFilterId(String clientFilterId)
    {
        Optional<Item> optionalItem = this.getAllItems().filter(item -> item.getId().equals(clientFilterId)).findAny();
        optionalItem.ifPresent(this::select);
        return optionalItem;
    }

    public static void saveSelectedFilter(Client client, String key, String clientFilterId)
    {
        var set = client.getSettings().getConfigurationSet(WellKnownConfigurationSets.CLIENT_FILTER_SELECTION);

        set.lookup(key).ifPresentOrElse(config -> config.setData(clientFilterId),
                        () -> set.add(new Configuration(key, "", clientFilterId))); //$NON-NLS-1$

        client.touch();
    }

    public static Optional<String> getSelectedFilterId(Client client, String key)
    {
        return client.getSettings().getConfigurationSet(WellKnownConfigurationSets.CLIENT_FILTER_SELECTION).lookup(key)
                        .map(Configuration::getData);
    }
}
