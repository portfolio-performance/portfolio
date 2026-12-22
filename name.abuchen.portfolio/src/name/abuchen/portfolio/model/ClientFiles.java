package name.abuchen.portfolio.model;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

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
        var pathA = normalized(a);
        var pathB = normalized(b);

        if (pathA.equals(pathB))
            return true;

        try
        {
            return Files.isSameFile(pathA, pathB);
        }
        catch (IOException e)
        {
            return false;
        }
    }

    private static Path normalized(File file)
    {
        return file.toPath().toAbsolutePath().normalize();
    }
}
