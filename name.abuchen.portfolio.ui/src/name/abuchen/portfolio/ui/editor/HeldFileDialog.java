package name.abuchen.portfolio.ui.editor;

import java.io.File;
import java.text.MessageFormat;
import java.time.LocalDateTime;
import java.time.ZoneId;

import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.swt.widgets.Shell;

import name.abuchen.portfolio.model.OpenFileMarker;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.ui.Messages;

/* package */ final class HeldFileDialog
{
    private HeldFileDialog()
    {
    }

    /**
     * The message takes the file name, host, time, and marker path, in this
     * order.
     */
    static boolean confirm(Shell shell, String message, String proceedLabel, File file, OpenFileMarker.Holder holder)
    {
        var host = holder.host() != null ? holder.host() : Messages.LabelUnknown;
        var since = holder.since() != null
                        ? Values.DateTime.format(LocalDateTime.ofInstant(holder.since(), ZoneId.systemDefault()))
                        : Messages.LabelUnknown;

        var dialog = new MessageDialog(shell, Messages.LabelFileOpenElsewhere, null,
                        MessageFormat.format(message, file.getName(), host, since, holder.marker()),
                        MessageDialog.WARNING, 1, proceedLabel, IDialogConstants.CANCEL_LABEL);
        return dialog.open() == 0;
    }
}
