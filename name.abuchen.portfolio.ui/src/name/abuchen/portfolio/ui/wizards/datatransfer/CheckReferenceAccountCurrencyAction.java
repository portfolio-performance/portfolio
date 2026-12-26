package name.abuchen.portfolio.ui.wizards.datatransfer;

import java.text.MessageFormat;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import name.abuchen.portfolio.datatransfer.ImportAction;
import name.abuchen.portfolio.datatransfer.ImportAction.Status.Code;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.ui.Messages;

// not needed for portfolio transfers, they are always booked in the currency of the security
final class CheckReferenceAccountCurrencyAction implements ImportAction
{
    private final BooleanSupplier convertToDelivery;
    private final Function<String, Account> selectedAccount;

    CheckReferenceAccountCurrencyAction(BooleanSupplier convertToDelivery, Function<String, Account> selectedAccount)
    {
        this.convertToDelivery = convertToDelivery;
        this.selectedAccount = selectedAccount;
    }

    @Override
    public Status process(PortfolioTransaction transaction, Portfolio portfolio)
    {
        return check(transaction.getCurrencyCode(), portfolio);
    }

    @Override
    public Status process(BuySellEntry entry, Account account, Portfolio portfolio)
    {
        if (convertToDelivery.getAsBoolean())
            return check(entry.getPortfolioTransaction().getCurrencyCode(), portfolio);

        // the currency of the account is checked by the CheckCurrenciesAction
        if (portfolio != null && portfolio.getReferenceAccount() == null)
            return new Status(Code.ERROR, Messages.MsgMissingReferenceAccount);

        return Status.OK_STATUS;
    }

    private Status check(String currencyCode, Portfolio portfolio)
    {
        if (portfolio == null)
            return Status.OK_STATUS;

        var referenceAccount = portfolio.getReferenceAccount();
        if (referenceAccount == null)
            return new Status(Code.ERROR, Messages.MsgMissingReferenceAccount);

        if (currencyCode.equals(referenceAccount.getCurrencyCode()))
            return Status.OK_STATUS;

        var account = selectedAccount.apply(currencyCode);
        if (account != null && currencyCode.equals(account.getCurrencyCode()))
            return Status.OK_STATUS;

        // only a warning: users may not keep an account in the currency of the delivery
        return new Status(Code.WARNING, MessageFormat.format(Messages.MsgErrorConvertToBuySellCurrencyMismatch,
                        currencyCode, referenceAccount.getCurrencyCode(), referenceAccount.getName()));
    }
}
