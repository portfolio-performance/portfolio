package name.abuchen.portfolio.model;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

public final class ClientFiles
{
    private ClientFiles()
    {
    }

    /**
     * Follows links. A file that does not exist is compared by its normalized
     * absolute path.
     */
    public static boolean isSameFile(File a, File b)
    {
        var pathA = a.toPath().toAbsolutePath();
        var pathB = b.toPath().toAbsolutePath();

        try
        {
            // before normalizing: on Unix, ".." past a linked directory leads to the parent of the link's target
            return Files.isSameFile(pathA, pathB);
        }
        catch (IOException e)
        {
            return pathA.normalize().equals(pathB.normalize());
        }
    }
}
