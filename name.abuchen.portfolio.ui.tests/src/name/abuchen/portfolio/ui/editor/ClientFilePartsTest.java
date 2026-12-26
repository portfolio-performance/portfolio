package name.abuchen.portfolio.ui.editor;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import org.eclipse.e4.ui.model.application.ui.basic.MBasicFactory;
import org.eclipse.e4.ui.model.application.ui.basic.MPart;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import name.abuchen.portfolio.ui.UIConstants;

@SuppressWarnings("nls")
public class ClientFilePartsTest
{
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private static MPart part(String elementId, String filename)
    {
        var part = MBasicFactory.INSTANCE.createPart();
        part.setElementId(elementId);
        if (filename != null)
            part.getPersistedState().put(UIConstants.PersistedState.FILENAME, filename);
        return part;
    }

    @Test
    public void findsPortfolioPartShowingFile() throws IOException
    {
        var file = folder.newFile("portfolio.xml");
        var other = part(UIConstants.Part.PORTFOLIO, folder.newFile("other.xml").getAbsolutePath());
        var match = part(UIConstants.Part.PORTFOLIO, file.getAbsolutePath());

        assertThat(ClientFileParts.find(List.of(other, match), file), is(Optional.of(match)));
    }

    @Test
    public void ignoresOtherPartsShowingFile() throws IOException
    {
        var file = folder.newFile("portfolio.xml");
        var textViewer = part(UIConstants.Part.TEXT_VIEWER, file.getAbsolutePath());

        assertThat(ClientFileParts.find(List.of(textViewer), file), is(Optional.empty()));
    }

    @Test
    public void ignoresPortfolioPartWithoutFile() throws IOException
    {
        var file = folder.newFile("portfolio.xml");
        var unsaved = part(UIConstants.Part.PORTFOLIO, null);

        assertThat(ClientFileParts.find(List.of(unsaved), file), is(Optional.empty()));
    }
}
