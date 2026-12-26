package name.abuchen.portfolio.model;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.Assume.assumeNoException;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

@SuppressWarnings("nls")
public class ClientFilesTest
{
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void sameAbsolutePathIsSameFile() throws IOException
    {
        var file = folder.newFile("portfolio.xml");

        assertThat(ClientFiles.isSameFile(file, new File(file.getAbsolutePath())), is(true));
    }

    @Test
    public void pathThroughParentDirectoryIsSameFile() throws IOException
    {
        var file = folder.newFile("portfolio.xml");
        folder.newFolder("sub");

        var detour = new File(folder.getRoot(), "sub/../portfolio.xml");

        assertThat(ClientFiles.isSameFile(file, detour), is(true));
    }

    @Test
    public void differentFilesAreNotSameFile() throws IOException
    {
        var a = folder.newFile("a.xml");
        var b = folder.newFile("b.xml");

        assertThat(ClientFiles.isSameFile(a, b), is(false));
    }

    @Test
    public void missingFileComparesByPath()
    {
        var missing = new File(folder.getRoot(), "missing.xml");
        var detour = new File(folder.getRoot(), "sub/../missing.xml");

        assertThat(ClientFiles.isSameFile(missing, detour), is(true));
        assertThat(ClientFiles.isSameFile(missing, new File(folder.getRoot(), "other.xml")), is(false));
    }

    @Test
    public void symbolicLinkIsSameFile() throws IOException
    {
        var file = folder.newFile("portfolio.xml");
        var link = new File(folder.getRoot(), "link.xml");

        try
        {
            Files.createSymbolicLink(link.toPath(), file.toPath());
        }
        catch (IOException | UnsupportedOperationException e)
        {
            // Windows allows links only in developer mode or as administrator
            assumeNoException(e);
        }

        assertThat(ClientFiles.isSameFile(file, link), is(true));
    }

    @Test
    public void pathThroughALinkedDirectoryIsTheFileItOpens() throws IOException
    {
        var file = folder.newFile("portfolio.xml");
        var target = folder.newFolder("else", "sub");
        var elsewhere = folder.newFile("else/portfolio.xml");
        var link = new File(folder.getRoot(), "link");
        Files.writeString(file.toPath(), "here");
        Files.writeString(elsewhere.toPath(), "elsewhere");

        try
        {
            Files.createSymbolicLink(link.toPath(), target.toPath());
        }
        catch (IOException | UnsupportedOperationException e)
        {
            // Windows allows links only in developer mode or as administrator
            assumeNoException(e);
        }

        var detour = new File(link, "../portfolio.xml");

        // Windows resolves ".." before the link, Unix after it: assert against the file actually read
        var opensElsewhere = Files.readString(detour.toPath()).equals("elsewhere");
        assertThat(ClientFiles.isSameFile(detour, elsewhere), is(opensElsewhere));
        assertThat(ClientFiles.isSameFile(detour, file), is(!opensElsewhere));
    }
}
