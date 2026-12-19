package name.abuchen.portfolio.ui.views;

import java.text.MessageFormat;
import java.util.List;

import org.eclipse.jface.layout.TableColumnLayout;
import org.eclipse.jface.viewers.ArrayContentProvider;
import org.eclipse.jface.viewers.ColumnLabelProvider;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;

import name.abuchen.portfolio.snapshot.Achievement;
import name.abuchen.portfolio.snapshot.Achievement.Id;
import name.abuchen.portfolio.snapshot.AchievementCollector;
import name.abuchen.portfolio.ui.Messages;
import name.abuchen.portfolio.ui.editor.AbstractFinanceView;
import name.abuchen.portfolio.ui.util.viewers.Column;
import name.abuchen.portfolio.ui.util.viewers.ShowHideColumnHelper;

public class AchievementsView extends AbstractFinanceView
{
    private TableViewer table;

    @Override
    protected String getDefaultTitle()
    {
        return Messages.LabelAchievements;
    }

    @Override
    protected Control createBody(Composite parent)
    {
        var container = new Composite(parent, SWT.NONE);
        var layout = new TableColumnLayout();
        container.setLayout(layout);

        table = new TableViewer(container, SWT.FULL_SELECTION);

        var helper = new ShowHideColumnHelper(AchievementsView.class.getSimpleName(), getPreferenceStore(), table,
                        layout);

        var status = new Column(Messages.LabelAchievementStatus, SWT.LEFT, 90);
        status.setLabelProvider(new ColumnLabelProvider()
        {
            @Override
            public String getText(Object element)
            {
                return ((Achievement) element).unlocked() ? Messages.LabelAchievementUnlocked
                                : Messages.LabelAchievementLocked;
            }
        });
        helper.addColumn(status);

        var name = new Column(Messages.ColumnName, SWT.LEFT, 220);
        name.setLabelProvider(new ColumnLabelProvider()
        {
            @Override
            public String getText(Object element)
            {
                return titleFor(((Achievement) element).id());
            }
        });
        helper.addColumn(name);

        var description = new Column(Messages.LabelAchievementDescription, SWT.LEFT, 360);
        description.setLabelProvider(new ColumnLabelProvider()
        {
            @Override
            public String getText(Object element)
            {
                return descriptionFor(((Achievement) element).id());
            }
        });
        helper.addColumn(description);

        var progress = new Column(Messages.LabelAchievementProgress, SWT.RIGHT, 90);
        progress.setLabelProvider(new ColumnLabelProvider()
        {
            @Override
            public String getText(Object element)
            {
                var achievement = (Achievement) element;
                return achievement.current() + " / " + achievement.target(); //$NON-NLS-1$
            }
        });
        helper.addColumn(progress);

        helper.createColumns();

        table.getTable().setHeaderVisible(true);
        table.getTable().setLinesVisible(true);
        table.setContentProvider(ArrayContentProvider.getInstance());

        notifyModelUpdated();
        return container;
    }

    @Override
    public void notifyModelUpdated()
    {
        List<Achievement> achievements = AchievementCollector.collect(getClient());
        table.setInput(achievements);

        long unlocked = achievements.stream().filter(Achievement::unlocked).count();
        updateTitle(MessageFormat.format(Messages.LabelAchievementsCount, unlocked, achievements.size()));
    }

    private static String titleFor(Id id)
    {
        return switch (id)
        {
            case FIRST_DEPOSIT -> Messages.LabelAchievementFirstDeposit;
            case FIRST_PURCHASE -> Messages.LabelAchievementFirstPurchase;
            case FIRST_DIVIDEND -> Messages.LabelAchievementFirstDividend;
            case FIRST_INTEREST -> Messages.LabelAchievementFirstInterest;
            case FIRST_RENT -> Messages.LabelAchievementFirstRent;
            case INCOME_STREAM -> Messages.LabelAchievementIncomeStream;
            case FIVE_HOLDINGS -> Messages.LabelAchievementFiveHoldings;
            case TEN_HOLDINGS -> Messages.LabelAchievementTenHoldings;
            case TAX_AWARE -> Messages.LabelAchievementTaxAware;
            case WATCHLIST_STARTED -> Messages.LabelAchievementWatchlist;
            case TWO_ACCOUNTS -> Messages.LabelAchievementTwoAccounts;
            case ONE_YEAR_TRACKING -> Messages.LabelAchievementOneYear;
        };
    }

    private static String descriptionFor(Id id)
    {
        return switch (id)
        {
            case FIRST_DEPOSIT -> Messages.LabelAchievementFirstDepositDesc;
            case FIRST_PURCHASE -> Messages.LabelAchievementFirstPurchaseDesc;
            case FIRST_DIVIDEND -> Messages.LabelAchievementFirstDividendDesc;
            case FIRST_INTEREST -> Messages.LabelAchievementFirstInterestDesc;
            case FIRST_RENT -> Messages.LabelAchievementFirstRentDesc;
            case INCOME_STREAM -> Messages.LabelAchievementIncomeStreamDesc;
            case FIVE_HOLDINGS -> Messages.LabelAchievementFiveHoldingsDesc;
            case TEN_HOLDINGS -> Messages.LabelAchievementTenHoldingsDesc;
            case TAX_AWARE -> Messages.LabelAchievementTaxAwareDesc;
            case WATCHLIST_STARTED -> Messages.LabelAchievementWatchlistDesc;
            case TWO_ACCOUNTS -> Messages.LabelAchievementTwoAccountsDesc;
            case ONE_YEAR_TRACKING -> Messages.LabelAchievementOneYearDesc;
        };
    }
}
