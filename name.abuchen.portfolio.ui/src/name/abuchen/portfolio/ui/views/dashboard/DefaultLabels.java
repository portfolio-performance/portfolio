package name.abuchen.portfolio.ui.views.dashboard;

import java.lang.reflect.Modifier;
import java.util.Optional;

import name.abuchen.portfolio.model.Dashboard;
import name.abuchen.portfolio.ui.Messages;

/**
 * Keeps default labels in the language of the user interface. The value of
 * {@link Dashboard.Config#DEFAULT_LABEL} is either a message key or
 * {@link #WIDGET_TYPE}; labels without a value are kept as they are.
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

    /** separates the label of the widget type from the data series */
    /* package */ static final String SEPARATOR = ", "; //$NON-NLS-1$

    private static final String KEY = Dashboard.Config.DEFAULT_LABEL.name();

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
        return widget.getConfiguration().containsKey(KEY);
    }

    public static void clear(Dashboard.Widget widget)
    {
        widget.getConfiguration().remove(KEY);
    }

    public static void clear(Dashboard dashboard)
    {
        dashboard.getConfiguration().remove(KEY);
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
        var marker = widget.getConfiguration().get(KEY);
        if (marker == null)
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
        if (!widget.getConfiguration().containsKey(KEY) && isDerivedFrom(typeLabel, widget.getLabel()))
            markAsDefault(widget);

        update(widget, typeLabel, suffix);
    }

    private static boolean isDerivedFrom(String typeLabel, String label)
    {
        return label != null && (label.equals(typeLabel) || label.startsWith(typeLabel + SEPARATOR));
    }

    private static String typeLabel(WidgetDelegate<?> delegate)
    {
        return WidgetFactory.valueOf(delegate.getWidget().getType()).getLabel();
    }

    public static void update(Dashboard dashboard)
    {
        var marker = dashboard.getConfiguration().get(KEY);
        if (marker != null)
            currentText(marker).ifPresent(dashboard::setName);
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
}
