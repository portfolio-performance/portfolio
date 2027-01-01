package name.abuchen.portfolio.rest.internal;

import java.util.List;
import java.util.Set;

import com.google.gson.JsonObject;

/** what a request body may name: a misspelled field is refused, not ignored */
/* package */ final class RequestFields
{
    private RequestFields()
    {
    }

    static void rejectUnknown(JsonObject body, Set<String> known, List<ApiException.FieldError> errors)
    {
        for (var field : body.keySet())
        {
            if (!known.contains(field))
                errors.add(new ApiException.FieldError(field, "unknown-field", "this request takes no such field")); //$NON-NLS-1$ //$NON-NLS-2$
        }
    }
}
