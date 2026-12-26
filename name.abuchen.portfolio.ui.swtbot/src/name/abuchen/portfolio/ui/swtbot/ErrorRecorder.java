package name.abuchen.portfolio.ui.swtbot;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import org.eclipse.core.runtime.ILogListener;
import org.eclipse.core.runtime.IStatus;

/** Collects what the application logs as an error, from any thread. */
@SuppressWarnings("nls")
/* package */ class ErrorRecorder implements ILogListener
{
    private final List<String> errors = new CopyOnWriteArrayList<>();

    @Override
    public void logging(IStatus status, String plugin)
    {
        if (status.matches(IStatus.ERROR))
            errors.add(describe(status));
    }

    public List<String> getErrors()
    {
        return errors;
    }

    private String describe(IStatus status)
    {
        var text = status.getPlugin() + ": " + status.getMessage();

        if (status.getException() != null)
        {
            text += "\n  " + status.getException();
            for (var element : Stream.of(status.getException().getStackTrace()).limit(5).toList())
                text += "\n    at " + element;
        }

        for (var child : status.getChildren())
            text += "\n" + describe(child);

        return text;
    }
}
