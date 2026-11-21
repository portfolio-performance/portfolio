package name.abuchen.portfolio.ui.wizards.datatransfer;

import java.text.MessageFormat;

import org.eclipse.core.databinding.validation.MultiValidator;
import org.eclipse.core.databinding.validation.ValidationStatus;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Shell;

import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.ui.Messages;
import name.abuchen.portfolio.ui.dialogs.AbstractDialog;
import name.abuchen.portfolio.ui.util.BindingHelper;

/**
 * Asks for the currency because some search providers always return the base
 * currency, and it cannot be changed once there are transactions.
 */
public class NewSecurityDialog extends AbstractDialog
{
    public static class NewSecurityModel extends BindingHelper.Model
    {
        private final Security security;

        private String name;
        private String currencyCode;

        public NewSecurityModel(Client client, Security security)
        {
            super(client);

            this.security = security;
            this.name = security.getName();
            this.currencyCode = CurrencyUnit.getInstance(security.getCurrencyCode()) != null
                            ? security.getCurrencyCode()
                            : client.getBaseCurrency();
        }

        public String getName()
        {
            return name;
        }

        public void setName(String name)
        {
            firePropertyChange("name", this.name, this.name = name); //$NON-NLS-1$
        }

        public String getCurrencyCode()
        {
            return currencyCode;
        }

        public void setCurrencyCode(String currencyCode)
        {
            firePropertyChange("currencyCode", this.currencyCode, this.currencyCode = currencyCode); //$NON-NLS-1$
        }

        @Override
        public void applyChanges()
        {
            security.setName(name.trim());
            security.setCurrencyCode(currencyCode);
        }
    }

    public NewSecurityDialog(Shell parentShell, Client client, Security security)
    {
        super(parentShell, Messages.SecurityMenuNewSecurity, new NewSecurityModel(client, security));
    }

    @Override
    protected void createFormElements(Composite editArea)
    {
        var name = bindings().bindStringInput(editArea, Messages.ColumnName, "name", SWT.NONE); //$NON-NLS-1$
        bindings().bindCurrencyCodeCombo(editArea, Messages.ColumnCurrency, "currencyCode", false); //$NON-NLS-1$

        getBindingContext().addValidationStatusProvider(new MultiValidator()
        {
            @Override
            protected IStatus validate()
            {
                var value = name.getValue();
                return value == null || value.isBlank()
                                ? ValidationStatus.error(MessageFormat.format(Messages.MsgDialogInputRequired,
                                                Messages.ColumnName))
                                : ValidationStatus.ok();
            }
        });
    }
}
