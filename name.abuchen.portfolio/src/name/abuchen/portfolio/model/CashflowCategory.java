package name.abuchen.portfolio.model;

import java.util.Arrays;
import java.util.List;
import java.util.ResourceBundle;

public enum CashflowCategory
{
    GROCERIES(Kind.EXPENSE), //
    FUEL(Kind.EXPENSE), //
    GYM(Kind.EXPENSE), //
    RENT_PAID(Kind.EXPENSE), //
    UTILITIES(Kind.EXPENSE), //
    DINING(Kind.EXPENSE), //
    TRANSPORT(Kind.EXPENSE), //
    SHOPPING(Kind.EXPENSE), //
    HEALTH(Kind.EXPENSE), //
    ENTERTAINMENT(Kind.EXPENSE), //
    SUBSCRIPTIONS(Kind.EXPENSE), //
    TRAVEL(Kind.EXPENSE), //
    INSURANCE(Kind.EXPENSE), //
    EDUCATION(Kind.EXPENSE), //
    OTHER_EXPENSE(Kind.EXPENSE), //
    SALARY(Kind.INCOME), //
    RENT_RECEIVED(Kind.INCOME), //
    REFUNDS(Kind.INCOME), //
    INTEREST(Kind.INCOME), //
    DIVIDENDS(Kind.INCOME), //
    OTHER_INCOME(Kind.INCOME);

    public enum Kind
    {
        EXPENSE, INCOME
    }

    private static final ResourceBundle RESOURCES = ResourceBundle.getBundle("name.abuchen.portfolio.model.labels"); //$NON-NLS-1$

    private final Kind kind;

    CashflowCategory(Kind kind)
    {
        this.kind = kind;
    }

    public Kind getKind()
    {
        return kind;
    }

    public boolean isExpense()
    {
        return kind == Kind.EXPENSE;
    }

    public boolean isIncome()
    {
        return kind == Kind.INCOME;
    }

    public static List<CashflowCategory> expenseCategories()
    {
        return Arrays.stream(values()).filter(CashflowCategory::isExpense).toList();
    }

    public static List<CashflowCategory> incomeCategories()
    {
        return Arrays.stream(values()).filter(CashflowCategory::isIncome).toList();
    }

    public static CashflowCategory defaultFor(AccountTransaction.Type type)
    {
        if (type == AccountTransaction.Type.EXPENSE)
            return OTHER_EXPENSE;
        if (type == AccountTransaction.Type.INCOME)
            return OTHER_INCOME;
        return null;
    }

    public static CashflowCategory parse(String value)
    {
        if (value == null || value.isBlank())
            return null;

        try
        {
            return CashflowCategory.valueOf(value);
        }
        catch (IllegalArgumentException ignore)
        {
            return null;
        }
    }

    @Override
    public String toString()
    {
        return RESOURCES.getString("cashflow." + name()); //$NON-NLS-1$
    }
}
