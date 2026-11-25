package name.abuchen.portfolio.ui.util.viewers;

import org.eclipse.jface.viewers.CellEditor;
import org.eclipse.jface.viewers.ComboBoxCellEditor;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;

import name.abuchen.portfolio.model.Adaptor;
import name.abuchen.portfolio.model.Attributable;
import name.abuchen.portfolio.model.AttributeType;
import name.abuchen.portfolio.model.PartialExemption;

/**
 * Edits an attribute by selecting one of the statutory partial exemption rates
 * of § 20 InvStG instead of entering a free percentage.
 */
public class PartialExemptionEditingSupport extends AttributeEditingSupport
{
    public PartialExemptionEditingSupport(AttributeType attribute)
    {
        super(attribute);
    }

    @Override
    public CellEditor createEditor(Composite composite)
    {
        return new ComboBoxCellEditor(composite, PartialExemption.getLabels(), SWT.READ_ONLY);
    }

    @Override
    public Object getValue(Object element)
    {
        var attributes = Adaptor.adapt(Attributable.class, element).getAttributes();
        return PartialExemption.indexOf((Double) attributes.get(attribute));
    }

    @Override
    public void setValue(Object element, Object value)
    {
        var attributes = Adaptor.adapt(Attributable.class, element).getAttributes();
        var newValue = PartialExemption.valueAt((Integer) value);
        var oldValue = attributes.get(attribute);

        if (newValue != null && !newValue.equals(oldValue))
        {
            attributes.put(attribute, newValue);
            notify(element, newValue, oldValue);
        }
    }
}
