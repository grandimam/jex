package jex.http;

import jex.json.Json;
import jex.json.JsonException;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Request: what the client sent.
 *
 *   req.param("id")              // from the route path: /orders/{id}
 *   req.query("page")            // from ?page=2, or null if it's not there
 *   req.query("page", "1")       // with a default
 *   req.header("Authorization")  // any capitalization works; null if it's not there
 *   req.json(NewOrder.class)     // the body as a record; invalid JSON stops with 400 Bad Request
 *   req.body()                   // the body as text
 */
public final class Request {

    private final String method;
    private final String path;
    private final Map<String, String> query;
    private final Map<String, String> headers;
    private final byte[] body;
    private final Map<String, String> params;

    /**
     * Server builds requests for you. Build one yourself to test a handler without a server:
     *   handler.handle(new Request("GET", "/orders/42", Map.of("id", "42")))
     */
    public Request(String method, String path, Map<String, String> params) {
        this(method, path, null, Map.of(), new byte[0], params);
    }

    public Request(String method, String path, String rawQuery, Map<String, String> headers,
                   byte[] body, Map<String, String> params) {
        this.method = method;
        this.path = path;
        this.query = parseQuery(rawQuery);
        this.headers = new HashMap<>();
        headers.forEach((name, value) -> this.headers.put(name.toLowerCase(Locale.ROOT), value));
        this.body = body;
        this.params = Map.copyOf(params);
    }

    public String method() {
        return method;
    }

    public String path() {
        return path;
    }

    /** A value from the route path. For the route /orders/{id}, use req.param("id"). */
    public String param(String name) {
        var value = params.get(name);
        if (value == null) {
            throw new IllegalArgumentException(
                    "This route has no {" + name + "} in its path. Its path params are: " + params.keySet());
        }
        return value;
    }

    public String query(String name) {
        return query.get(name);
    }

    public String query(String name, String fallback) {
        return query.getOrDefault(name, fallback);
    }

    public String header(String name) {
        return headers.get(name.toLowerCase(Locale.ROOT));
    }

    public String body() {
        return new String(body, StandardCharsets.UTF_8);
    }

    public byte[] bytes() {
        return body.clone();
    }

    /** The body read into a type, usually a record. Invalid JSON stops the request with 400 Bad Request. */
    public <T> T json(Class<T> type) {
        try {
            return Json.read(body(), type);
        } catch (JsonException e) {
            throw HttpError.badRequest("Invalid request body: " + e.getMessage());
        }
    }

    /** The body as plain JSON values: Map, List, String, Long, Double, Boolean or null. */
    public Object json() {
        try {
            return Json.parse(body());
        } catch (JsonException e) {
            throw HttpError.badRequest("Invalid request body: " + e.getMessage());
        }
    }

    private static Map<String, String> parseQuery(String raw) {
        var out = new HashMap<String, String>();
        if (raw == null || raw.isEmpty()) return out;
        for (var pair : raw.split("&")) {
            if (pair.isEmpty()) continue;
            var eq = pair.indexOf('=');
            var key = decode(eq < 0 ? pair : pair.substring(0, eq));
            var value = eq < 0 ? "" : decode(pair.substring(eq + 1));
            out.putIfAbsent(key, value);
        }
        return out;
    }

    private static String decode(String s) {
        return URLDecoder.decode(s, StandardCharsets.UTF_8);
    }
}
