package name.abuchen.portfolio.ui.editor;

import java.io.File;
import java.util.Collection;
import java.util.Optional;

import org.eclipse.e4.ui.model.application.MApplication;
import org.eclipse.e4.ui.model.application.ui.basic.MPart;
import org.eclipse.e4.ui.model.application.ui.basic.MPartStack;
import org.eclipse.e4.ui.workbench.modeling.EModelService;
import org.eclipse.e4.ui.workbench.modeling.EPartService;
import org.eclipse.e4.ui.workbench.modeling.EPartService.PartState;

import name.abuchen.portfolio.model.ClientFiles;
import name.abuchen.portfolio.ui.UIConstants;

/**
 * Opens each client file in at most one tab.
 */
public final class ClientFileParts
{
    private ClientFileParts()
    {
    }

    /**
     * Looks for an open tab in every window, not only in the window of the
     * given part service.
     */
    public static MPart show(File file, MPart activePart, MApplication app, EModelService modelService,
                    EPartService partService)
    {
        var existing = find(modelService.findElements(app, UIConstants.Part.PORTFOLIO, MPart.class), file);
        if (existing.isPresent())
        {
            var part = existing.get();
            var window = modelService.getTopLevelWindowFor(part);
            var service = window != null && window.getContext() != null
                            ? window.getContext().get(EPartService.class)
                            : partService;
            service.activate(part);
            return part;
        }

        MPart part = partService.createPart(UIConstants.Part.PORTFOLIO);
        part.setLabel(file.getName());
        part.setTooltip(file.getAbsolutePath());
        part.getPersistedState().put(UIConstants.PersistedState.FILENAME, file.getAbsolutePath());

        if (activePart != null)
            activePart.getParent().getChildren().add(part);
        else
            ((MPartStack) modelService.find(UIConstants.PartStack.MAIN, app)).getChildren().add(part);

        part.setVisible(true);
        part.getParent().setVisible(true);
        partService.showPart(part, PartState.ACTIVATE);
        return part;
    }

    /**
     * Returns the tab that shows the file. Different spellings of one path,
     * and links to it, count as the same file.
     */
    public static Optional<MPart> find(Collection<MPart> parts, File file)
    {
        return parts.stream() //
                        .filter(p -> UIConstants.Part.PORTFOLIO.equals(p.getElementId())) //
                        .filter(p -> {
                            var filename = p.getPersistedState().get(UIConstants.PersistedState.FILENAME);
                            return filename != null && ClientFiles.isSameFile(file, new File(filename));
                        }) //
                        .findFirst();
    }
}
