package name.abuchen.portfolio.rest.internal;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSyntaxException;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

/**
 * Reads a request body as RFC 8259 has it. Gson guesses: it keeps the last of
 * repeated keys and accepts unquoted names, and a write would then store what
 * the client never meant.
 */
@SuppressWarnings("nls")
public final class StrictJson
{
    /**
     * How deeply a body may nest objects and arrays. No request comes near it;
     * the bound is there because the parser recurses.
     */
    private static final int MAX_NESTING = 64;

    private StrictJson()
    {
    }

    public static JsonElement parse(byte[] body) throws IOException
    {
        var reader = new JsonReader(new StringReader(decode(body)));
        // a raw control character inside a string is malformed, not text
        reader.setStrictness(Strictness.STRICT);
        return readMessage(reader);
    }

    /**
     * The body as text. A new decoder reports malformed bytes, where
     * {@code new String} replaces them: a tool would then store text the client
     * never sent.
     */
    private static String decode(byte[] body) throws CharacterCodingException
    {
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(body)).toString();
    }

    /**
     * What a malformed body announces. Gson appends its own advice to a syntax
     * error - a hint to switch the reader to lenient parsing, plus a documentation
     * link - and that advice is a suggestion to accept the broken message, which is
     * exactly the wrong thing to tell a caller. Only where the reader stopped is
     * reported; a fault this reader raised itself is passed through as written.
     */
    public static String describeFailure(Exception e)
    {
        var message = e.getMessage();
        if (message == null)
            return "request body is not valid JSON";
        var position = message.indexOf(" at line ");
        if (position < 0)
            return "request body is not valid JSON: " + message;

        // Gson puts its advice on a second line after the position, so the position
        // is kept and everything from the line break on is dropped
        var end = message.indexOf('\n', position);
        var where = message.substring(position + 1, end < 0 ? message.length() : end);
        return "request body is not valid JSON, " + where;
    }

    /**
     * The whole body as one JSON value, strict: no trailing content, no repeated
     * key. Gson's reader would keep the last duplicate silently, and the Gson in
     * the target platform cannot be told otherwise, so the structure is walked
     * here. Number literals are handed to Gson so their text survives - an id is
     * echoed back exactly as the client sent it.
     */
    private static JsonElement readMessage(JsonReader reader) throws IOException
    {
        var value = readValue(reader, 0);

        if (reader.peek() != JsonToken.END_DOCUMENT)
            throw new JsonSyntaxException("unexpected content after the JSON message");

        return value;
    }

    private static JsonElement readValue(JsonReader reader, int depth) throws IOException
    {
        var token = reader.peek();

        // the walk recurses per object or array, and the body limit bounds the
        // size, not the nesting: a megabyte of brackets would overflow the stack.
        // Counted in containers, so that 64 levels hold whatever is innermost.
        if ((token == JsonToken.BEGIN_OBJECT || token == JsonToken.BEGIN_ARRAY) && depth >= MAX_NESTING)
            throw new JsonSyntaxException(
                            "the message is nested more than " + MAX_NESTING + " levels deep at " + reader.getPath());

        return switch (token)
        {
            case BEGIN_OBJECT -> readObject(reader, depth + 1);
            case BEGIN_ARRAY -> readArray(reader, depth + 1);
            case STRING -> new JsonPrimitive(reader.nextString());
            case NUMBER -> JsonParser.parseString(reader.nextString());
            case BOOLEAN -> new JsonPrimitive(reader.nextBoolean());
            case NULL ->
            {
                reader.nextNull();
                yield JsonNull.INSTANCE;
            }
            default -> throw new JsonSyntaxException("unexpected token " + token);
        };
    }

    private static JsonElement readObject(JsonReader reader, int depth) throws IOException
    {
        var object = new JsonObject();
        var seen = new HashSet<String>();

        reader.beginObject();
        while (reader.peek() != JsonToken.END_OBJECT)
        {
            var name = reader.nextName();
            if (!seen.add(name))
                throw new JsonSyntaxException("duplicate key \"" + name + "\" at " + reader.getPath());
            object.add(name, readValue(reader, depth));
        }
        reader.endObject();

        return object;
    }

    private static JsonElement readArray(JsonReader reader, int depth) throws IOException
    {
        var array = new JsonArray();

        reader.beginArray();
        while (reader.peek() != JsonToken.END_ARRAY)
            array.add(readValue(reader, depth));
        reader.endArray();

        return array;
    }
}
