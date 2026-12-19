package name.abuchen.portfolio.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.MessageFormat;
import java.text.ParseException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.protobuf.NullValue;

import name.abuchen.portfolio.Messages;
import name.abuchen.portfolio.model.LimitPrice.RelationalOperator;
import name.abuchen.portfolio.model.proto.v1.PAnyValue;

/**
 * Converter for {@link LimitPriceRelative}. Accepts a plain locale number as a
 * percentage (e.g. {@code < 50} or {@code <= 150,4}) with an optional trailing
 * {@code %} so the displayed form round-trips through cell editing.
 */
public class LimitPriceRelativeConverter extends AttributeType.LimitPriceConverter
{
    private static final Pattern LIMIT_PRICE_PATTERN = Pattern.compile("^\\s*(<=?|>=?)\\s*(.*)\\s*$"); //$NON-NLS-1$

    private static final String PERCENT_SUFFIX = "%"; //$NON-NLS-1$

    private final Pattern numberPattern = buildLocaleDependentNumberPattern();

    private final DecimalFormat full;

    public LimitPriceRelativeConverter()
    {
        this.full = new DecimalFormat("#,###"); //$NON-NLS-1$
        this.full.setParseBigDecimal(true);
    }

    @Override
    public LimitPriceRelative fromString(String value)
    {
        if (value.isBlank())
            return null;

        Matcher m = LIMIT_PRICE_PATTERN.matcher(value);
        if (!m.matches())
            throw new IllegalArgumentException(Messages.MsgNotAComparator);

        RelationalOperator operator = RelationalOperator.findByOperator(m.group(1))
                        .orElseThrow(() -> new IllegalArgumentException(Messages.MsgNotAComparator));

        return new LimitPriceRelative(operator, parsePercent(m.group(2), value));
    }

    private long parsePercent(String text, String original)
    {
        String number = text.trim();

        if (number.endsWith(PERCENT_SUFFIX))
            number = number.substring(0, number.length() - PERCENT_SUFFIX.length()).trim();

        if (!numberPattern.matcher(number).matches())
            throw new IllegalArgumentException(MessageFormat.format(Messages.MsgNotANumber, original));

        try
        {
            BigDecimal v = (BigDecimal) full.parse(number);
            long hundredths = v.multiply(BigDecimal.valueOf(100)).setScale(0, RoundingMode.HALF_UP).longValueExact();

            if (hundredths < 0)
                throw new IllegalArgumentException(MessageFormat.format(Messages.MsgNotANumber, original));

            return hundredths;
        }
        catch (ParseException | ArithmeticException e)
        {
            throw new IllegalArgumentException(MessageFormat.format(Messages.MsgNotANumber, original), e);
        }
    }

    @Override
    public PAnyValue toProto(Object object)
    {
        if (object == null)
            return PAnyValue.newBuilder().setNullValue(NullValue.NULL_VALUE_VALUE).build();

        LimitPriceRelative limitPrice = (LimitPriceRelative) object;

        return PAnyValue.newBuilder().setString(limitPrice.getRelationalOperator().getOperatorString()
                        + Long.toString(limitPrice.getValue()) + PERCENT_SUFFIX).build();
    }

    @Override
    public Object fromProto(PAnyValue value)
    {
        if (!value.hasString())
            return null;

        Matcher m = LIMIT_PRICE_PATTERN.matcher(value.getString());
        if (!m.matches() || !m.group(2).endsWith(PERCENT_SUFFIX))
            return null;

        RelationalOperator operator = RelationalOperator.findByOperator(m.group(1))
                        .orElseThrow(() -> new IllegalArgumentException(Messages.MsgNotAComparator));

        String raw = m.group(2).substring(0, m.group(2).length() - PERCENT_SUFFIX.length());
        try
        {
            return new LimitPriceRelative(operator, Long.parseLong(raw));
        }
        catch (NumberFormatException e)
        {
            return null;
        }
    }

    @SuppressWarnings("nls")
    private static Pattern buildLocaleDependentNumberPattern()
    {
        DecimalFormatSymbols dfs = DecimalFormatSymbols.getInstance(Locale.getDefault(Locale.Category.FORMAT));
        String numberRegex = "\\" + dfs.getMinusSign() + "?(\\d+\\" + dfs.getGroupingSeparator() + ")*\\d+(\\"
                        + dfs.getDecimalSeparator() + "\\d+)?";
        return Pattern.compile("^\\s*" + numberRegex + "\\s*$");
    }
}
