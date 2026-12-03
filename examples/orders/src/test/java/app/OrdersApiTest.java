package app;

import jex.db.Db;
import jex.http.Server;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Talks to the real app over HTTP, with a fresh in-memory database. */
class OrdersApiTest {

    private static Server server;
    private static final HttpClient client = HttpClient.newHttpClient();

    @BeforeAll
    static void start() {
        var db = Db.connect("jdbc:h2:mem:orders-test;DB_CLOSE_DELAY=-1");
        Main.createTables(db);
        server = Server.start(0, Main.routes(new Orders(db)));
    }

    @AfterAll
    static void stop() {
        server.stop();
    }

    private static HttpResponse<String> call(String method, String path, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + server.port() + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void placeFindAndCancelAnOrder() throws Exception {
        var placed = call("POST", "/orders", "{\"sku\": \"A-12\", \"qty\": 2}");
        assertEquals(201, placed.statusCode());
        var order = jex.json.Json.read(placed.body(), Order.class);
        assertEquals(new Order(order.id(), "A-12", 2, Order.Status.OPEN), order);

        var found = call("GET", "/orders/" + order.id(), null);
        assertEquals(200, found.statusCode());
        assertEquals(placed.body(), found.body());

        var cancelled = call("POST", "/orders/" + order.id() + "/cancel", null);
        assertEquals("CANCELLED", jex.json.Json.read(cancelled.body(), Order.class).status().name());

        var again = call("POST", "/orders/" + order.id() + "/cancel", null);
        assertEquals(409, again.statusCode());
        assertEquals("{\"error\":\"Order " + order.id() + " is already cancelled\"}", again.body());
    }

    @Test
    void badRequestsSayWhatIsWrong() throws Exception {
        var noQty = call("POST", "/orders", "{\"sku\": \"A-12\", \"qty\": 0}");
        assertEquals(400, noQty.statusCode());
        assertEquals("{\"error\":\"Invalid request body: $: qty must be at least 1\"}", noQty.body());

        var badId = call("GET", "/orders/abc", null);
        assertEquals(400, badId.statusCode());
        assertEquals("{\"error\":\"Order ids are numbers, got: abc\"}", badId.body());

        assertEquals(404, call("GET", "/orders/99999", null).statusCode());
    }
}
