package jex.json;

/**
 * Thrown when JSON is invalid, or doesn't fit the type you asked for.
 * The message says where, using a path like $.items[2].qty
 */
public class JsonException extends RuntimeException {

    public JsonException(String message) {
        super(message);
    }

    public JsonException(String message, Throwable cause) {
        super(message, cause);
    }
}
