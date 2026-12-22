package name.abuchen.portfolio.ui.util;

import org.eclipse.jface.resource.ColorRegistry;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.RGBA;
import org.eclipse.swt.widgets.Display;

import name.abuchen.portfolio.ui.Images;
import name.abuchen.portfolio.util.ColorConversion;

public final class Colors
{
    /**
     * Theme holds the colors that a themed via CSS. Because Eclipse 4.16
     * disposes (still) disposes colors upon theme change, we just inject the
     * RGB values and cache the colors here.
     */
    public static class Theme
    {
        private Color defaultForeground = Colors.BLACK;
        private Color defaultBackground = Colors.WHITE;
        private Color chipBackground = Colors.WHITE;
        private Color warningForeground = getColor(241, 143, 1); // F18F01
        private Color warningBackground = getColor(254, 223, 107); // FEDF6B
        private Color redBackground = Colors.RED;
        private Color greenBackground = Colors.GREEN;
        private Color redForeground = Colors.DARK_RED;
        private Color greenForeground = Colors.DARK_GREEN;
        private Color grayForeground = getColor(112, 112, 112); // 707070
        private Color hyperlink = Display.getDefault().getSystemColor(SWT.COLOR_LINK_FOREGROUND);

        // default to the light icons in case the CSS cannot be read
        private Image arrowDown = Images.resolve("light/arrow_down.svg", false); //$NON-NLS-1$
        private Image arrowLeft = Images.resolve("light/arrow_left.svg", false); //$NON-NLS-1$
        private Image arrowRight = Images.resolve("light/arrow_right.svg", false); //$NON-NLS-1$
        private Image arrowUp = Images.resolve("light/arrow_up.svg", false); //$NON-NLS-1$

        public Color defaultForeground()
        {
            return defaultForeground;
        }

        public void setDefaultForeground(RGBA color)
        {
            this.defaultForeground = getColor(color.rgb);
        }

        public Color defaultBackground()
        {
            return defaultBackground;
        }

        public void setDefaultBackground(RGBA color)
        {
            this.defaultBackground = getColor(color.rgb);
        }

        public Color chipBackground()
        {
            return chipBackground;
        }

        public void setChipBackground(RGBA color)
        {
            this.chipBackground = getColor(color.rgb);
        }

        public Color warningForeground()
        {
            return warningForeground;
        }

        public void setWarningForeground(RGBA color)
        {
            this.warningForeground = getColor(color.rgb);
        }

        public Color warningBackground()
        {
            return warningBackground;
        }

        public void setWarningBackground(RGBA color)
        {
            this.warningBackground = getColor(color.rgb);
        }

        public Color redBackground()
        {
            return redBackground;
        }

        public void setRedBackground(RGBA color)
        {
            this.redBackground = getColor(color.rgb);
        }

        public Color greenBackground()
        {
            return greenBackground;
        }

        public void setGreenBackground(RGBA color)
        {
            this.greenBackground = getColor(color.rgb);
        }

        public Color redForeground()
        {
            return redForeground;
        }

        public void setRedForeground(RGBA color)
        {
            this.redForeground = getColor(color.rgb);
        }

        public Color greenForeground()
        {
            return greenForeground;
        }

        public void setGreenForeground(RGBA color)
        {
            this.greenForeground = getColor(color.rgb);
        }

        public Color grayForeground()
        {
            return grayForeground;
        }

        public void setGrayForeground(RGBA color)
        {
            this.grayForeground = getColor(color.rgb);
        }

        public Color hyperlink()
        {
            return hyperlink;
        }

        public void setHyperlink(RGBA color)
        {
            this.hyperlink = getColor(color.rgb);
        }

        public Image arrowDown()
        {
            return arrowDown;
        }

        public void setArrowDown(String icon)
        {
            this.arrowDown = Images.resolve(icon, false);
        }

        public Image arrowLeft()
        {
            return arrowLeft;
        }

        public void setArrowLeft(String icon)
        {
            this.arrowLeft = Images.resolve(icon, false);
        }

        public Image arrowRight()
        {
            return arrowRight;
        }

        public void setArrowRight(String icon)
        {
            this.arrowRight = Images.resolve(icon, false);
        }

        public Image arrowUp()
        {
            return arrowUp;
        }

        public void setArrowUp(String icon)
        {
            this.arrowUp = Images.resolve(icon, false);
        }
    }

    public static final Color GRAY = Display.getDefault().getSystemColor(SWT.COLOR_GRAY);
    public static final Color WHITE = Display.getDefault().getSystemColor(SWT.COLOR_WHITE);
    public static final Color DARK_GRAY = Display.getDefault().getSystemColor(SWT.COLOR_DARK_GRAY);
    public static final Color DARK_RED = Display.getDefault().getSystemColor(SWT.COLOR_DARK_RED);
    public static final Color DARK_GREEN = Display.getDefault().getSystemColor(SWT.COLOR_DARK_GREEN);
    public static final Color BLACK = Display.getDefault().getSystemColor(SWT.COLOR_BLACK);
    public static final Color RED = Display.getDefault().getSystemColor(SWT.COLOR_RED);
    public static final Color GREEN = Display.getDefault().getSystemColor(SWT.COLOR_GREEN);
    public static final Color YELLOW = Display.getDefault().getSystemColor(SWT.COLOR_YELLOW);
    public static final Color BLUE = Display.getDefault().getSystemColor(SWT.COLOR_BLUE);

    private static final ColorRegistry REGISTRY = new ColorRegistry();

    // use a darker green to improve readability for the green-white-red schema
    public static final Color HEATMAP_DARK_GREEN = getColor(104, 229, 23); // 68E517

    public static final Color ICON_ORANGE = getColor(241, 143, 1); // F18F01
    public static final Color ICON_BLUE = getColor(14, 110, 142); // 0E6E8E
    public static final Color ICON_GREEN = getColor(154, 193, 85); // 9AC155

    public static final Color TOTALS = getColor(0, 0, 0);

    public static final Color CASH = getColor(196, 55, 194);
    public static final Color EQUITY = getColor(87, 87, 255);

    public static final Color CPI = getColor(120, 120, 120);
    public static final Color IRR = getColor(0, 0, 0);

    public static final Color DARK_BLUE = getColor(149, 165, 180); // 95A5B4
    public static final Color LIGHT_GRAY = getColor(240, 240, 240);

    public static final Color HEADINGS = getColor(57, 62, 66); // 393E42
    public static final Color OTHER_CATEGORY = getColor(180, 180, 180);
    public static final Color INFO_TOOLTIP_BACKGROUND = getColor(236, 235, 236);

    public static final Color SIDEBAR_TEXT = getColor(57, 62, 66); // 393E42
    public static final Color SIDEBAR_BACKGROUND = getColor(249, 250, 250); // F9FAFA
    public static final Color SIDEBAR_BACKGROUND_SELECTED = getColor(228, 230, 233); // E4E6E9
    public static final Color SIDEBAR_BORDER = getColor(244, 245, 245); // F4F5F5

    private static final Theme theme = new Theme();

    private Colors()
    {
    }

    public static Theme theme()
    {
        return theme;
    }

    public static Color getColor(RGB rgb)
    {
        return getColor(rgb.red, rgb.green, rgb.blue);
    }

    /**
     * Constructs a color instance with the given red, green and blue values.
     *
     * @param red
     *            the red component of the new instance
     * @param green
     *            the green component of the new instance
     * @param blue
     *            the blue component of the new instance
     * @exception IllegalArgumentException
     *                if the red, green or blue argument is not between 0 and
     *                255
     */
    public static Color getColor(int red, int green, int blue)
    {
        String key = getColorKey(red, green, blue);
        if (REGISTRY.hasValueFor(key))
        {
            return REGISTRY.get(key);
        }
        else
        {
            REGISTRY.put(key, new RGB(red, green, blue));
            return getColor(key);
        }
    }

    private static Color getColor(String key)
    {
        return REGISTRY.get(key);
    }

    private static String getColorKey(int red, int green, int blue)
    {
        return red + "_" + green + "_" + blue; //$NON-NLS-1$ //$NON-NLS-2$
    }

    public static String toHex(Color color)
    {
        return ColorConversion.toHex(color.getRed(), color.getGreen(), color.getBlue());
    }

    public static String toHex(RGB rgb)
    {
        return ColorConversion.toHex(rgb.red, rgb.green, rgb.blue);
    }

    /**
     * Returns an appropriate text color (black or white) for the given
     * background color.
     */
    public static Color getTextColor(Color color)
    {
        // http://stackoverflow.com/questions/596216/formula-to-determine-brightness-of-rgb-color

        double luminance = (0.299 * color.getRed() + 0.587 * color.getGreen() + 0.114 * color.getBlue()) / 255;
        return luminance > 0.55 ? BLACK : WHITE;
    }

    /**
     * Returns the color adjusted to stand out against the background of the
     * current theme, see {@link ColorConversion#ensureVisible(RGB, RGB)}.
     */
    public static RGB ensureVisible(RGB color)
    {
        return ColorConversion.ensureVisible(color, theme().defaultBackground().getRGB());
    }

    public static Color brighter(Color base)
    {
        return getColor(ColorConversion.brighter(base.getRGB()));
    }

    public static Color darker(Color base)
    {
        return getColor(ColorConversion.darker(base.getRGB()));
    }

    /**
     * Interpolates between two RGB colors.
     *
     * @param first
     *            The first color.
     * @param second
     *            The second color.
     * @param factor
     *            A value between 0 and 1 indicating the blend ratio. Values
     *            outside this range are clamped to ensure valid RGB results.
     * @return The interpolated RGB color.
     */
    public static RGB interpolate(RGB first, RGB second, float factor)
    {
        factor = Math.max(0, Math.min(factor, 1)); // Clamp factor between 0 and 1
        int red = Math.round(first.red + factor * (second.red - first.red));
        int green = Math.round(first.green + factor * (second.green - first.green));
        int blue = Math.round(first.blue + factor * (second.blue - first.blue));

        return new RGB(red, green, blue);
    }
}
