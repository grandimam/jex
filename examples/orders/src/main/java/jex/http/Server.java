package jex.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * Server: listens on a port and hands each request to your Router.
 *
 *   Server.start(8080, router);
 *
 * Each request runs on its own virtual thread, so a handler can block (query a database,
 * call another API) without holding up other requests. No async code needed.
 *
 * What a handler returns becomes the response:
 *   Response      -> sent as it is
 *   String        -> 200, text
 *   null          -> 204, no body
 *   anything else -> 200, JSON (records, maps, lists...)
 *
 * Throw HttpError for 4xx answers. Any other exception becomes a 500 and is logged with its stack trace.
 *
 * Built on the JDK's own HTTP server. This file is the only one that knows that: if you
 * outgrow it, swap in Jetty or Helidon here and nothing else changes.
 */
public final class Server {

    private final HttpServer http;

    private Server(HttpServer http) {
        this.http = http;
    }

    /** Starts listening. Use port 0 to pick any free port (handy in tests), then read port(). */
    public static Server start(int port, Router router) {
        try {
            var http = HttpServer.create(new InetSocketAddress(port), 0);
            http.createContext("/", exchange -> handle(exchange, router));
            http.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            http.start();
            System.out.println("Listening on http://localhost:" + http.getAddress().getPort());
            return new Server(http);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not start the server on port " + port + ": " + e.getMessage(), e);
        }
    }

    public int port() {
        return http.getAddress().getPort();
    }

    public void stop() {
        http.stop(0);
    }

    private static void handle(HttpExchange exchange, Router router) {
        var started = System.nanoTime();
        var method = exchange.getRequestMethod();
        var path = exchange.getRequestURI().getPath();

        var response = respond(exchange, router, method, path);
        try {
            send(exchange, response);
        } catch (IOException clientWentAway) {
            // Nothing useful to do: the client closed the connection.
        } finally {
            exchange.close();
        }

        var millis = (System.nanoTime() - started) / 1_000_000;
        System.out.printf("%s %s -> %d (%d ms)%n", method, path, response.status(), millis);
    }

    private static Response respond(HttpExchange exchange, Router router, String method, String path) {
        try {
            var match = router.find(method, path);
            if (match.isEmpty()) {
                var allowed = router.methodsFor(path);
                if (allowed.isEmpty()) return error(404, "Not found: " + method + " " + path);
                var list = String.join(", ", allowed);
                return error(405, method + " isn't allowed here. Use: " + list).header("Allow", list);
            }
            var request = read(exchange, match.get().params());
            return toResponse(match.get().handler().handle(request));
        } catch (HttpError e) {
            return error(e.status(), e.getMessage());
        } catch (Exception e) {
            System.err.println("Error handling " + method + " " + path + ":");
            e.printStackTrace();
            return error(500, "Internal server error");
        }
    }

    static Response toResponse(Object result) {
        return switch (result) {
            case null -> Response.noContent();
            case Response response -> response;
            case String text -> Response.text(text);
            default -> Response.json(result);
        };
    }

    private static Response error(int status, String message) {
        return Response.json(status, Map.of("error", message));
    }

    private static Request read(HttpExchange exchange, Map<String, String> params) throws IOException {
        var headers = new HashMap<String, String>();
        exchange.getRequestHeaders().forEach((name, values) ->
                headers.put(name.toLowerCase(Locale.ROOT), values.isEmpty() ? "" : values.get(0)));
        byte[] body;
        try (var in = exchange.getRequestBody()) {
            body = in.readAllBytes();
        }
        var uri = exchange.getRequestURI();
        return new Request(exchange.getRequestMethod(), uri.getPath(), uri.getRawQuery(), headers, body, params);
    }

    private static void send(HttpExchange exchange, Response response) throws IOException {
        response.headers().forEach((name, value) -> exchange.getResponseHeaders().set(name, value));
        var body = response.body();
        if (body.length == 0) {
            exchange.sendResponseHeaders(response.status(), -1);
            return;
        }
        exchange.sendResponseHeaders(response.status(), body.length);
        try (var out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
