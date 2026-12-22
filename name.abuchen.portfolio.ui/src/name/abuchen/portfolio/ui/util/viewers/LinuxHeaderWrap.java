package name.abuchen.portfolio.ui.util.viewers;

import java.util.Arrays;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Item;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.Tree;

import name.abuchen.portfolio.ui.PortfolioPlugin;

/**
 * GTK lays out a two-line header label itself, but SWT does not expose the space
 * it needs and the alignment of its lines. SWT internals are called reflectively,
 * as in {@code GtkUnfocusedTextColor}, so that the class loads on every platform.
 */
@SuppressWarnings("nls")
final class LinuxHeaderWrap
{
    /** horizontal padding of the GTK header button around the label */
    private static final int HEADER_PADDING = 16;

    /** width of the sort indicator next to the label, including spacing */
    static final int SORT_INDICATOR_WIDTH = 22;

    /** space between the image of a column and the label */
    private static final int IMAGE_SPACING = 3;

    private static final String HEADER_FONT_KEY = "$header_font$";

    private static boolean alignFailed;

    /** The bold font derived from the given font of the control. */
    private record HeaderFont(FontData[] source, Font font)
    {
    }

    private LinuxHeaderWrap()
    {
    }

    /** GTK draws the header labels in bold. */
    static Font headerFont(Control control)
    {
        var data = control.getFont().getFontData();

        // the theme engine changes the font after the first measurement
        if (control.getData(HEADER_FONT_KEY) instanceof HeaderFont cached)
        {
            if (Arrays.equals(cached.source(), data))
                return cached.font();
            cached.font().dispose();
        }
        else
        {
            control.addDisposeListener(e -> ((HeaderFont) control.getData(HEADER_FONT_KEY)).font().dispose());
        }

        var bold = control.getFont().getFontData();
        for (FontData fontData : bold)
            fontData.setStyle(fontData.getStyle() | SWT.BOLD);
        var font = new Font(control.getDisplay(), bold);
        control.setData(HEADER_FONT_KEY, new HeaderFont(data, font));
        return font;
    }

    /** GTK aligns the lines of a label to the left, whatever the alignment of the column. */
    static void alignLines(Item column)
    {
        var alignment = column.getStyle() & (SWT.CENTER | SWT.RIGHT);
        if (alignment == 0 || alignFailed)
            return;

        try
        {
            var gtk = Class.forName("org.eclipse.swt.internal.gtk.GTK");
            var labelHandle = column.getClass().getDeclaredField("labelHandle");
            labelHandle.setAccessible(true);
            var justify = gtk.getField(alignment == SWT.RIGHT ? "GTK_JUSTIFY_RIGHT" : "GTK_JUSTIFY_CENTER");
            gtk.getMethod("gtk_label_set_justify", long.class, int.class).invoke(null, labelHandle.getLong(column),
                            justify.getInt(null));
        }
        catch (ReflectiveOperationException | RuntimeException e)
        {
            alignFailed = true;
            PortfolioPlugin.log(e);
        }
    }

    /** Returns the width of a header item that is not available for the label. */
    static int labelMargin(Control control, Item column)
    {
        var image = column.getImage();
        return HEADER_PADDING + (isSortColumn(control, column) ? SORT_INDICATOR_WIDTH : 0)
                        + (image != null ? image.getBounds().width + IMAGE_SPACING : 0);
    }

    private static boolean isSortColumn(Control control, Item column)
    {
        if (control instanceof Table table)
            return table.getSortColumn() == column && table.getSortDirection() != SWT.NONE;
        if (control instanceof Tree tree)
            return tree.getSortColumn() == column && tree.getSortDirection() != SWT.NONE;
        return false;
    }
}
