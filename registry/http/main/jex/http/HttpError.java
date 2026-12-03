package jex.http;

/**
 * HttpError: throw it to stop a request and send an error status.
 *
 *   throw HttpError.notFound("No order " + id);      -> 404  {"error": "No order 42"}
 *   throw HttpError.badRequest("qty must be > 0");   -> 400
 *   throw new HttpError(429, "Slow down");           -> any status you like
 *
 * Server sends these as they are. Any other exception becomes a 500, with its stack trace logged.
 */
public class HttpError extends RuntimeException {

    private final int status;

    public HttpError(int status, String message) {
        super(message, null, false, false); // no stack trace: this is an answer, not a bug
        this.status = status;
    }

    public int status() {
        return status;
    }

    public static HttpError badRequest(String message)   { return new HttpError(400, message); }
    public static HttpError unauthorized(String message) { return new HttpError(401, message); }
    public static HttpError forbidden(String message)    { return new HttpError(403, message); }
    public static HttpError notFound(String message)     { return new HttpError(404, message); }
    public static HttpError conflict(String message)     { return new HttpError(409, message); }
}
