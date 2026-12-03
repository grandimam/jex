package jex.http;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Router: matches a request to your handler.
 *
 *   var router = new Router()
 *       .get("/orders/{id}", req -> orders.find(req.param("id")))
 *       .post("/orders",     req -> orders.create(req.json(NewOrder.class)));
 *
 *   GET /orders/42  ->  the first handler, with req.param("id") = "42"
 *
 * Routes are checked in the order you add them, and the first match wins.
 * No annotations, no reflection. This file is all there is.
 */
public final class Router {

    /** Turns a request into a result. Server explains how results become responses. */
    @FunctionalInterface
    public interface Handler {
        Object handle(Request request) throws Exception;
    }

    /** A route that matched: its handler, and the values of its {params}. */
    public record Match(Handler handler, Map<String, String> params) {}

    private record Route(String method, String[] parts, Handler handler) {}

    private final List<Route> routes = new ArrayList<>();

    public Router get(String path, Handler handler)    { return add("GET", path, handler); }
    public Router post(String path, Handler handler)   { return add("POST", path, handler); }
    public Router put(String path, Handler handler)    { return add("PUT", path, handler); }
    public Router patch(String path, Handler handler)  { return add("PATCH", path, handler); }
    public Router delete(String path, Handler handler) { return add("DELETE", path, handler); }

    public Router add(String method, String path, Handler handler) {
        if (!path.startsWith("/")) throw new IllegalArgumentException("Route paths start with '/': " + path);
        routes.add(new Route(method.toUpperCase(Locale.ROOT), path.split("/"), handler));
        return this;
    }

    /** Finds the handler for this method and path. */
    public Optional<Match> find(String method, String path) {
        var given = path.split("/");
        for (var route : routes) {
            if (!route.method().equalsIgnoreCase(method)) continue;
            var params = match(route, given);
            if (params != null) return Optional.of(new Match(route.handler(), params));
        }
        return Optional.empty();
    }

    /** The methods that have a route for this path, like [GET, DELETE]. Empty if there are none. */
    public Set<String> methodsFor(String path) {
        var given = path.split("/");
        var methods = new LinkedHashSet<String>();
        for (var route : routes) {
            if (match(route, given) != null) methods.add(route.method());
        }
        return methods;
    }

    /** Returns the {param} values if the path fits the route, or null if it doesn't. */
    private static Map<String, String> match(Route route, String[] given) {
        if (route.parts().length != given.length) return null;
        var params = new HashMap<String, String>();
        for (int i = 0; i < given.length; i++) {
            var part = route.parts()[i];
            if (part.startsWith("{") && part.endsWith("}")) {
                if (given[i].isEmpty()) return null;
                params.put(part.substring(1, part.length() - 1), given[i]);
            } else if (!part.equals(given[i])) {
                return null;
            }
        }
        return params;
    }
}
