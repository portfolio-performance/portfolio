package name.abuchen.portfolio.ui.views.dashboard;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.Objects;
import java.util.Optional;
import java.util.ResourceBundle;

import name.abuchen.portfolio.model.Dashboard;
import name.abuchen.portfolio.ui.Messages;
import name.abuchen.portfolio.ui.preferences.LanguagePreferencePage.Language;

/**
 * Keeps default labels in the language of the user interface. The value of
 * {@link Dashboard.Config#DEFAULT_LABEL} is a message key, {@link #WIDGET_TYPE}
 * or {@link #CUSTOM}. Labels without a value are from files created before the
 * marker existed and are compared with the default texts of all languages.
 */
public final class DefaultLabels
{
    public enum TemplateLabel
    {
        // widget types by name: loading WidgetFactory requires a display

        DASHBOARD("LabelDashboard", null), //$NON-NLS-1$
        DASHBOARD_USE("DescriptionDashboardUse", "DESCRIPTION"), //$NON-NLS-1$ //$NON-NLS-2$
        KEY_INDICATORS("LabelKeyIndicators", "HEADING"), //$NON-NLS-1$ //$NON-NLS-2$
        LAST_DAY("LabelTTWROROneDay", "HEADING"), //$NON-NLS-1$ //$NON-NLS-2$
        RISK_INDICATORS("LabelRiskIndicators", "HEADING"), //$NON-NLS-1$ //$NON-NLS-2$
        CALCULATION("PerformanceTabCalculation", "HEADING"), //$NON-NLS-1$ //$NON-NLS-2$
        EARNINGS("LabelEarnings", "HEADING"); //$NON-NLS-1$ //$NON-NLS-2$

        private final String key;
        private final String widgetType;

        private TemplateLabel(String key, String widgetType)
        {
            this.key = key;
            this.widgetType = widgetType;
        }

        public String getKey()
        {
            return key;
        }

        /**
         * Returns null for the name of a dashboard.
         */
        public String getWidgetType()
        {
            return widgetType;
        }

        public String getText()
        {
            return currentText(key).orElseThrow(() -> new IllegalArgumentException(key));
        }
    }

    /* package */ static final String WIDGET_TYPE = "type"; //$NON-NLS-1$
    /* package */ static final String CUSTOM = "custom"; //$NON-NLS-1$

    /** separates the label of the widget type from the data series */
    /* package */ static final String SEPARATOR = ", "; //$NON-NLS-1$

    private static final String KEY = Dashboard.Config.DEFAULT_LABEL.name();
    private static final String BUNDLE_NAME = "name.abuchen.portfolio.ui.messages"; //$NON-NLS-1$

    private static List<ResourceBundle> bundles;
    private static Map<String, List<String>> keysByText;

    private DefaultLabels()
    {
    }

    public static void markAsDefault(Dashboard.Widget widget)
    {
        widget.getConfiguration().put(KEY, WIDGET_TYPE);
    }

    public static void setLabel(Dashboard.Widget widget, TemplateLabel label)
    {
        widget.setLabel(label.getText());
        widget.getConfiguration().put(KEY, label.getKey());
    }

    public static void setDefaultName(Dashboard dashboard)
    {
        dashboard.setName(TemplateLabel.DASHBOARD.getText());
        dashboard.getConfiguration().put(KEY, TemplateLabel.DASHBOARD.getKey());
    }

    public static boolean isDefault(Dashboard.Widget widget)
    {
        var marker = widget.getConfiguration().get(KEY);
        return marker != null && !CUSTOM.equals(marker);
    }

    public static void clear(Dashboard.Widget widget)
    {
        widget.getConfiguration().put(KEY, CUSTOM);
    }

    public static void clear(Dashboard dashboard)
    {
        dashboard.getConfiguration().put(KEY, CUSTOM);
    }

    public static void reset(WidgetDelegate<?> delegate)
    {
        markAsDefault(delegate.getWidget());
        update(delegate);
    }

    public static void update(WidgetDelegate<?> delegate)
    {
        update(delegate.getWidget(), typeLabel(delegate), delegate.getDefaultLabelSuffix());
    }

    /* package */ static void update(Dashboard.Widget widget, String typeLabel, String suffix)
    {
        if (!widget.getConfiguration().containsKey(KEY))
            detect(widget, typeLabel, suffix);

        var marker = widget.getConfiguration().get(KEY);
        if (marker == null || CUSTOM.equals(marker))
            return;

        var label = WIDGET_TYPE.equals(marker) ? Optional.of(typeLabel + suffix) : currentText(marker);
        label.ifPresent(widget::setLabel);
    }

    public static void updateDataSeries(WidgetDelegate<?> delegate)
    {
        updateDataSeries(delegate.getWidget(), typeLabel(delegate), delegate.getDefaultLabelSuffix());
    }

    /* package */ static void updateDataSeries(Dashboard.Widget widget, String typeLabel, String suffix)
    {
        // files without marker: the label must not name the previous series
        if (!widget.getConfiguration().containsKey(KEY) && namesDataSeries(widget.getLabel(), typeLabel))
            markAsDefault(widget);

        update(widget, typeLabel, suffix);
    }

    private static String typeLabel(WidgetDelegate<?> delegate)
    {
        return WidgetFactory.valueOf(delegate.getWidget().getType()).getLabel();
    }

    public static void update(Dashboard dashboard)
    {
        var configuration = dashboard.getConfiguration();

        if (!configuration.containsKey(KEY))
        {
            var key = TemplateLabel.DASHBOARD.getKey();
            configuration.put(KEY, textsOf(key).contains(dashboard.getName()) ? key : CUSTOM);
        }

        var marker = configuration.get(KEY);
        if (!CUSTOM.equals(marker))
            currentText(marker).ifPresent(dashboard::setName);
    }

    /* package */ static void detect(Dashboard.Widget widget, String typeLabel, String suffix)
    {
        var label = widget.getLabel();
        if (label == null)
            return;

        // messages sharing a text (e.g. "Total") have different translations,
        // which could match a custom label
        var keys = keysOf(typeLabel);

        if (label.equals(typeLabel + suffix) || (keys.size() == 1
                        && textsOf(keys.get(0)).stream().anyMatch(t -> label.equals(t + suffix))))
        {
            markAsDefault(widget);
            return;
        }

        for (TemplateLabel template : TemplateLabel.values())
        {
            if (widget.getType().equals(template.getWidgetType()) && textsOf(template.getKey()).contains(label))
            {
                widget.getConfiguration().put(KEY, template.getKey());
                return;
            }
        }

        // a renamed data series cannot be told from a custom text: leave the
        // label unmarked until the user selects another data series
        if (suffix.isEmpty() || !namesDataSeries(label, typeLabel))
            clear(widget);
    }

    private static boolean namesDataSeries(String label, String typeLabel)
    {
        return label != null && (label.startsWith(typeLabel + SEPARATOR)
                        || keysOf(typeLabel).stream().flatMap(key -> textsOf(key).stream())
                                        .anyMatch(t -> label.startsWith(t + SEPARATOR)));
    }

    /* package */ static Optional<String> currentText(String key)
    {
        try
        {
            var field = Messages.class.getField(key);
            return field.getType() == String.class && Modifier.isStatic(field.getModifiers())
                            ? Optional.ofNullable((String) field.get(null))
                            : Optional.empty();
        }
        catch (NoSuchFieldException | IllegalAccessException e)
        {
            return Optional.empty();
        }
    }

    /* package */ static List<String> textsOf(String key)
    {
        var answer = new ArrayList<String>();
        currentText(key).ifPresent(answer::add);

        for (ResourceBundle bundle : getBundles())
        {
            if (bundle.containsKey(key))
                answer.add(bundle.getString(key));
        }

        return answer;
    }

    private static synchronized List<String> keysOf(String text)
    {
        if (keysByText == null)
        {
            keysByText = new HashMap<>();

            for (Field field : Messages.class.getFields())
            {
                currentText(field.getName()).ifPresent(
                                t -> keysByText.computeIfAbsent(t, k -> new ArrayList<>()).add(field.getName()));
            }
        }

        return keysByText.getOrDefault(text, List.of());
    }

    private static synchronized List<ResourceBundle> getBundles()
    {
        if (bundles == null)
        {
            var locales = new ArrayList<Locale>();
            locales.add(Locale.ROOT);
            for (Language language : Language.values())
            {
                if (language.getCode() != null)
                    locales.add(Locale.forLanguageTag(language.getCode()));
            }

            // regional translations which are not listed as language
            locales.add(Locale.forLanguageTag("pt-BR")); //$NON-NLS-1$
            locales.add(Locale.forLanguageTag("zh-TW")); //$NON-NLS-1$

            var control = ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

            bundles = locales.stream().map(locale -> {
                try
                {
                    return ResourceBundle.getBundle(BUNDLE_NAME, locale, DefaultLabels.class.getClassLoader(),
                                    control);
                }
                catch (MissingResourceException e)
                {
                    return null;
                }
            }).filter(Objects::nonNull).distinct().toList();
        }

        return bundles;
    }
}
