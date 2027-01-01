package name.abuchen.portfolio.rest.spi;

/**
 * One thing a change does, as facts: the prompt puts them into words, because
 * the language lives in the application. What does not apply is null.
 *
 * @param kind
 *            what happens
 * @param name
 *            what it happens to: a field, an instrument, a class
 * @param place
 *            the class an assignment belongs to
 * @param value
 *            what it is set to; null for a field that is cleared
 * @param previous
 *            what it was before
 */
public record WriteDetail(Kind kind, String name, String place, String value, String previous)
{
    public enum Kind
    {
        /** a field of this API, by the name the API gives it */
        FIELD,
        /** a custom attribute, by the name the user gave it */
        ATTRIBUTE, //
        ADDED_INSTRUMENT, REMOVED_INSTRUMENT, //
        CREATED_CLASS, MOVED_CLASS, EDITED_CLASS, DELETED_CLASS, //
        CREATED_ASSIGNMENT, CHANGED_ASSIGNMENT, DELETED_ASSIGNMENT, //
        /** the watchlists and classes an instrument is deleted from */
        LEFT_WATCHLIST, LEFT_CLASS, //
        /** the weights of a vehicle over all classes, where they exceed a whole */
        EXCESSIVE_WEIGHT
    }
}
