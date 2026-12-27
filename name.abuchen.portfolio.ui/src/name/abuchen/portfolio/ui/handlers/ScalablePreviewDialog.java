package name.abuchen.portfolio.ui.handlers;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.TableItem;

import name.abuchen.portfolio.datatransfer.scalable.ScalableData.Movement;
import name.abuchen.portfolio.datatransfer.scalable.ScalableData.Report;
import name.abuchen.portfolio.datatransfer.scalable.ScalableImport;
import name.abuchen.portfolio.datatransfer.scalable.ScalableImport.Row;
import name.abuchen.portfolio.datatransfer.scalable.ScalableImport.Status;
import name.abuchen.portfolio.model.AccountTransaction.Type;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.money.DiscreetMode;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.ui.Messages;

final class ScalablePreviewDialog extends Dialog
{
    static final int BACK = IDialogConstants.BACK_ID;

    private final String file;
    private final Client client;
    private final Portfolio target;
    private final Report data;
    private final List<Row> rows;
    private final ScalableBalances balances;
    private final DecimalFormat amounts = new DecimalFormat("#,##0.00##########"); //$NON-NLS-1$
    private final String targetName;
    private Table transactions;
    private Button checked;
    private Label counts;

    ScalablePreviewDialog(Shell parent, String file, Client client, Portfolio target, Report data)
    {
        super(parent);
        this.file = file;
        this.client = client;
        this.target = target;
        this.data = data;
        this.rows = ScalableImport.preview(client, target, data);
        this.balances = ScalableBalances.compare(target, data, LocalDate.now());
        this.targetName = ScalableSelectionDialog.targetLabel(target, ScalableBalances.targets(client));
        setShellStyle(getShellStyle() | SWT.RESIZE);
    }

    @Override
    protected void configureShell(Shell shell)
    {
        super.configureShell(shell);
        shell.setText(Messages.ScalableTitle + " · " + Messages.ScalablePreview); //$NON-NLS-1$
    }

    @Override
    protected Control createDialogArea(Composite parent)
    {
        var body = (Composite) super.createDialogArea(parent);
        GridLayoutFactory.swtDefaults().margins(14, 12).spacing(8, 8).applyTo(body);
        text(body, Messages.ScalableSource + " " + ScalableSelectionDialog.masked(data.portfolioId()) + "  →  " //$NON-NLS-1$ //$NON-NLS-2$
                        + file + "  ·  " + targetName + "  ·  " + Messages.ScalableSince + " " //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                        + Values.Date.format(data.since()));
        var matching = balances.holdings().stream().filter(h -> h.difference().signum() == 0).count();
        text(body, Messages.ColumnBalance + "   " + format(data.cash()) + " EUR    ·    PP   " + format(balances.cash()) //$NON-NLS-1$ //$NON-NLS-2$
                        + " EUR    ·    Δ   " + format(data.cash().subtract(balances.cash())) + " EUR        " //$NON-NLS-1$ //$NON-NLS-2$
                        + Messages.ScalableHoldings + "   " + matching + " / " + balances.holdings().size()); //$NON-NLS-1$ //$NON-NLS-2$
        if (balances.noOverlap())
            text(body, Messages.ScalableMismatch);
        if (data.hasCrypto())
            text(body, Messages.ScalableCrypto);

        var tabs = new CTabFolder(body, SWT.BORDER);
        GridDataFactory.fillDefaults().grab(true, true).hint(1020, 340).applyTo(tabs);
        transactions = table(tabs, Messages.LabelTransactions, SWT.CHECK);
        column(transactions, Messages.ColumnStatus, 185, SWT.LEFT);
        column(transactions, Messages.ColumnDate, 100, SWT.LEFT);
        column(transactions, Messages.ColumnTransactionType, 126, SWT.LEFT);
        column(transactions, Messages.ColumnISIN, 128, SWT.LEFT);
        column(transactions, Messages.ColumnShares, 90, SWT.RIGHT);
        column(transactions, Messages.ColumnCurrency, 70, SWT.LEFT);
        column(transactions, Messages.ColumnAmount, 100, SWT.RIGHT);
        column(transactions, Messages.ColumnGrossValue, 100, SWT.RIGHT);
        column(transactions, Messages.ColumnFees, 85, SWT.RIGHT);
        column(transactions, Messages.ColumnTaxes, 85, SWT.RIGHT);
        for (var row : rows)
        {
            var item = new TableItem(transactions, SWT.NONE);
            item.setData(row);
            var m = row.movement();
            item.setText(new String[] { status(row.status()), Values.Date.format(m.date()), type(m),
                            Objects.toString(m.isin(), ""), format(m.quantity()), Objects.toString(m.currency(), ""), //$NON-NLS-1$ //$NON-NLS-2$
                            format(m.amount()), format(m.gross()), format(m.fees()), format(m.taxes()) });
            if (row.status() != Status.READY)
                item.setGrayed(true);
        }

        var positions = table(tabs, Messages.ScalableHoldings, SWT.NONE);
        column(positions, Messages.ColumnISIN, 150, SWT.LEFT);
        column(positions, Messages.ColumnSecurity, 340, SWT.LEFT);
        column(positions, Messages.ScalableSource, 153, SWT.RIGHT);
        column(positions, Messages.ScalableTarget, 185, SWT.RIGHT);
        column(positions, "Δ", 115, SWT.RIGHT); //$NON-NLS-1$
        for (var h : balances.holdings())
        {
            var item = new TableItem(positions, SWT.NONE);
            item.setText(new String[] { h.isin(), Objects.toString(h.security(), ""), format(h.broker()), //$NON-NLS-1$
                            format(h.local()), format(h.difference()) });
        }
        tabs.setSelection(0);

        var select = new Button(body, SWT.CHECK);
        select.setText(Messages.LabelAllAttributes + " · " + Messages.ScalableReady); //$NON-NLS-1$
        select.setEnabled(rows.stream().anyMatch(r -> r.status() == Status.READY));
        select.addListener(SWT.Selection, e -> {
            for (var item : transactions.getItems())
                item.setChecked(select.getSelection() && ((Row) item.getData()).status() == Status.READY);
            update();
        });
        transactions.addListener(SWT.Selection, e -> {
            if (e.detail != SWT.CHECK || !(e.item instanceof TableItem item))
                return;
            if (((Row) item.getData()).status() != Status.READY)
                item.setChecked(false);
            select.setSelection(select.getEnabled() && selected().size() == count(Status.READY));
            update();
        });

        counts = text(body, ""); //$NON-NLS-1$
        text(body, Messages.ScalableConfirm);
        checked = new Button(body, SWT.CHECK);
        checked.setText(Messages.ScalableCheckTarget);
        checked.setEnabled(select.isEnabled());
        checked.addListener(SWT.Selection, e -> update());
        return body;
    }

    private Label text(Composite body, String message)
    {
        var label = new Label(body, SWT.WRAP);
        label.setText(message.replace("&", "&&")); //$NON-NLS-1$ //$NON-NLS-2$
        GridDataFactory.fillDefaults().grab(true, false).hint(760, SWT.DEFAULT).applyTo(label);
        return label;
    }

    private Table table(CTabFolder tabs, String title, int style)
    {
        var tab = new CTabItem(tabs, SWT.NONE);
        tab.setText(title);
        var control = new Table(tabs, style | SWT.FULL_SELECTION | SWT.V_SCROLL | SWT.H_SCROLL);
        control.setHeaderVisible(true);
        control.setLinesVisible(true);
        tab.setControl(control);
        return control;
    }

    private void column(Table table, String title, int width, int alignment)
    {
        var column = new TableColumn(table, alignment);
        column.setText(title);
        column.pack();
        column.setWidth(Math.max(width, column.getWidth()));
        column.setMoveable(true);
    }

    private String format(BigDecimal value)
    {
        if (value == null)
            return "—"; //$NON-NLS-1$
        return DiscreetMode.isActive() ? DiscreetMode.HIDDEN_AMOUNT : amounts.format(value);
    }

    @SuppressWarnings("nls")
    static String type(Movement m)
    {
        return switch (m.type())
        {
            case "BUY" -> Type.BUY.toString();
            case "SELL" -> Type.SELL.toString();
            case "DISTRIBUTION" -> Type.DIVIDENDS.toString();
            case "INTEREST" -> (m.amount() != null && m.amount().signum() < 0 ? Type.INTEREST_CHARGE : Type.INTEREST)
                            .toString();
            case "FEE" -> Type.FEES.toString();
            case "DEPOSIT" -> Type.DEPOSIT.toString();
            case "WITHDRAWAL" -> Type.REMOVAL.toString();
            default -> m.type();
        };
    }

    static String status(Status status)
    {
        return switch (status)
        {
            case READY -> Messages.ScalableReady;
            case DUPLICATE -> Messages.ScalableDuplicate;
            case AMBIGUOUS -> Messages.ScalableAmbiguous;
            case UNSUPPORTED -> Messages.ScalableUnsupported;
            case INCOMPLETE -> Messages.ScalableIncomplete;
            case UNKNOWN_SECURITY -> Messages.ScalableUnknownSecurity;
            case CANCELLED -> Messages.ScalableCancelled;
            case PENDING -> Messages.ScalablePending;
            case CURRENCY -> Messages.ScalableCurrency;
        };
    }

    private long count(Status status)
    {
        return rows.stream().filter(r -> r.status() == status).count();
    }

    private List<Row> selected()
    {
        return Arrays.stream(transactions.getItems()).filter(TableItem::getChecked).map(item -> (Row) item.getData())
                        .filter(r -> r.status() == Status.READY).toList();
    }

    private void update()
    {
        long ready = count(Status.READY);
        long duplicates = count(Status.DUPLICATE);
        int size = selected().size();
        counts.setText(Messages.LabelTransactions + "  " + rows.size() + "     ·     " + Messages.ScalableReady + "  " //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                        + ready + "     ·     " + Messages.ScalableDuplicate + "  " + duplicates + "     ·     " //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                        + Messages.ScalableUnsupported + "  " + (rows.size() - ready - duplicates) + "     ·     " //$NON-NLS-1$ //$NON-NLS-2$
                        + Messages.ScalableSelected + "  " + size); //$NON-NLS-1$
        counts.requestLayout();
        getButton(OK).setEnabled(size > 0 && checked.getSelection());
    }

    @Override
    protected void createButtonsForButtonBar(Composite parent)
    {
        createButton(parent, BACK, IDialogConstants.BACK_LABEL, false);
        createButton(parent, OK, Messages.LabelDoImport, false);
        createButton(parent, CANCEL, IDialogConstants.CANCEL_LABEL, true);
        update();
    }

    @Override
    protected void buttonPressed(int id)
    {
        if (id == BACK)
        {
            setReturnCode(BACK);
            close();
            return;
        }
        super.buttonPressed(id);
    }

    @Override
    protected void okPressed()
    {
        var batch = selected();
        if (batch.isEmpty() || !checked.getSelection())
            return;
        try
        {
            var targets = ScalableBalances.targets(client);
            if (!targets.contains(target) || !targetName.equals(ScalableSelectionDialog.targetLabel(target, targets))
                            || !balances.equals(ScalableBalances.compare(target, data, LocalDate.now())))
                throw new IllegalArgumentException();
            ScalableImport.apply(client, target, data, batch);
        }
        catch (RuntimeException e)
        {
            MessageDialog.openError(getShell(), Messages.ScalableTitle, Messages.ScalableChanged);
            return;
        }
        client.markDirty();
        MessageDialog.openInformation(getShell(), Messages.ScalableTitle, Messages.ScalableImported);
        super.okPressed();
    }
}
