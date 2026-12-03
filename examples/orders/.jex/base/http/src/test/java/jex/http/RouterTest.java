package jex.http;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RouterTest {

    private final Router router = new Router()
            .get("/", req -> "home")
            .get("/orders", req -> "list")
            .get("/orders/{id}", req -> "one " + req.param("id"))
            .delete("/orders/{id}", req -> "deleted")
            .get("/orders/{id}/items/{item}", req -> req.param("id") + "/" + req.param("item"));

    private Object call(String method, String path) throws Exception {
        var match = router.find(method, path).orElseThrow();
        return match.handler().handle(new Request(method, path, match.params()));
    }

    @Test
    void matchesFixedPaths() throws Exception {
        assertEquals("home", call("GET", "/"));
        assertEquals("list", call("GET", "/orders"));
        assertEquals("list", call("GET", "/orders/"));
    }

    @Test
    void readsPathParams() throws Exception {
        assertEquals("one 42", call("GET", "/orders/42"));
        assertEquals("42/7", call("GET", "/orders/42/items/7"));
        assertEquals(Map.of("id", "42"), router.find("GET", "/orders/42").orElseThrow().params());
    }

    @Test
    void matchesTheMethodToo() throws Exception {
        assertEquals("deleted", call("DELETE", "/orders/42"));
        assertTrue(router.find("POST", "/orders/42").isEmpty());
        assertEquals(Set.of("GET", "DELETE"), router.methodsFor("/orders/42"));
    }

    @Test
    void unknownPathsDontMatch() {
        assertTrue(router.find("GET", "/customers").isEmpty());
        assertTrue(router.find("GET", "/orders/42/extra").isEmpty());
        assertTrue(router.methodsFor("/customers").isEmpty());
    }
}
