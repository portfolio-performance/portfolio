package name.abuchen.portfolio.model;

import java.time.LocalDate;

/**
 * Links a dividend with the transaction that takes it back. Apart from its
 * date, the reversal always has the values of the dividend.
 */
public class DividendReversalEntry implements CrossEntry
{
    private Account account;
    private AccountTransaction dividend;
    private AccountTransaction reversal;

    public DividendReversalEntry(Account account, AccountTransaction dividend, LocalDate reversalDate)
    {
        this(account, dividend, new AccountTransaction());
        setReversalDate(reversalDate);
    }

    /**
     * Links existing transactions. Except for the date, the values of the
     * reversal are replaced by those of the dividend.
     */
    public DividendReversalEntry(Account account, AccountTransaction dividend, AccountTransaction reversal)
    {
        if (dividend.getCrossEntry() != null)
            throw new IllegalArgumentException("dividend is already linked: " + dividend); //$NON-NLS-1$

        this.account = account;

        this.dividend = dividend;
        this.dividend.setCrossEntry(this);

        this.reversal = reversal;
        this.reversal.setType(AccountTransaction.Type.DIVIDEND_REVERSAL);
        this.reversal.setCrossEntry(this);

        copyValuesToReversal();
    }

    public static boolean isReversal(Transaction t)
    {
        return t != null && t.getCrossEntry() instanceof DividendReversalEntry entry && entry.reversal == t;
    }

    public AccountTransaction getDividend()
    {
        return dividend;
    }

    public AccountTransaction getReversal()
    {
        return reversal;
    }

    public Account getAccount()
    {
        return account;
    }

    public LocalDate getReversalDate()
    {
        return reversal.getDateTime().toLocalDate();
    }

    public void setReversalDate(LocalDate date)
    {
        // same time as the dividend, otherwise a reversal on the same day could
        // be sorted before it
        this.reversal.setDateTime(date.atTime(dividend.getDateTime().toLocalTime()));
    }

    /**
     * Returns false if the given date of the dividend or the reversal puts the
     * reversal before the dividend.
     */
    public boolean isValidDate(Transaction t, LocalDate date)
    {
        return t == reversal ? !date.isBefore(dividend.getDateTime().toLocalDate())
                        : !date.isAfter(getReversalDate());
    }

    private void copyValuesToReversal()
    {
        reversal.setCurrencyCode(dividend.getCurrencyCode());
        reversal.setAmount(dividend.getAmount());
        reversal.setSecurity(dividend.getSecurity());
        reversal.setShares(dividend.getShares());
        reversal.setNote(dividend.getNote());
        reversal.setSource(dividend.getSource());

        reversal.clearUnits();
        dividend.getUnits().forEach(reversal::addUnit);
    }

    @Override
    public void updateFrom(Transaction t)
    {
        if (t != dividend && t != reversal)
            throw new UnsupportedOperationException();

        // never change the dividend, even if the reversal has been edited
        copyValuesToReversal();
        setReversalDate(getReversalDate());
    }

    /**
     * Removes the link. The dividend is valid again.
     */
    /* package */ void unlink()
    {
        dividend.setCrossEntry(null);
        reversal.setCrossEntry(null);
    }

    @Override
    public void insert()
    {
        // usually, the dividend exists already
        if (!account.getTransactions().contains(dividend))
            account.addTransaction(dividend);
        if (!account.getTransactions().contains(reversal))
            account.addTransaction(reversal);
    }

    @Override
    public TransactionOwner<? extends Transaction> getOwner(Transaction t)
    {
        if (t.equals(dividend) || t.equals(reversal))
            return account;
        else
            throw new UnsupportedOperationException();
    }

    @Override
    public void setOwner(Transaction t, TransactionOwner<? extends Transaction> owner)
    {
        if (!(owner instanceof Account newAccount))
            throw new IllegalArgumentException("owner isn't an account for transaction " + t); //$NON-NLS-1$
        if (!t.equals(dividend) && !t.equals(reversal))
            throw new IllegalArgumentException("unable to set owner for transaction " + t); //$NON-NLS-1$

        account = newAccount;
    }

    @Override
    public Transaction getCrossTransaction(Transaction t)
    {
        if (t.equals(dividend))
            return reversal;
        else if (t.equals(reversal))
            return dividend;
        else
            throw new UnsupportedOperationException();
    }

    @Override
    public TransactionOwner<? extends Transaction> getCrossOwner(Transaction t)
    {
        return getOwner(t);
    }

    @Override
    public String getSource()
    {
        return dividend.getSource();
    }

    @Override
    public void setSource(String source)
    {
        dividend.setSource(source);
        reversal.setSource(source);
    }
}
