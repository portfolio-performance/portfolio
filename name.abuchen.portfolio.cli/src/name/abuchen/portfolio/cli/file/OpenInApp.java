package name.abuchen.portfolio.cli.file;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import name.abuchen.portfolio.cli.command.Warning;
import name.abuchen.portfolio.cli.command.WarningSpec;
import name.abuchen.portfolio.model.OpenFileMarker;

/**
 * Whether Portfolio Performance has a client file open, as the marker file
 * the app keeps next to it says. The marker is read the same way the app
 * reads it.
 */
public final class OpenInApp
{
    static final String CODE = "file-open-in-app";

    /** For commands that only read. Short, because every read command's help lists it. */
    public static final WarningSpec ON_READ = new WarningSpec(CODE,
                    "Open in the app; its unsaved changes are missing.");

    private OpenInApp()
    {
    }

    public static Optional<OpenFileMarker.Holder> holder(Path file)
    {
        return OpenFileMarker.holder(file.toAbsolutePath());
    }

    public static Warning warning(OpenFileMarker.Holder holder)
    {
        var warning = new Warning(CODE, describe(holder)
                        + " The result may miss changes not saved there yet.");
        fields(holder).forEach(warning::with);
        return warning;
    }

    /** Names who holds the file and how to clear a marker that outlived the app. */
    static String describe(OpenFileMarker.Holder holder)
    {
        var who = "Portfolio Performance on " + (holder.host() != null ? holder.host() : "an unknown host");
        var since = holder.since() != null ? " since " + holder.since() : "";
        return who + " has the client file open" + since + ". If it no longer has, delete the marker file "
                        + holder.marker().toAbsolutePath() + ".";
    }

    static Map<String, Object> fields(OpenFileMarker.Holder holder)
    {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("marker", holder.marker().toAbsolutePath().toString());
        if (holder.host() != null)
            fields.put("host", holder.host());
        if (holder.since() != null)
            fields.put("since", holder.since().toString());
        return fields;
    }
}
