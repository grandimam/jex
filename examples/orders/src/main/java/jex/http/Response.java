package jex.http;

import jex.json.Json;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Response: what you send back, when returning a plain value isn't enough.
 *
 * Most handlers just return a value (Server turns it into a response):
 *   return order;   -> 200 with JSON
 *   return "ok";    -> 200 with text
 *   return null;    -> 204 with no body
 *
 * Use Response for anything else:
 *   return Response.created(order);                      -> 201 with JSON
 *   return Response.json(202, Map.of("queued", true));
 *   return Response.text("hello").header("Cache-Control", "no-store");
 *   return Response.redirect("/login");
 */
public record Response(int status, Map<String, String> headers, byte[] body) {

    public Response {
        headers = Map.copyOf(headers);
    }

    public static Response json(Object value) {
        return json(200, value);
    }

    public static Response json(int status, Object value) {
        return new Response(status, Map.of("Content-Type", "application/json"), utf8(Json.write(value)));
    }

    public static Response text(String text) {
        return text(200, text);
    }

    public static Response text(int status, String text) {
        return new Response(status, Map.of("Content-Type", "text/plain; charset=utf-8"), utf8(text));
    }

    public static Response created(Object value) {
        return json(201, value);
    }

    public static Response noContent() {
        return status(204);
    }

    public static Response status(int status) {
        return new Response(status, Map.of(), new byte[0]);
    }

    public static Response redirect(String location) {
        return new Response(302, Map.of("Location", location), new byte[0]);
    }

    /** A copy of this response with one more header. */
    public Response header(String name, String value) {
        var copy = new LinkedHashMap<>(headers);
        copy.put(name, value);
        return new Response(status, copy, body);
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
