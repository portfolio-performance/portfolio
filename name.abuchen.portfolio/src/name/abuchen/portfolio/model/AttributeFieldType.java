package name.abuchen.portfolio.model;

import java.time.LocalDate;

import name.abuchen.portfolio.model.AttributeType.AmountConverter;
import name.abuchen.portfolio.model.AttributeType.AmountPlainConverter;
import name.abuchen.portfolio.model.AttributeType.BookmarkConverter;
import name.abuchen.portfolio.model.AttributeType.BooleanConverter;
import name.abuchen.portfolio.model.AttributeType.Converter;
import name.abuchen.portfolio.model.AttributeType.DateConverter;
import name.abuchen.portfolio.model.AttributeType.ImageConverter;
import name.abuchen.portfolio.model.AttributeType.LimitPriceConverter;
import name.abuchen.portfolio.model.AttributeType.PercentConverter;
import name.abuchen.portfolio.model.AttributeType.PercentPlainConverter;
import name.abuchen.portfolio.model.AttributeType.QuoteConverter;
import name.abuchen.portfolio.model.AttributeType.ShareConverter;
import name.abuchen.portfolio.model.AttributeType.StringConverter;

public enum AttributeFieldType
{
    STRING(String.class, StringConverter.class), //
    AMOUNT(Long.class, AmountConverter.class), //
    AMOUNTPLAIN(Long.class, AmountPlainConverter.class), //
    PERCENT(Double.class, PercentConverter.class), //
    PERCENTPLAIN(Double.class, PercentPlainConverter.class), //
    QUOTE(Long.class, QuoteConverter.class), //
    SHARE(Long.class, ShareConverter.class), //
    DATE(LocalDate.class, DateConverter.class), //
    BOOLEAN(Boolean.class, BooleanConverter.class), //
    // must be declared before LIMIT_PRICE: of() returns the first constant whose
    // converter/type match via isAssignableFrom, and a relative limit price
    // matches both (its converter extends LimitPriceConverter)
    LIMIT_PRICE_RELATIVE(LimitPriceRelative.class, LimitPriceRelativeConverter.class, Security.class), //
    LIMIT_PRICE(LimitPrice.class, LimitPriceConverter.class, Security.class), //
    BOOKMARK(Bookmark.class, BookmarkConverter.class), //
    IMAGE(String.class, ImageConverter.class);

    private final Class<?> type;
    private final Class<? extends Converter> converterClass;
    private final Class<? extends Attributable> target;

    private AttributeFieldType(Class<?> type, Class<? extends Converter> converterClass)
    {
        this(type, converterClass, null);
    }

    private AttributeFieldType(Class<?> type, Class<? extends Converter> converterClass,
                    Class<? extends Attributable> target)
    {
        this.type = type;
        this.converterClass = converterClass;
        this.target = target;
    }

    public Class<?> getFieldClass()
    {
        return type;
    }

    public Class<? extends Converter> getConverterClass()
    {
        return converterClass;
    }

    public boolean supports(Class<? extends Attributable> attributable)
    {
        if (this.target == null)
            return true;

        return this.target.isAssignableFrom(attributable);
    }

    private boolean isFieldType(AttributeType attribute)
    {
        return converterClass.isAssignableFrom(attribute.getConverter().getClass())
                        && type.isAssignableFrom(attribute.getType());
    }

    public static AttributeFieldType of(AttributeType attribute)
    {
        for (AttributeFieldType t : values())
            if (t.isFieldType(attribute))
                return t;

        return null;
    }
}
