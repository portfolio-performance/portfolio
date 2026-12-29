package name.abuchen.portfolio.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.RGBA;
import org.junit.Test;

@SuppressWarnings("nls")
public class ColorConversionTest
{
    private static final String LIGHT = "#ffffff";
    private static final String DARK = "#2e2e2e";

    @Test
    public void testInvalidRGB()
    {
        String hex = "#K10203";
        RGB rgb = ColorConversion.hex2RGB(hex);
        assertEquals(0, rgb.red);
        assertEquals(0, rgb.green);
        assertEquals(0, rgb.blue);
    }

    @Test
    public void testToRGB()
    {
        String hex = "#010203";
        RGB rgb = ColorConversion.hex2RGB(hex);
        assertEquals(1, rgb.red);
        assertEquals(2, rgb.green);
        assertEquals(3, rgb.blue);
    }

    @Test
    public void testHex2RGB()
    {
        String hex = "#010203";
        RGB colour = new RGB(1, 2, 3);
        RGB colour2 = ColorConversion.hex2RGB(hex);
        assertEquals(colour, colour2);
    }

    @Test
    public void testHex2RGBA()
    {
        String hex = "#EF0C2238";
        RGBA color = new RGBA(12, 34, 56, 239);
        RGBA color2 = ColorConversion.hex2RGBA(hex);
        assertEquals(color, color2);
    }

    @Test
    public void testToHSB()
    {
        String hex = "#123456";
        float[] hsb = ColorConversion.toHSB(hex);
        float delta = (float) 0.0001;
        assertEquals(210.0, hsb[0], delta);
        assertEquals(0.7906977, hsb[1], delta);
        assertEquals(0.3372549, hsb[2], delta);
    }

    @Test
    public void testToHexRGB()
    {
        RGB rgb = new RGB(1, 2, 3);
        String hex = "#010203";
        String colour2 = ColorConversion.toHex(rgb);
        assertEquals(hex, colour2);
    }

    @Test
    public void testToHexRGBA()
    {
        RGBA rgba = new RGBA(12, 34, 56, 239);
        String color = ColorConversion.toHex(rgba);
        assertEquals("#EF0C2238", color.toUpperCase());
    }

    @Test
    public void testToHexIntIntInt()
    {
        String hex = "#010203";
        String colour2 = ColorConversion.toHex(1, 2, 3);
        assertEquals(hex, colour2);
    }

    @Test
    public void testToHexFloatFloatFloat()
    {
        String hex = "#123354";
        String color2 = ColorConversion.toHex((float) 210.0, (float) 0.79, (float) 0.33);
        assertEquals(hex, color2);
    }

    @Test
    public void testEnsureVisibleOnLightKeepsSaturatedAndDarkColors()
    {
        for (String hex : new String[] { "#123456", "#ff756c", "#ffff00", "#808080", "#000000", "#400000" })
            assertEquals(hex, visible(hex, LIGHT));
    }

    @Test
    public void testEnsureVisibleOnLightKeepsTheOrderOfGrays()
    {
        assertEquals("#cccccc", visible("#ffffff", LIGHT));
        assertEquals("#bbbbbb", visible("#dddddd", LIGHT));
        assertEquals("#b3b3b3", visible("#cccccc", LIGHT));
    }

    @Test
    public void testEnsureVisibleOnLightKeepsHueAndSaturation()
    {
        RGB pale = ColorConversion.hex2RGB("#ffe6e6");
        RGB visible = ColorConversion.ensureVisible(pale, ColorConversion.hex2RGB(LIGHT));

        assertEquals(pale.getHSB()[0], visible.getHSB()[0], 1f);
        assertEquals(pale.getHSB()[1], visible.getHSB()[1], 0.01f);
        assertTrue(visible.getHSB()[2] < pale.getHSB()[2]);
    }

    @Test
    public void testEnsureVisibleOnDarkKeepsBrightColors()
    {
        for (String hex : new String[] { "#ffffff", "#ffe6e6", "#1f77b4", "#808080" })
            assertEquals(hex, visible(hex, DARK));
    }

    @Test
    public void testEnsureVisibleOnDarkKeepsTheOrderOfDarkColors()
    {
        assertEquals("#595959", visible("#000000", DARK));
        assertEquals("#696969", visible("#333333", DARK));
        assertEquals("#6c0000", visible("#400000", DARK));
    }

    @Test
    public void testBrighterRGB()
    {
        RGB rgb = new RGB(1, 2, 3);
        RGB colour2 = ColorConversion.brighter(rgb);
        float[] brightness1 = rgb.getHSB();
        float[] brightness2 = colour2.getHSB();
        assertTrue(brightness2[2] > brightness1[2]);
    }

    @Test
    public void testBrighterNeverDarkens()
    {
        assertEquals("#ffa59f", ColorConversion.brighter("#ff756c"));
        assertEquals("#ffffff", ColorConversion.brighter("#ffffff"));
    }

    @Test
    public void testBrighterStopsBelowWhite()
    {
        assertEquals("#e6e6e6", ColorConversion.brighter("#cccccc"));
    }

    @Test
    public void testBrighterOfVisibleColorDiffersFromIt()
    {
        for (String hex : new String[] { "#ffffff", "#dddddd", "#ffe6e6", "#ffcccc", "#d8f8f0" })
        {
            String visible = visible(hex, LIGHT);
            assertNotEquals(hex, visible, ColorConversion.brighter(visible));
        }
    }

    @Test
    public void testDarkerNeverBrightens()
    {
        assertEquals("#000000", ColorConversion.darker("#000000"));
        assertEquals("#333333", ColorConversion.darker("#333333"));
    }

    @Test
    public void testDarkerKeepsGrayGray()
    {
        assertEquals("#4d4d4d", ColorConversion.darker("#808080"));
    }

    @Test
    public void testBrighterString()
    {
        String hex = "#123456";
        RGB rgb = new RGB(18, 52, 86);
        String hex2 = ColorConversion.brighter(hex);
        RGB rgb2 = new RGB(56, 97, 137);

        assertEquals(rgb, ColorConversion.hex2RGB(hex));
        assertEquals(rgb2, ColorConversion.hex2RGB(hex2));

        float[] brightness1 = rgb.getHSB();
        float[] brightness2 = rgb2.getHSB();
        assertTrue(brightness2[2] > brightness1[2]);
    }

    private static String visible(String hex, String background)
    {
        return ColorConversion.toHex(
                        ColorConversion.ensureVisible(ColorConversion.hex2RGB(hex), ColorConversion.hex2RGB(background)));
    }
}
