package name.abuchen.portfolio.ui.handlers;

import java.time.LocalDate;
import java.util.List;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;

import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.ui.Messages;
import name.abuchen.portfolio.ui.util.DatePicker;

final class ScalableSelectionDialog extends Dialog
{
    record Choice(String source, Portfolio target, LocalDate since)
    {
    }

    private final String file;
    private final List<Portfolio> targets;
    private final List<String> sources;
    private Combo source;
    private Combo target;
    private DatePicker since;
    private Choice choice;

    ScalableSelectionDialog(Shell parent, String file, Client client, List<String> sources)
    {
        super(parent);
        this.file = file;
        this.sources = sources;
        targets = ScalableBalances.targets(client);
    }

    Choice choice()
    {
        return choice;
    }

    static String masked(String id)
    {
        return "•••• " + id.substring(Math.max(0, id.length() - 6)); //$NON-NLS-1$
    }

    static String targetLabel(Portfolio portfolio, List<Portfolio> targets)
    {
        String label = name(portfolio);
        if (targets.stream().noneMatch(p -> p != portfolio && name(p).equals(label)))
            return label;
        var id = portfolio.getUUID();
        var prefix = id.substring(0, Math.min(8, id.length()));
        boolean collision = targets.stream().anyMatch(p -> p != portfolio && p.getUUID().startsWith(prefix));
        return label + " (" + (collision ? id : prefix) + ")"; //$NON-NLS-1$ //$NON-NLS-2$
    }

    private static String name(Portfolio p)
    {
        return p.getName() + "  ·  " + p.getReferenceAccount().getName(); //$NON-NLS-1$
    }

    @Override
    protected void configureShell(Shell shell)
    {
        super.configureShell(shell);
        shell.setText(Messages.ScalableTitle);
    }

    @Override
    protected Control createDialogArea(Composite parent)
    {
        var body = (Composite) super.createDialogArea(parent);
        GridLayoutFactory.swtDefaults().numColumns(2).margins(16, 14).spacing(14, 10).applyTo(body);
        var scope = new Label(body, SWT.WRAP);
        scope.setText(Messages.ScalableScope);
        GridDataFactory.fillDefaults().span(2, 1).hint(510, SWT.DEFAULT).applyTo(scope);

        source = combo(body, Messages.ScalableSource);
        sources.forEach(id -> source.add(masked(id)));
        if (sources.size() == 1 || choice != null)
            source.select(choice == null ? 0 : sources.indexOf(choice.source()));

        new Label(body, SWT.NONE).setText(Messages.ScalableTarget);
        new Label(body, SWT.NONE).setText(file.replace("&", "&&")); //$NON-NLS-1$ //$NON-NLS-2$
        target = combo(body, Messages.ColumnPortfolio + " · " + Messages.ColumnReferenceAccount); //$NON-NLS-1$
        for (var p : targets)
            target.add(targetLabel(p, targets));
        if (choice != null)
            target.select(targets.indexOf(choice.target()));

        new Label(body, SWT.NONE).setText(Messages.ScalableSince);
        since = new DatePicker(body);
        since.setSelection(choice == null ? LocalDate.now().minusDays(30) : choice.since());
        since.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> validate()));
        return body;
    }

    private Combo combo(Composite parent, String label)
    {
        new Label(parent, SWT.NONE).setText(label);
        var box = new Combo(parent, SWT.DROP_DOWN | SWT.READ_ONLY);
        GridDataFactory.fillDefaults().grab(true, false).hint(320, SWT.DEFAULT).applyTo(box);
        box.addListener(SWT.Selection, e -> validate());
        return box;
    }

    @Override
    protected void createButtonsForButtonBar(Composite parent)
    {
        createButton(parent, OK, Messages.ScalableRead, true);
        createButton(parent, CANCEL, IDialogConstants.CANCEL_LABEL, false);
        validate();
    }

    private void validate()
    {
        var day = since.getSelection();
        getButton(OK).setEnabled(source.getSelectionIndex() >= 0 && target.getSelectionIndex() >= 0
                        && day != null && !day.isAfter(LocalDate.now()));
    }

    @Override
    protected void okPressed()
    {
        validate();
        if (!getButton(OK).isEnabled())
            return;
        choice = new Choice(sources.get(source.getSelectionIndex()), targets.get(target.getSelectionIndex()),
                        since.getSelection());
        super.okPressed();
    }
}
