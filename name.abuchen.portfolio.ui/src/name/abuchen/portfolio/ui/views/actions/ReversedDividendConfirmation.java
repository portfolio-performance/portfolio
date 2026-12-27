package name.abuchen.portfolio.ui.views.actions;

import java.text.MessageFormat;
import java.util.List;
import java.util.Optional;

import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.swt.widgets.Display;

import name.abuchen.portfolio.model.DividendReversalEntry;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.ui.Messages;

public final class ReversedDividendConfirmation
{
    private ReversedDividendConfirmation()
    {
    }

    /**
     * Asks the user only if the deletion also removes reversals that are not
     * part of the given transactions. Returns false if the user cancels.
     */
    public static boolean confirmDelete(String title, List<? extends Transaction> transactions)
    {
        return getMessage(transactions)
                        .map(message -> MessageDialog.openConfirm(Display.getDefault().getActiveShell(), title, message))
                        .orElse(true);
    }

    /* package */ static Optional<String> getMessage(List<? extends Transaction> transactions)
    {
        var entries = transactions.stream() //
                        .filter(t -> t.getCrossEntry() instanceof DividendReversalEntry)
                        .map(t -> (DividendReversalEntry) t.getCrossEntry()) //
                        .filter(entry -> !transactions.contains(entry.getReversal())) //
                        .toList();

        if (entries.isEmpty())
            return Optional.empty();

        if (entries.size() > 1)
            return Optional.of(MessageFormat.format(Messages.MsgConfirmDeleteReversedDividends, entries.size()));

        var entry = entries.get(0);
        return Optional.of(MessageFormat.format(Messages.MsgConfirmDeleteReversedDividend,
                        Values.Date.format(entry.getDividend().getDateTime().toLocalDate()),
                        Values.Date.format(entry.getReversalDate())));
    }
}
