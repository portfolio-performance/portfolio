package name.abuchen.portfolio.model;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.text.DecimalFormatSymbols;
import java.text.MessageFormat;
import java.util.Locale;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import name.abuchen.portfolio.Messages;
import name.abuchen.portfolio.model.AttributeType.LimitPriceConverter;
import name.abuchen.portfolio.model.LimitPrice.RelationalOperator;
import name.abuchen.portfolio.model.proto.v1.PAnyValue;

@SuppressWarnings("nls")
public class LimitPriceRelativeTest
{
    private static Locale defaultLocale = Locale.getDefault();

    @Before
    public void setupLocale()
    {
        defaultLocale = Locale.getDefault();
        Locale.setDefault(Locale.GERMANY);
    }

    @After
    public void resetLocale()
    {
        Locale.setDefault(defaultLocale);
    }

    @Test
    public void testParsing_deDE()
    {
        var converter = new LimitPriceRelativeConverter();

        assertThat(converter.fromString("< 50"), is(new LimitPriceRelative(RelationalOperator.SMALLER, 5000)));
        assertThat(converter.fromString("  <=  150,4  "),
                        is(new LimitPriceRelative(RelationalOperator.SMALLER_OR_EQUAL, 15040)));
        assertThat(converter.fromString(">= 0,5"), is(new LimitPriceRelative(RelationalOperator.GREATER_OR_EQUAL, 50)));
        assertThat(converter.fromString(" > 1.234,5"),
                        is(new LimitPriceRelative(RelationalOperator.GREATER, 123450)));

        // trailing '%' is accepted so the displayed string parses back
        assertThat(converter.fromString("< 50%"), is(new LimitPriceRelative(RelationalOperator.SMALLER, 5000)));

        // rounding to hundredths of a percent
        assertThat(converter.fromString("< 50,005"), is(new LimitPriceRelative(RelationalOperator.SMALLER, 5001)));
    }

    @Test
    public void testParsing_deCH()
    {
        Locale deCH = Locale.forLanguageTag("de-CH");
        Locale.setDefault(deCH);
        var converter = new LimitPriceRelativeConverter();

        // build the input from the locale's own symbols: de-CH groups with
        // U+2019 (') and separates decimals with '.', which is not what one
        // would guess from looking at a Swiss bank statement
        DecimalFormatSymbols dfs = DecimalFormatSymbols.getInstance(deCH);
        String grouped = "> 1" + dfs.getGroupingSeparator() + "234" + dfs.getDecimalSeparator() + "5";

        assertThat(converter.fromString("< 50"), is(new LimitPriceRelative(RelationalOperator.SMALLER, 5000)));
        assertThat(converter.fromString(grouped),
                        is(new LimitPriceRelative(RelationalOperator.GREATER, 123450)));
    }

    @Test
    public void testParsingErrors()
    {
        var converter = new LimitPriceRelativeConverter();

        assertThrows(NullPointerException.class, () -> converter.fromString(null));
        assertNull(converter.fromString("   "));

        // '<' is a valid operator, so the garbage number is the problem here
        IllegalArgumentException iae = assertThrows(IllegalArgumentException.class, () -> converter.fromString("< X"));
        assertThat(iae.getMessage(), is(MessageFormat.format(Messages.MsgNotANumber, "< X")));

        iae = assertThrows(IllegalArgumentException.class, () -> converter.fromString("< -50"));
        assertThat(iae.getMessage(), is(MessageFormat.format(Messages.MsgNotANumber, "< -50")));

        iae = assertThrows(IllegalArgumentException.class, () -> converter.fromString("50"));
        assertThat(iae.getMessage(), is(Messages.MsgNotAComparator));
    }

    @Test
    public void testToString()
    {
        var converter = new LimitPriceRelativeConverter();

        assertThat(converter.toString(new LimitPriceRelative(RelationalOperator.SMALLER, 5000)), is("< 50%"));
        assertThat(converter.toString(new LimitPriceRelative(RelationalOperator.SMALLER_OR_EQUAL, 15040)),
                        is("<= 150,4%"));
        assertThat(converter.toString(new LimitPriceRelative(RelationalOperator.GREATER, 123450)), is("> 1234,5%"));
        assertThat(converter.toString(null), is(""));
    }

    @Test
    public void testProtoRoundTrip()
    {
        var converter = new LimitPriceRelativeConverter();
        var limit = new LimitPriceRelative(RelationalOperator.SMALLER_OR_EQUAL, 5000);

        var proto = converter.toProto(limit);
        assertNotNull(proto);
        assertThat(proto.hasString(), is(true));
        assertThat(proto.getString(), is("<=5000%"));
        assertThat(converter.fromProto(proto), is(limit));

        // an absolute limit price (no '%') is not misread as relative
        assertNull(converter.fromProto(PAnyValue.newBuilder().setString("<=5000").build()));
    }

    @Test
    public void testNotEqualToAbsolute()
    {
        // inherited equals uses getClass(): same operator and value, different
        // meaning
        assertThat(new LimitPriceRelative(RelationalOperator.SMALLER, 5000)
                        .equals(new LimitPrice(RelationalOperator.SMALLER, 5000)), is(false));
    }

    @Test
    public void testFieldTypeClassification()
    {
        var relative = new AttributeType("relative");
        relative.setTarget(Security.class);
        relative.setType(LimitPriceRelative.class);
        relative.setConverter(LimitPriceRelativeConverter.class);
        assertThat(AttributeFieldType.of(relative), is(AttributeFieldType.LIMIT_PRICE_RELATIVE));

        var absolute = new AttributeType("absolute");
        absolute.setTarget(Security.class);
        absolute.setType(LimitPrice.class);
        absolute.setConverter(LimitPriceConverter.class);
        assertThat(AttributeFieldType.of(absolute), is(AttributeFieldType.LIMIT_PRICE));
    }
}
