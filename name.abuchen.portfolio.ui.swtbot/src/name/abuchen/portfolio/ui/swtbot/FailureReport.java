package name.abuchen.portfolio.ui.swtbot;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.ImageLoader;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swtbot.swt.finder.finders.UIThreadRunnable;
import org.eclipse.swtbot.swt.finder.utils.SWTUtils;
import org.junit.rules.TestWatcher;
import org.junit.runner.Description;

/**
 * Writes screenshots and the widget tree of all windows when a test fails, so that the
 * failure can be diagnosed without running the test again.
 */
@SuppressWarnings("nls")
public class FailureReport extends TestWatcher
{
    private final Path directory = Path.of(System.getProperty("portfolio.failure-report.dir", "failure-report"));

    @Override
    protected void failed(Throwable e, Description description)
    {
        write(e, description, "");
    }

    /**
     * Writes the report of a failure. If that fails, too, the second exception
     * is added to the first one as suppressed.
     *
     * @param suffix
     *            appended to the file names, to keep other reports of the test
     */
    void write(Throwable e, Description description, String suffix)
    {
        var name = description.getTestClass().getSimpleName() + "." + description.getMethodName() + suffix;

        try
        {
            Files.createDirectories(directory);
            Files.writeString(directory.resolve(name + ".txt"), UIThreadRunnable.syncExec(this::describeShells));
            UIThreadRunnable.syncExec(() -> saveScreenshots(name));
        }
        catch (IOException | RuntimeException ex)
        {
            e.addSuppressed(ex);
        }
    }

    private void saveScreenshots(String name)
    {
        var index = 0;
        for (Shell shell : Display.getDefault().getShells())
        {
            if (!shell.isVisible())
                continue;

            var size = shell.getSize();
            var image = new Image(shell.getDisplay(), size.x, size.y);
            var gc = new GC(image);
            try
            {
                // macOS lets a process capture the display only with a
                // permission, but every window can paint itself
                shell.print(gc);

                var loader = new ImageLoader();
                loader.data = new ImageData[] { image.getImageData() };
                loader.save(directory.resolve(name + "." + index++ + ".png").toString(), SWT.IMAGE_PNG);
            }
            finally
            {
                gc.dispose();
                image.dispose();
            }
        }
    }

    private String describeShells()
    {
        var buffer = new StringBuilder();
        for (Shell shell : Display.getDefault().getShells())
            describe(shell, "", buffer);
        return buffer.toString();
    }

    private void describe(Control control, String indent, StringBuilder buffer)
    {
        buffer.append(indent).append(control.getClass().getSimpleName()).append(" '").append(SWTUtils.getText(control))
                        .append('\'');
        if (!control.isVisible())
            buffer.append(" (hidden)");
        if (!control.isEnabled())
            buffer.append(" (disabled)");
        buffer.append('\n');

        if (control instanceof Composite composite)
        {
            for (Control child : composite.getChildren())
                describe(child, indent + "  ", buffer);
        }
    }
}
