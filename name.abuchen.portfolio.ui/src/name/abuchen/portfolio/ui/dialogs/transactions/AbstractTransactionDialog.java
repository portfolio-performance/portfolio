package name.abuchen.portfolio.ui.dialogs.transactions;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.MessageFormat;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.eclipse.core.databinding.AggregateValidationStatus;
import org.eclipse.core.databinding.DataBindingContext;
import org.eclipse.core.databinding.UpdateValueStrategy;
import org.eclipse.core.databinding.beans.typed.BeanProperties;
import org.eclipse.core.databinding.beans.typed.PojoProperties;
import org.eclipse.core.databinding.conversion.IConverter;
import org.eclipse.core.databinding.conversion.text.NumberToStringConverter;
import org.eclipse.core.databinding.conversion.text.StringToNumberConverter;
import org.eclipse.core.databinding.observable.value.IObservableValue;
import org.eclipse.core.databinding.validation.MultiValidator;
import org.eclipse.core.databinding.validation.ValidationStatus;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.jface.databinding.swt.typed.WidgetProperties;
import org.eclipse.jface.databinding.viewers.typed.ViewerProperties;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.jface.fieldassist.ContentProposalAdapter;
import org.eclipse.jface.fieldassist.IContentProposalProvider;
import org.eclipse.jface.fieldassist.TextContentAdapter;
import org.eclipse.jface.viewers.ArrayContentProvider;
import org.eclipse.jface.viewers.ComboViewer;
import org.eclipse.nebula.widgets.cdatetime.CDT;
import org.eclipse.nebula.widgets.cdatetime.CDateTime;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.FocusAdapter;
import org.eclipse.swt.events.FocusEvent;
import org.eclipse.swt.events.FocusListener;
import org.eclipse.swt.events.KeyListener;
import org.eclipse.swt.events.MouseListener;
import org.eclipse.swt.layout.FormLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.forms.events.HyperlinkAdapter;
import org.eclipse.ui.forms.events.HyperlinkEvent;
import org.eclipse.ui.forms.widgets.ImageHyperlink;

import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.ui.Images;
import name.abuchen.portfolio.ui.Messages;
import name.abuchen.portfolio.ui.util.CurrencyProposalProvider;
import name.abuchen.portfolio.ui.util.CurrencyToStringConverter;
import name.abuchen.portfolio.ui.util.DatePicker;
import name.abuchen.portfolio.ui.util.DateTimeToDateConverter;
import name.abuchen.portfolio.ui.util.DateToDateTimeConverter;
import name.abuchen.portfolio.ui.util.IValidatingConverter;
import name.abuchen.portfolio.ui.util.NullableDateTimeDateSelectionProperty;
import name.abuchen.portfolio.ui.util.SimpleDateTimeDateSelectionProperty;
import name.abuchen.portfolio.ui.util.SimpleDateTimeTimeSelectionProperty;
import name.abuchen.portfolio.ui.util.StringToCurrencyConverter;
import name.abuchen.portfolio.ui.util.text.DecimalKeypadSupport;

public abstract class AbstractTransactionDialog extends TitleAreaDialog
{
    public class Input
    {
        public final Label label;
        public final Text value;
        public final Label currency;

        public Input(Composite editArea, String text)
        {
            label = new Label(editArea, SWT.LEFT);
            label.setText(text);
            value = new Text(editArea, SWT.BORDER | SWT.RIGHT);
            value.addFocusListener(new FocusAdapter()
            {
                @Override
                public void focusGained(FocusEvent e)
                {
                    value.selectAll();
                }
            });

            DecimalKeypadSupport.configure(value);

            currency = new Label(editArea, SWT.NONE);
        }

        public void bindValue(String property, String description, Values<?> values, boolean isMandatory)
        {
            StringToCurrencyConverter converter = new StringToCurrencyConverter(values);
            UpdateValueStrategy<String, Long> strategy = new UpdateValueStrategy<>();
            strategy.setAfterGetValidator(converter);
            strategy.setConverter(converter);
            if (isMandatory)
            {
                strategy.setAfterConvertValidator(
                                convertedValue -> convertedValue != null && convertedValue.longValue() > 0
                                                ? ValidationStatus.ok()
                                                : ValidationStatus.error(MessageFormat
                                                                .format(Messages.MsgDialogInputRequired, description)));
            }

            IObservableValue<String> targetObservable = WidgetProperties.text(SWT.Modify).observe(value);
            IObservableValue<Long> modelObservable = BeanProperties.value(property, Long.class).observe(model);

            context.bindValue(targetObservable, modelObservable, strategy, new UpdateValueStrategy<Long, String>()
                            .setConverter(new CurrencyToStringConverter(values)));
        }

        public void bindCurrency(String property)
        {
            IObservableValue<String> targetObservable = WidgetProperties.text().observe(currency);
            IObservableValue<String> modelObservable = BeanProperties.value(property, String.class).observe(model);
            context.bindValue(targetObservable, modelObservable);
        }

        public void bindBigDecimal(String property, String pattern)
        {
            NumberFormat format = new DecimalFormat(pattern);

            IValidatingConverter<Object, BigDecimal> converter = IValidatingConverter
                            .wrap(StringToNumberConverter.toBigDecimal());

            IObservableValue<String> targetObservable = WidgetProperties.text(SWT.Modify).observe(value);
            IObservableValue<BigDecimal> modelObservable = BeanProperties.value(property, BigDecimal.class)
                            .observe(model);

            context.bindValue(targetObservable, modelObservable, //
                            new UpdateValueStrategy<String, BigDecimal>().setAfterGetValidator(converter)
                                            .setConverter(converter),
                            new UpdateValueStrategy<BigDecimal, String>()
                                            .setConverter(NumberToStringConverter.fromBigDecimal(format)));
        }

        public void setVisible(boolean visible)
        {
            label.setVisible(visible);
            value.setVisible(visible);
            currency.setVisible(visible);
        }
    }

    public class ComboInput
    {
        public final Label label;
        public final ComboViewer value;
        public final Label currency;

        public ComboInput(Composite editArea, String text)
        {
            if (text != null)
            {
                label = new Label(editArea, SWT.RIGHT);
                label.setText(text);
            }
            else
            {
                label = null;
            }
            value = new ComboViewer(editArea);
            value.setContentProvider(new ArrayContentProvider());
            currency = new Label(editArea, SWT.NONE);
        }

        public IObservableValue<Object> bindValue(String property, String missingValueMessage)
        {
            UpdateValueStrategy<Object, Object> strategy = new UpdateValueStrategy<>();
            strategy.setAfterConvertValidator(
                            v -> v != null ? ValidationStatus.ok() : ValidationStatus.error(missingValueMessage));

            IObservableValue<Object> targetObservable = ViewerProperties.singleSelection().observe(value);
            IObservableValue<Object> modelObservable = BeanProperties.value(property).observe(model);

            context.bindValue(targetObservable, modelObservable, strategy, null);
            return targetObservable;
        }

        public void bindCurrency(String property)
        {
            IObservableValue<?> targetObservable = WidgetProperties.text().observe(currency);
            IObservableValue<?> modelObservable = BeanProperties.value(property).observe(model);
            context.bindValue(targetObservable, modelObservable);
        }
    }

    public class CurrencyInput
    {
        public final Text currencyCode;
        public final Label description;

        public CurrencyInput(Composite editArea)
        {
            List<CurrencyUnit> units = new ArrayList<>();
            units.addAll(CurrencyUnit.getAvailableCurrencyUnits());

            currencyCode = new Text(editArea, SWT.BORDER);
            currencyCode.setTextLimit(3);
            currencyCode.addFocusListener(FocusListener.focusGainedAdapter(e -> currencyCode.selectAll()));
            description = new Label(editArea, SWT.NONE);

            IContentProposalProvider provider = new CurrencyProposalProvider(units);
            ContentProposalAdapter adapter = new ContentProposalAdapter(currencyCode, new TextContentAdapter(),
                            provider, null, null);
            adapter.setPropagateKeys(true);
            adapter.setProposalAcceptanceStyle(ContentProposalAdapter.PROPOSAL_REPLACE);

            currencyCode.addKeyListener(KeyListener.keyPressedAdapter(e -> {
                if (e.keyCode == SWT.BS)
                    adapter.openProposalPopup();
            }));

            currencyCode.addMouseListener(MouseListener.mouseUpAdapter(e -> adapter.openProposalPopup()));

            currencyCode.addModifyListener(e -> {
                String code = currencyCode.getText();
                CurrencyUnit unit = CurrencyUnit.getInstance(code);
                description.setText(unit != null ? unit.getDisplayName() : ""); //$NON-NLS-1$
            });
        }

        public IObservableValue<String> bindValue(String property)
        {
            UpdateValueStrategy<String, CurrencyUnit> fieldToModel = new UpdateValueStrategy<>();
            fieldToModel.setAfterGetValidator(c -> CurrencyUnit.getInstance(c) != null ? ValidationStatus.ok()
                            : ValidationStatus.error(MessageFormat.format(Messages.MsgDialogInputRequired,
                                            Messages.ColumnCurrency)));
            fieldToModel.setConverter(IConverter
                            .create(selected -> selected.isEmpty() ? null : CurrencyUnit.getInstance(selected)));

            UpdateValueStrategy<CurrencyUnit, String> modelToField = new UpdateValueStrategy<>();
            modelToField.setConverter(IConverter.create(unit -> unit != null ? unit.getCurrencyCode() : null));

            IObservableValue<CurrencyUnit> modelObservable = BeanProperties.value(property, CurrencyUnit.class)
                            .observe(model);
            IObservableValue<String> fieldObservable = WidgetProperties.text(SWT.Modify).observe(currencyCode);
            context.bindValue(fieldObservable, modelObservable, fieldToModel, modelToField);

            return fieldObservable;
        }
    }

    public class DateTimeInput
    {
        public final Label label;
        public final DatePicker date;
        public final CDateTime time;
        public final ImageHyperlink button;

        public DateTimeInput(Composite editArea, String text)
        {
            label = new Label(editArea, SWT.RIGHT);
            label.setText(text);

            date = new DatePicker(editArea);

            time = new CDateTime(editArea, CDT.BORDER | CDT.CLOCK_24_HOUR) // NOSONAR
            {
                @Override
                public void setOpen(boolean open)
                {
                    // do nothing -> avoid NPE if user presses Strg-Space but no
                    // drop down is available
                }
            };
            time.setFormat(CDT.TIME_SHORT);
            adjustTimePattern();
            time.setButtonImage(Images.CLOCK.image());

            button = new ImageHyperlink(editArea, SWT.NONE);
            button.setImage(Images.CLOCK.image());
        }

        /*
         * Modify pattern to always create enough space for two hour-digits.
         * 'h:mm a' => 'hh:mm a'
         */
        private void adjustTimePattern()
        {
            String pattern = time.getPattern();
            if (pattern.length() > 1 && pattern.charAt(1) == ':')
            {
                time.setPattern(pattern.substring(0, 1) + pattern);
            }
        }

        public void bindDate(String property)
        {
            IObservableValue<?> targetObservable = new SimpleDateTimeDateSelectionProperty().observe(date.getControl());
            IObservableValue<?> modelObservable = BeanProperties.value(property).observe(model);
            context.bindValue(targetObservable, modelObservable);
        }

        public void bindTime(String property)
        {
            IObservableValue<?> targetObservable = new SimpleDateTimeTimeSelectionProperty().observe(time);
            IObservableValue<?> modelObservable = BeanProperties.value(property).observe(model);
            context.bindValue(targetObservable, modelObservable);
        }

        public void bindButton(Supplier<LocalTime> supplier, Consumer<LocalTime> consumer)
        {
            button.addHyperlinkListener(new HyperlinkAdapter()
            {
                @Override
                public void linkActivated(HyperlinkEvent e)
                {
                    if (LocalTime.MIDNIGHT.equals(supplier.get()))
                        consumer.accept(LocalTime.now());
                    else
                        consumer.accept(LocalTime.MIDNIGHT);
                }
            });
        }
    }

    public class OptionalDateInput
    {
        public final Button checkBox;
        public final DatePicker date;

        public OptionalDateInput(Composite editArea, String text)
        {
            checkBox = new Button(editArea, SWT.CHECK);
            checkBox.setText(text);
            date = new DatePicker(editArea);
        }

        public void bindDate(String property)
        {
            UpdateValueStrategy<LocalDate, LocalDateTime> targetToModel = new UpdateValueStrategy<>();
            targetToModel.setConverter(new DateToDateTimeConverter());

            UpdateValueStrategy<LocalDateTime, LocalDate> modelToTarget = new UpdateValueStrategy<>();
            modelToTarget.setConverter(new DateTimeToDateConverter());

            IObservableValue<LocalDate> targetObservable = new NullableDateTimeDateSelectionProperty()
                            .observe(date.getControl());
            IObservableValue<LocalDateTime> modelObservable = BeanProperties.value(property, LocalDateTime.class)
                            .observe(model);
            context.bindValue(targetObservable, modelObservable, targetToModel, modelToTarget);
        }

        public void bindLocalDate(String property)
        {
            context.bindValue(new NullableDateTimeDateSelectionProperty().observe(date.getControl()),
                            BeanProperties.value(property, LocalDate.class).observe(model));
        }

        public void setVisible(boolean visible)
        {
            checkBox.setVisible(visible);
            date.getControl().setVisible(visible);
        }
    }

    public class ExchangeRateInput extends Input
    {
        public final ImageHyperlink buttonInvertExchangeRate;

        public ExchangeRateInput(Composite editArea, String text)
        {
            super(editArea, text);

            buttonInvertExchangeRate = new ImageHyperlink(editArea, SWT.NONE);
            buttonInvertExchangeRate.setImage(Images.INVERT_EXCHANGE_RATE.image());
            buttonInvertExchangeRate.setToolTipText(Messages.BtnTooltipInvertExchangeRate);
        }

        public void bindInvertAction(Runnable invertAction)
        {
            buttonInvertExchangeRate.addHyperlinkListener(new HyperlinkAdapter()
            {
                @Override
                public void linkActivated(HyperlinkEvent e)
                {
                    invertAction.run();
                }
            });
        }

        @Override
        public void setVisible(boolean visible)
        {
            super.setVisible(visible);
            buttonInvertExchangeRate.setVisible(visible);
        }
    }

    class ModelStatusListener
    {
        public void setStatus(IStatus status)
        {
            setErrorMessage(status.getSeverity() == IStatus.OK ? null : status.getMessage());

            for (int buttonId : new int[] { IDialogConstants.OK_ID, SAVE_AND_NEW_ID })
            {
                Control button = getButton(buttonId);
                if (button != null)
                    button.setEnabled(status.getSeverity() == IStatus.OK);
            }
        }

        public IStatus getStatus()
        {
            // irrelevant
            return ValidationStatus.ok();
        }
    }

    public static final int SAVE_AND_NEW_ID = 4711;

    protected AbstractModel model;
    protected DataBindingContext context = new DataBindingContext();
    protected ModelStatusListener status = new ModelStatusListener();

    /**
     * Because users can create multiple transactions within one dialog (using
     * the 'Save & New' button), the return code of the dialog itself is of
     * little use. This boolean property tracks if at least one successful edit
     * happened (which would require the view to refresh / mark content dirty).
     */
    private boolean hasAtLeastOneSuccessfulEdit = false;

    private boolean isModeless = false;

    public AbstractTransactionDialog(Shell parentShell)
    {
        super(parentShell);
        setTitleImage(Images.BANNER.image());
    }

    /**
     * Opens the dialog without application modality and without blocking the
     * caller. Used by the manual transaction entry page so that the PDF text
     * view behind the wizard stays interactive (selectable / copyable) while a
     * transaction is entered. Must be called before {@link #open()}.
     */
    public void setModeless(boolean isModeless)
    {
        this.isModeless = isModeless;
        setBlockOnOpen(!isModeless);
    }

    protected void setModel(AbstractModel model)
    {
        this.model = model;
    }

    public boolean hasAtLeastOneSuccessfulEdit()
    {
        return hasAtLeastOneSuccessfulEdit;
    }

    @Override
    public void create()
    {
        super.create();

        setTitle(model.getHeading());
        setMessage(""); //$NON-NLS-1$

        setShellStyle(getShellStyle() | SWT.RESIZE);

        status.setStatus(AggregateValidationStatus.getStatusMaxSeverity(context.getValidationStatusProviders()));
    }

    @Override
    protected int getShellStyle()
    {
        int style = super.getShellStyle() | SWT.RESIZE;
        if (isModeless)
            style = (style & ~SWT.APPLICATION_MODAL) | SWT.MODELESS;
        return style;
    }

    @Override
    protected void createButtonsForButtonBar(Composite parent)
    {
        createButton(parent, IDialogConstants.OK_ID, Messages.LabelSave, true);
        createButton(parent, SAVE_AND_NEW_ID, Messages.LabelSaveAndNew, false);
        createButton(parent, IDialogConstants.CANCEL_ID, IDialogConstants.CANCEL_LABEL, false);
    }

    @Override
    protected Control createDialogArea(Composite parent)
    {
        Composite area = (Composite) super.createDialogArea(parent);

        Composite editArea = new Composite(area, SWT.NONE);
        FormLayout layout = new FormLayout();
        layout.marginWidth = 5;
        layout.marginHeight = 5;
        editArea.setLayout(layout);

        createFormElements(editArea);

        IObservableValue<IStatus> calculationStatus = BeanProperties.value("calculationStatus", IStatus.class) //$NON-NLS-1$
                        .observe(model);
        this.context.addValidationStatusProvider(new MultiValidator()
        {
            @Override
            protected IStatus validate()
            {
                return calculationStatus.getValue();
            }
        });

        IObservableValue<?> observable = PojoProperties.value("status").observe(status); //$NON-NLS-1$
        context.bindValue(observable, new AggregateValidationStatus(context, AggregateValidationStatus.MAX_SEVERITY));

        return editArea;
    }

    protected abstract void createFormElements(Composite editArea);

    @Override
    protected void okPressed()
    {
        model.applyChanges();

        hasAtLeastOneSuccessfulEdit = true;

        super.okPressed();
    }

    @Override
    protected final void buttonPressed(int buttonId)
    {
        if (buttonId == SAVE_AND_NEW_ID)
        {
            model.applyChanges();
            model.resetToNewTransaction();

            hasAtLeastOneSuccessfulEdit = true;

            // clear error message because users will confuse it with the
            // previously (successfully created) transaction
            setErrorMessage(null);

            getDialogArea().setFocus();
        }
        else
        {
            super.buttonPressed(buttonId);
        }
    }

    public void setAccount(Account account)
    {
    }

    public void setPortfolio(Portfolio portfolio)
    {
    }

    public void setSecurity(Security security)
    {
    }

    /**
     * make sure drop-down boxes contain the security, portfolio and account of
     * this transaction (they might be "retired" and do not show by default)
     */
    protected <T> List<T> including(List<T> list, T element)
    {
        if (element != null && !list.contains(element))
            list.add(0, element);
        return list;
    }
}
