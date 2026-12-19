package name.abuchen.portfolio.ui.views;

import java.text.MessageFormat;
import java.time.LocalDate;
import java.time.Month;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IMenuListener;
import org.eclipse.jface.action.IMenuManager;
import org.eclipse.jface.action.Separator;
import org.eclipse.jface.action.ToolBarManager;
import org.eclipse.jface.dialogs.IInputValidator;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.layout.TableColumnLayout;
import org.eclipse.jface.resource.FontDescriptor;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.resource.LocalResourceManager;
import org.eclipse.jface.viewers.ArrayContentProvider;
import org.eclipse.jface.viewers.ColumnLabelProvider;
import org.eclipse.jface.viewers.ColumnPixelData;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.jface.viewers.TableViewerColumn;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.TableColumn;

import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.TransactionPair;
import name.abuchen.portfolio.money.CurrencyConverterImpl;
import name.abuchen.portfolio.money.ExchangeRateProviderFactory;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.snapshot.CashflowCollector;
import name.abuchen.portfolio.snapshot.CashflowCollector.MonthlyLine;
import name.abuchen.portfolio.snapshot.CashflowCollector.MonthlyReport;
import name.abuchen.portfolio.ui.Images;
import name.abuchen.portfolio.ui.Messages;
import name.abuchen.portfolio.ui.dialogs.transactions.AccountTransactionDialog;
import name.abuchen.portfolio.ui.dialogs.transactions.OpenDialogAction;
import name.abuchen.portfolio.ui.editor.AbstractFinanceView;
import name.abuchen.portfolio.ui.util.DropDown;
import name.abuchen.portfolio.ui.util.SimpleAction;
import name.abuchen.portfolio.ui.util.viewers.Column;
import name.abuchen.portfolio.ui.util.viewers.ShowHideColumnHelper;

import jakarta.inject.Inject;

public class ExpensesIncomeView extends AbstractFinanceView
{
    private static final String KEY_YEAR = ExpensesIncomeView.class.getSimpleName() + "-year"; //$NON-NLS-1$
    private static final String KEY_REVERSE = ExpensesIncomeView.class.getSimpleName() + "-reverse"; //$NON-NLS-1$

    @Inject
    private ExchangeRateProviderFactory factory;

    private int startYear;
    private boolean columnsInReverseOrder;
    private MonthlyReport report;

    private Label summary;
    private CTabFolder folder;
    private TableViewer monthTable;
    private TableColumnLayout monthLayout;
    private TableViewer transactionTable;
    private Font boldFont;
    private DropDown yearDropDown;

    private final DateTimeFormatter monthFormatter = DateTimeFormatter.ofPattern("MMM yy"); //$NON-NLS-1$

    @Override
    protected String getDefaultTitle()
    {
        return Messages.LabelExpensesAndIncome;
    }

    @Override
    protected void addButtons(ToolBarManager manager)
    {
        manager.add(new SimpleAction(Messages.LabelAddIncome, a -> openTransaction(AccountTransaction.Type.INCOME)));
        manager.add(new SimpleAction(Messages.LabelAddExpense, a -> openTransaction(AccountTransaction.Type.EXPENSE)));
        manager.add(new SimpleAction(AccountTransaction.Type.REMOVAL.toString() + "...", //$NON-NLS-1$
                        a -> openTransaction(AccountTransaction.Type.REMOVAL)));

        if (startYear == 0)
            startYear = loadStartYear();
        yearDropDown = new StartYearDropDown();
        manager.add(yearDropDown);

        manager.add(new SimpleAction(Messages.LabelColumnsInReverseOrder, a -> {
            columnsInReverseOrder = !columnsInReverseOrder;
            getPreferenceStore().setValue(KEY_REVERSE, columnsInReverseOrder);
            rebuildMonthColumns();
        }));
    }

    @Override
    protected Control createBody(Composite parent)
    {
        startYear = loadStartYear();
        columnsInReverseOrder = getPreferenceStore().getBoolean(KEY_REVERSE);

        var resources = new LocalResourceManager(JFaceResources.getResources(), parent);
        boldFont = resources.create(FontDescriptor.createFrom(parent.getFont()).setStyle(SWT.BOLD));

        var container = new Composite(parent, SWT.NONE);
        GridLayoutFactory.fillDefaults().numColumns(1).applyTo(container);

        summary = new Label(container, SWT.NONE);
        GridDataFactory.fillDefaults().grab(true, false).applyTo(summary);

        folder = new CTabFolder(container, SWT.BORDER);
        GridDataFactory.fillDefaults().grab(true, true).applyTo(folder);

        createMonthTab(folder);
        createTransactionsTab(folder);
        folder.setSelection(0);

        notifyModelUpdated();
        return container;
    }

    private void createMonthTab(CTabFolder folder)
    {
        var container = new Composite(folder, SWT.NONE);
        monthLayout = new TableColumnLayout();
        container.setLayout(monthLayout);

        monthTable = new TableViewer(container, SWT.FULL_SELECTION);
        monthTable.getTable().setHeaderVisible(true);
        monthTable.getTable().setLinesVisible(true);
        monthTable.setContentProvider(ArrayContentProvider.getInstance());

        var item = new CTabItem(folder, SWT.NONE);
        item.setText(Messages.LabelExpensesAndIncomeByMonth);
        item.setImage(Images.VIEW_TABLE.image());
        item.setControl(container);
    }

    private void createTransactionsTab(CTabFolder folder)
    {
        var container = new Composite(folder, SWT.NONE);
        var layout = new TableColumnLayout();
        container.setLayout(layout);

        transactionTable = new TableViewer(container, SWT.FULL_SELECTION);
        var helper = new ShowHideColumnHelper(ExpensesIncomeView.class.getSimpleName() + "Transactions",
                        getPreferenceStore(), transactionTable, layout);

        var date = new Column(Messages.ColumnDate, SWT.LEFT, 110);
        date.setLabelProvider(new ColumnLabelProvider()
        {
            @Override
            public String getText(Object element)
            {
                return Values.Date.format(tx(element).getDateTime().toLocalDate());
            }
        });
        helper.addColumn(date);

        var account = new Column(Messages.ColumnAccount, SWT.LEFT, 140);
        account.setLabelProvider(new ColumnLabelProvider()
        {
            @Override
            public String getText(Object element)
            {
                return pair(element).getOwner().toString();
            }
        });
        helper.addColumn(account);

        var type = new Column(Messages.ColumnTransactionType, SWT.LEFT, 110);
        type.setLabelProvider(new ColumnLabelProvider()
        {
            @Override
            public String getText(Object element)
            {
                return tx(element).getType().toString();
            }
        });
        helper.addColumn(type);

        var txCategory = new Column(Messages.ColumnCashflowCategory, SWT.LEFT, 140);
        txCategory.setLabelProvider(new ColumnLabelProvider()
        {
            @Override
            public String getText(Object element)
            {
                var cashflowCategory = CashflowCollector.categoryOf(tx(element));
                return cashflowCategory != null ? cashflowCategory.toString() : "";
            }
        });
        helper.addColumn(txCategory);

        var amount = new Column(Messages.ColumnAmount, SWT.RIGHT, 110);
        amount.setLabelProvider(new ColumnLabelProvider()
        {
            @Override
            public String getText(Object element)
            {
                return Values.Money.format(tx(element).getMonetaryAmount());
            }
        });
        helper.addColumn(amount);

        var note = new Column(Messages.ColumnNote, SWT.LEFT, 220);
        note.setLabelProvider(new ColumnLabelProvider()
        {
            @Override
            public String getText(Object element)
            {
                var value = tx(element).getNote();
                return value != null ? value : "";
            }
        });
        helper.addColumn(note);
        helper.createColumns();
        transactionTable.getTable().setHeaderVisible(true);
        transactionTable.getTable().setLinesVisible(true);
        transactionTable.setContentProvider(ArrayContentProvider.getInstance());
        transactionTable.addDoubleClickListener(event -> editSelection());

        var item = new CTabItem(folder, SWT.NONE);
        item.setText(Messages.LabelTransactions);
        item.setImage(Images.VIEW_TABLE.image());
        item.setControl(container);
    }

    @Override
    public void notifyModelUpdated()
    {
        if (monthTable == null || monthTable.getTable().isDisposed())
            return;

        var converter = new CurrencyConverterImpl(factory, getClient().getBaseCurrency());
        report = CashflowCollector.collectMonthly(getClient(), converter, startYear);

        rebuildMonthColumns();
        transactionTable.setInput(report.transactions());

        var currency = getClient().getBaseCurrency();
        summary.setText(MessageFormat.format(Messages.LabelExpensesAndIncomeSummary,
                        Values.Money.format(Money.of(currency, report.totalIncome().getSum())),
                        Values.Money.format(Money.of(currency, report.totalExpenses().getSum())),
                        Values.Money.format(Money.of(currency, report.net().getSum()))));
        updateTitle(Messages.LabelExpensesAndIncome);
    }

    private void rebuildMonthColumns()
    {
        if (monthTable == null || monthTable.getTable().isDisposed() || report == null)
            return;

        try
        {
            monthTable.getTable().setRedraw(false);
            var count = monthTable.getTable().getColumnCount();
            createMonthColumns();
            for (var ii = 0; ii < count; ii++)
                monthTable.getTable().getColumn(0).dispose();

            applyColumnOrder();
            monthTable.setInput(report.lines());
            for (TableColumn column : monthTable.getTable().getColumns())
                column.pack();
        }
        finally
        {
            monthTable.refresh();
            monthTable.getTable().setRedraw(true);
        }
    }

    private void createMonthColumns()
    {
        var category = new TableViewerColumn(monthTable, SWT.LEFT);
        category.getColumn().setText(Messages.ColumnCashflowCategory);
        category.setLabelProvider(new ColumnLabelProvider()
        {
            @Override
            public String getText(Object element)
            {
                return labelOf((MonthlyLine) element);
            }

            @Override
            public Font getFont(Object element)
            {
                return ((MonthlyLine) element).isTotal() ? boldFont : null;
            }
        });
        monthLayout.setColumnData(category.getColumn(), new ColumnPixelData(180));

        var date = LocalDate.of(report.startYear(), Month.JANUARY, 1);
        for (var index = 0; index < report.noOfMonths(); index++)
        {
            createValueColumn(monthFormatter.format(date), index, false);
            date = date.plusMonths(1);
        }

        createValueColumn(Messages.ColumnSum, -1, true);

        var trailing = new TableViewerColumn(monthTable, SWT.LEFT);
        trailing.getColumn().setText(Messages.ColumnCashflowCategory);
        trailing.setLabelProvider(new ColumnLabelProvider()
        {
            @Override
            public String getText(Object element)
            {
                return labelOf((MonthlyLine) element);
            }

            @Override
            public Font getFont(Object element)
            {
                return ((MonthlyLine) element).isTotal() ? boldFont : null;
            }
        });
        monthLayout.setColumnData(trailing.getColumn(), new ColumnPixelData(180));
    }

    private void createValueColumn(String title, int index, boolean sumColumn)
    {
        var column = new TableViewerColumn(monthTable, SWT.RIGHT);
        column.getColumn().setText(title);
        column.setLabelProvider(new ColumnLabelProvider()
        {
            @Override
            public String getText(Object element)
            {
                var line = (MonthlyLine) element;
                var value = sumColumn ? line.getSum() : line.getValue(index);
                return line.isTotal() ? Values.Amount.format(value) : Values.Amount.formatNonZero(value);
            }

            @Override
            public Font getFont(Object element)
            {
                return ((MonthlyLine) element).isTotal() ? boldFont : null;
            }
        });
        monthLayout.setColumnData(column.getColumn(), new ColumnPixelData(sumColumn ? 90 : 55));
    }

    private void applyColumnOrder()
    {
        List<Integer> order = new ArrayList<>();
        IntStream.range(0, monthTable.getTable().getColumnCount()).forEachOrdered(order::add);
        if (columnsInReverseOrder && order.size() > 2)
            Collections.reverse(order.subList(1, order.size() - 1));
        monthTable.getTable().setColumnOrder(order.stream().mapToInt(i -> i).toArray());
    }

    private String labelOf(MonthlyLine line)
    {
        return switch (line.getKind())
        {
            case TOTAL_EXPENSES -> Messages.LabelTotalExpenses;
            case TOTAL_INCOME -> Messages.LabelTotalIncome;
            case NET -> Messages.LabelNet;
            case EXPENSE_CATEGORY, INCOME_CATEGORY -> line.getCategory().toString();
        };
    }

    private void openTransaction(AccountTransaction.Type type)
    {
        new OpenDialogAction(this, type.toString() + "...") //
                        .type(AccountTransactionDialog.class) //
                        .parameters(type) //
                        .run();
        notifyModelUpdated();
    }

    private void editSelection()
    {
        var selection = (IStructuredSelection) transactionTable.getSelection();
        if (selection.isEmpty())
            return;

        var pair = pair(selection.getFirstElement());
        var transaction = pair.getTransaction();

        new OpenDialogAction(this, Messages.MenuEditTransaction) //
                        .type(AccountTransactionDialog.class,
                                        d -> d.setTransaction((Account) pair.getOwner(), transaction)) //
                        .parameters(transaction.getType()) //
                        .run();
        notifyModelUpdated();
    }

    private int loadStartYear()
    {
        var now = LocalDate.now().getYear();
        var year = getPreferenceStore().getInt(KEY_YEAR);
        if (year < 1900 || year > now)
            year = now - 2;
        return year;
    }

    private void updateStartYear(int year)
    {
        startYear = year;
        getPreferenceStore().setValue(KEY_YEAR, year);
        if (yearDropDown != null)
            yearDropDown.setLabel(Messages.LabelSelectYearSince + " " + year); //$NON-NLS-1$
        notifyModelUpdated();
    }

    @SuppressWarnings("unchecked")
    private static TransactionPair<AccountTransaction> pair(Object element)
    {
        return (TransactionPair<AccountTransaction>) element;
    }

    private static AccountTransaction tx(Object element)
    {
        return pair(element).getTransaction();
    }

    private final class StartYearDropDown extends DropDown implements IMenuListener
    {
        private StartYearDropDown()
        {
            super(Messages.LabelSelectYearSince + " " + startYear); //$NON-NLS-1$
            setMenuListener(this);
        }

        @Override
        public void menuAboutToShow(IMenuManager manager)
        {
            int now = LocalDate.now().getYear();
            for (int ii = 0; ii < 10; ii++)
            {
                int year = now - ii;
                Action action = new Action(String.valueOf(year))
                {
                    @Override
                    public void run()
                    {
                        updateStartYear(year);
                    }
                };
                action.setChecked(year == startYear);
                manager.add(action);
            }

            manager.add(new Separator());
            manager.add(new SimpleAction(Messages.LabelSelectYear, a -> {
                IInputValidator validator = newText -> {
                    try
                    {
                        int year = Integer.parseInt(newText);
                        return year >= 1900 && year <= now ? null
                                        : MessageFormat.format(Messages.MsgErrorDividendsYearBetween1900AndNow,
                                                        String.valueOf(now));
                    }
                    catch (NumberFormatException nfe)
                    {
                        return MessageFormat.format(Messages.MsgErrorDividendsYearBetween1900AndNow,
                                        String.valueOf(now));
                    }
                };

                InputDialog dialog = new InputDialog(Display.getDefault().getActiveShell(), Messages.LabelYear,
                                Messages.LabelExpensesAndIncomeSelectStartYear, String.valueOf(startYear), validator);

                if (dialog.open() == InputDialog.OK)
                    updateStartYear(Integer.parseInt(dialog.getValue()));
            }));
        }
    }
}
