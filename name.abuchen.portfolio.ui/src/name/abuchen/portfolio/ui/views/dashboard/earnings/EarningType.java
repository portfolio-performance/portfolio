package name.abuchen.portfolio.ui.views.dashboard.earnings;

import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.ui.Messages;
import name.abuchen.portfolio.ui.views.payments.PaymentsViewModel.Mode;

enum EarningType
{
    EARNINGS(Mode.EARNINGS), //
    DIVIDENDS(Mode.DIVIDENDS), //
    INTEREST(Mode.INTEREST), //
    OPTION_PREMIUMS(Mode.OPTION_PREMIUMS);

    private final Mode mode;

    private EarningType(Mode mode)
    {
        this.mode = mode;
    }

    @Override
    public String toString()
    {
        return this == EARNINGS ? Messages.ColumnEarnings_Description : mode.getLabel();
    }

    public boolean isIncluded(AccountTransaction t)
    {
        return mode.isAccountTxIncluded(t);
    }

    public Mode getPaymentsViewModelMode()
    {
        return mode;
    }
}
