package name.abuchen.portfolio.snapshot.filter;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.DividendReversalEntry;

public class ReadOnlyAccount extends Account
{
    private final Account source;

    /**
     * The copy that was added first, either of the dividend or of its reversal.
     */
    private final Map<DividendReversalEntry, AccountTransaction> unlinkedCopies = new HashMap<>();

    ReadOnlyAccount(Account source)
    {
        super(source.getName());
        this.setCurrencyCode(source.getCurrencyCode());
        this.source = Objects.requireNonNull(source);
        this.setAttributes(source.getAttributes());
    }

    public Account unwrap()
    {
        return source instanceof ReadOnlyAccount readOnly ? readOnly.unwrap() : source;
    }

    public Account getSource()
    {
        return source;
    }

    @Override
    public void addTransaction(AccountTransaction transaction)
    {
        throw new UnsupportedOperationException();
    }

    void internalAddTransaction(AccountTransaction transaction)
    {
        super.addTransaction(transaction);
    }

    /**
     * Adds the copy of a transaction. The copies of a dividend and its reversal
     * are linked like the original transactions.
     */
    void internalAddCopy(AccountTransaction original, AccountTransaction copy)
    {
        internalAddTransaction(copy);

        if (copy == original || !(original.getCrossEntry() instanceof DividendReversalEntry entry))
            return;

        var other = unlinkedCopies.remove(entry);
        if (other == null)
            unlinkedCopies.put(entry, copy);
        else if (original == entry.getDividend())
            new DividendReversalEntry(this, copy, other);
        else
            new DividendReversalEntry(this, other, copy);
    }

    @Override
    public void shallowDeleteTransaction(AccountTransaction transaction, Client client)
    {
        throw new UnsupportedOperationException();
    }

    public static Account unwrap(Account account)
    {
        return account instanceof ReadOnlyAccount readOnly ? unwrap(readOnly.source) : account;
    }

    @Override
    public String getName()
    {
        return source.getName();
    }

    @Override
    public void setName(String name)
    {
        source.setName(name);
    }

    @Override
    public String getNote()
    {
        return source.getNote();
    }

    @Override
    public void setNote(String note)
    {
        source.setNote(note);
    }
}
