package jex.http;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerTest {

    record Item(String name, int qty) {}

    private static Server server;
    private static final HttpClient client = HttpClient.newHttpClient();

    @BeforeAll
    static void start() {
        var router = new Router()
                .get("/ping", req -> "pong")
                .get("/items/{id}", req -> new Item("item-" + req.param("id"), 1))
                .post("/items", req -> Response.created(req.json(Item.class)))
                .delete("/items/{id}", req -> null)
                .get("/search", req -> "q=" + req.query("q", "none"))
                .get("/missing", req -> { throw HttpError.notFound("No such thing"); })
                .get("/boom", req -> { throw new IllegalStateException("a bug"); });
        server = Server.start(0, router);
    }

    @AfterAll
    static void stop() {
        server.stop();
    }

    private static HttpResponse<String> send(String method, String path, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + server.port() + path))
                .method(method, body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void stringsBecomeText() throws Exception {
        var response = send("GET", "/ping", null);
        assertEquals(200, response.statusCode());
        assertEquals("pong", response.body());
        assertTrue(response.headers().firstValue("Content-Type").orElseThrow().startsWith("text/plain"));
    }

    @Test
    void recordsBecomeJson() throws Exception {
        var response = send("GET", "/items/7", null);
        assertEquals(200, response.statusCode());
        assertEquals("{\"name\":\"item-7\",\"qty\":1}", response.body());
        assertEquals("application/json", response.headers().firstValue("Content-Type").orElseThrow());
    }

    @Test
    void readsJsonBodies() throws Exception {
        var response = send("POST", "/items", "{\"name\": \"pen\", \"qty\": 3}");
        assertEquals(201, response.statusCode());
        assertEquals("{\"name\":\"pen\",\"qty\":3}", response.body());
    }

    @Test
    void invalidBodiesAre400() throws Exception {
        var response = send("POST", "/items", "{\"name\": \"pen\"}");
        assertEquals(400, response.statusCode());
        assertEquals("{\"error\":\"Invalid request body: $.qty: missing, expected int\"}", response.body());
    }

    @Test
    void nullIs204() throws Exception {
        assertEquals(204, send("DELETE", "/items/7", null).statusCode());
    }

    @Test
    void readsQueryStrings() throws Exception {
        assertEquals("q=red pens", send("GET", "/search?q=red%20pens", null).body());
        assertEquals("q=none", send("GET", "/search", null).body());
    }

    @Test
    void httpErrorsSetTheStatus() throws Exception {
        var response = send("GET", "/missing", null);
        assertEquals(404, response.statusCode());
        assertEquals("{\"error\":\"No such thing\"}", response.body());
    }

    @Test
    void unknownPathsAre404AndWrongMethodsAre405() throws Exception {
        assertEquals(404, send("GET", "/nope", null).statusCode());

        var wrongMethod = send("PUT", "/items/7", "{}");
        assertEquals(405, wrongMethod.statusCode());
        assertEquals("GET, DELETE", wrongMethod.headers().firstValue("Allow").orElseThrow());
    }

    @Test
    void otherExceptionsAre500() throws Exception {
        var response = send("GET", "/boom", null);
        assertEquals(500, response.statusCode());
        assertEquals("{\"error\":\"Internal server error\"}", response.body());
    }
}
