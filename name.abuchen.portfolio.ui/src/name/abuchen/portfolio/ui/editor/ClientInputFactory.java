package name.abuchen.portfolio.ui.editor;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.eclipse.e4.core.contexts.ContextInjectionFactory;
import org.eclipse.e4.core.contexts.IEclipseContext;
import org.eclipse.e4.core.di.annotations.Creatable;
import org.eclipse.e4.core.services.events.IEventBroker;

import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ClientFactory;
import name.abuchen.portfolio.model.ClientFileClaim;
import name.abuchen.portfolio.model.ClientFiles;
import name.abuchen.portfolio.model.OpenFileMarker;
import name.abuchen.portfolio.ui.selection.SelectionService;

@Creatable
@Singleton
public class ClientInputFactory
{
    private Map<ClientInput, AtomicInteger> cache = new HashMap<>();

    @Inject
    private IEclipseContext context;

    @Inject
    private IEventBroker broker;

    @Inject
    private SelectionService selectionService;

    /**
     * Asks only if someone other than this application holds the file. Returns
     * empty if the answer is no.
     */
    public Optional<ClientInput> open(File clientFile, Predicate<OpenFileMarker.Holder> openAnyway)
    {
        var alreadyOpen = find(clientFile);
        if (alreadyOpen.isPresent())
            return alreadyOpen;

        // not synchronized: the question may open a dialog, and other threads need this factory meanwhile
        return ClientFileClaim.open(clientFile.toPath(), openAnyway).map(claim -> load(clientFile, claim));
    }

    private synchronized ClientInput load(File clientFile, ClientFileClaim claim)
    {
        // while a dialog is open, the file can be opened in another tab
        var openedMeanwhile = find(clientFile);
        if (openedMeanwhile.isPresent())
        {
            claim.release();
            return openedMeanwhile.get();
        }

        ClientInput answer = new ClientInput(this, clientFile.getName(), clientFile, claim);
        ContextInjectionFactory.inject(answer, context);

        cache.put(answer, new AtomicInteger());

        if (!ClientFactory.isEncrypted(clientFile))
            new LoadClientThread(answer, broker, new ProgressProvider(answer), null).start();

        return answer;
    }

    private synchronized Optional<ClientInput> find(File clientFile)
    {
        return cache.keySet().stream().filter(i -> hasFile(i, clientFile)).findAny();
    }

    /* package */ synchronized boolean isOpenInOtherTab(ClientInput self, File file)
    {
        return cache.keySet().stream().anyMatch(i -> i != self && hasFile(i, file));
    }

    private static boolean hasFile(ClientInput input, File file)
    {
        return input.getFile() != null && ClientFiles.isSameFile(input.getFile(), file);
    }

    public synchronized ClientInput create(String label, Client client)
    {
        ClientInput answer = new ClientInput(this, label, null, ClientFileClaim.unsaved());
        ContextInjectionFactory.inject(answer, context);
        answer.setClient(client);
        answer.touch();

        cache.put(answer, new AtomicInteger());

        return answer;
    }

    public synchronized void incrementEditorCount(ClientInput clientInput)
    {
        cache.computeIfAbsent(clientInput, i -> new AtomicInteger()).incrementAndGet();
    }

    public synchronized void decrementEditorCount(ClientInput clientInput)
    {
        int newCount = cache.computeIfAbsent(clientInput, i -> new AtomicInteger()).decrementAndGet();

        if (newCount <= 0)
        {
            cache.remove(clientInput);

            clientInput.dispose();

            selectionService.getSelection(clientInput.getClient()).ifPresent(s -> selectionService.setSelection(null));
        }
    }

    public synchronized List<ClientInput> listOpenClients()
    {
        return cache.keySet().stream().filter(ci -> ci.getClient() != null).toList();
    }
}
