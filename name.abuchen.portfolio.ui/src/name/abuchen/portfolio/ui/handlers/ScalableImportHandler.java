package name.abuchen.portfolio.ui.handlers;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import jakarta.inject.Named;

import org.eclipse.e4.core.di.annotations.CanExecute;
import org.eclipse.e4.core.di.annotations.Execute;
import org.eclipse.e4.ui.model.application.ui.basic.MPart;
import org.eclipse.e4.ui.services.IServiceConstants;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.dialogs.ProgressMonitorDialog;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.program.Program;
import org.eclipse.swt.widgets.Shell;

import name.abuchen.portfolio.datatransfer.scalable.ScalableCLI;
import name.abuchen.portfolio.ui.Messages;
import name.abuchen.portfolio.ui.editor.ClientInput;

public final class ScalableImportHandler
{
    @FunctionalInterface
    interface Operation<T>
    {
        T run(ScalableCLI cli, Consumer<String> activate) throws IOException, InterruptedException;
    }

    @CanExecute
    public boolean isVisible(@Named(IServiceConstants.ACTIVE_PART) MPart part)
    {
        return MenuHelper.isClientPartActive(part);
    }

    @Execute
    public void execute(@Named(IServiceConstants.ACTIVE_PART) MPart part,
                    @Named(IServiceConstants.ACTIVE_SHELL) Shell shell)
    {
        MenuHelper.getActiveClientInput(part).ifPresent(input -> start(shell, input));
    }

    private void start(Shell shell, ClientInput input)
    {
        if (ScalableBalances.targets(input.getClient()).isEmpty())
        {
            MessageDialog.openInformation(shell, Messages.ScalableTitle, Messages.ScalableNoTarget);
            return;
        }
        var executable = executable();
        if (executable == null)
        {
            MessageDialog.openInformation(shell, Messages.ScalableTitle, Messages.ScalableMissing);
            return;
        }

        List<String> sources = run(shell, executable, Messages.ScalableSource,
                        (cli, activate) -> cli.ready() ? cli.portfolios() : List.of());
        if (sources == null)
            return;
        if (sources.isEmpty())
        {
            var signedIn = run(shell, executable, Messages.ScalableSource, (cli, activate) -> cli.ready());
            if (signedIn == null)
                return;
            if (!signedIn && MessageDialog.openConfirm(shell, Messages.ScalableLogin, Messages.ScalableLoginHint))
                sources = run(shell, executable, Messages.ScalableLogin, (cli, activate) -> {
                    cli.login(activate);
                    return cli.portfolios();
                });
            else if (!signedIn)
                return;
        }
        if (sources == null)
            return;
        if (sources.isEmpty())
        {
            MessageDialog.openInformation(shell, Messages.ScalableTitle, Messages.ScalableNoSource);
            return;
        }
        var setup = new ScalableSelectionDialog(shell, input.getLabel(), input.getClient(), sources);
        while (setup.open() == Window.OK)
        {
            var choice = setup.choice();
            var data = run(shell, executable, Messages.ScalableRead,
                            (cli, activate) -> cli.load(choice.source(), choice.since()));
            if (data == null)
                return;
            try
            {
                var preview = new ScalablePreviewDialog(shell, input.getLabel(), input.getClient(), choice.target(), data);
                if (preview.open() != ScalablePreviewDialog.BACK)
                    return;
            }
            catch (IllegalArgumentException | ArithmeticException e)
            {
                MessageDialog.openError(shell, Messages.ScalableTitle, Messages.ScalableChanged);
                return;
            }
        }
    }

    static <T> T run(Shell parent, Path executable, String title, Operation<T> operation)
    {
        var result = new AtomicReference<T>();
        var display = parent.getDisplay();
        try
        {
            new ProgressMonitorDialog(parent).run(true, true, monitor -> {
                monitor.beginTask(title, -1);
                try
                {
                    var cli = new ScalableCLI(executable, monitor::isCanceled);
                    result.set(operation.run(cli, url -> {
                        monitor.subTask(url.substring(url.lastIndexOf('=') + 1));
                        display.asyncExec(() -> {
                            if (!parent.isDisposed() && !monitor.isCanceled() && !Program.launch(url))
                                MessageDialog.openInformation(parent, Messages.ScalableLogin, url);
                        });
                    }));
                    if (monitor.isCanceled())
                        throw new InterruptedException();
                }
                catch (IOException | RuntimeException e)
                {
                    throw new InvocationTargetException(e);
                }
                finally
                {
                    monitor.done();
                }
            });
            return result.get();
        }
        catch (InterruptedException cancelled)
        {
            return null;
        }
        catch (InvocationTargetException e)
        {
            MessageDialog.openError(parent, Messages.ScalableTitle, e.getCause() instanceof ScalableCLI.UnsafeSessionException
                            ? Messages.ScalableUnsafe : Messages.ScalableError);
            return null;
        }
    }

    /** Never resolve an executable from a workspace, portfolio file or the current directory. */
    @SuppressWarnings("nls")
    static Path executable()
    {
        var paths = new ArrayList<Path>();
        var configured = System.getProperty("portfolio.scalable.executable");
        if (configured != null)
            paths.add(Path.of(configured));
        else
        {
            String home = System.getenv("HOME");
            if (home != null)
            {
                paths.add(Path.of(home, "Applications/Sc.app/Contents/MacOS/sc"));
                paths.add(Path.of(home, ".local/bin/sc"));
            }
            paths.add(Path.of("/Applications/Sc.app/Contents/MacOS/sc"));
            paths.add(Path.of("/opt/homebrew/bin/sc"));
            paths.add(Path.of("/usr/local/bin/sc"));
            paths.add(Path.of("/usr/bin/sc"));
        }
        return paths.stream().filter(p -> p.isAbsolute() && Files.isRegularFile(p) && Files.isExecutable(p))
                        .findFirst().orElse(null);
    }
}
