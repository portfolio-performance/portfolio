package name.abuchen.portfolio.ui.swtbot;

import java.nio.file.Path;

import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swtbot.swt.finder.SWTBot;
import org.eclipse.swtbot.swt.finder.finders.UIThreadRunnable;
import org.eclipse.swtbot.swt.finder.results.Result;
import org.eclipse.swtbot.swt.finder.results.VoidResult;
import org.eclipse.swtbot.swt.finder.waits.DefaultCondition;
import org.mockito.MockedConstruction;
import org.mockito.Mockito;

/**
 * Answers the next file dialog as if the user had picked a file. SWTBot cannot
 * drive native dialogs, therefore the application gets a mock instead.
 * <p>
 * Closing fails if the application did not ask for a file.
 */
@SuppressWarnings("nls")
/* package */ final class NativeFileDialog implements AutoCloseable
{
    private final MockedConstruction<FileDialog> dialogs;

    private NativeFileDialog(MockedConstruction<FileDialog> dialogs)
    {
        this.dialogs = dialogs;
    }

    public static NativeFileDialog picks(Path file)
    {
        // Mockito replaces the constructor only for the calling thread
        Result<MockedConstruction<FileDialog>> mock = () -> Mockito.mockConstruction(FileDialog.class,
                        (dialog, context) -> {
                            Mockito.when(dialog.open()).thenReturn(file.toString());
                            Mockito.when(dialog.getFilterPath()).thenReturn(file.getParent().toString());
                            Mockito.when(dialog.getFileName()).thenReturn(file.getFileName().toString());
                            Mockito.when(dialog.getFileNames())
                                            .thenReturn(new String[] { file.getFileName().toString() });
                        });
        return new NativeFileDialog(UIThreadRunnable.syncExec(mock));
    }

    @Override
    public void close()
    {
        try
        {
            // a click returns before the application has asked for the file
            new SWTBot().waitUntil(new DefaultCondition()
            {
                @Override
                public boolean test()
                {
                    Result<Boolean> query = () -> !dialogs.constructed().isEmpty();
                    return UIThreadRunnable.syncExec(query);
                }

                @Override
                public String getFailureMessage()
                {
                    return "the application did not open a file dialog";
                }
            });
        }
        finally
        {
            VoidResult close = dialogs::close;
            UIThreadRunnable.syncExec(close);
        }
    }
}
