# http

An HTTP server where routes are plain functions: a request comes in, a value goes out.

```java
var router = new Router()
    .get("/hello/{name}", req -> "Hello " + req.param("name"))
    .get("/orders/{id}",  req -> orders.find(req.param("id")))
    .post("/orders",      req -> Response.created(orders.create(req.json(NewOrder.class))));

Server.start(8080, router);
```

## What handlers return

| Return | Response |
|---|---|
| a record, map or list | 200, JSON |
| a `String` | 200, text |
| `null` | 204, no body |
| a `Response` | exactly that: `Response.created(x)`, `Response.redirect("/x")`, `.header(...)` |
| `throw HttpError.notFound("...")` | 404 `{"error": "..."}`. Also `badRequest`, `unauthorized`, `forbidden`, `conflict`, or `new HttpError(status, msg)` |
| any other exception | 500, with the stack trace logged |

## Reading the request

```java
req.param("id")             // /orders/{id}
req.query("page", "1")      // ?page=2
req.header("Authorization")
req.json(NewOrder.class)    // invalid JSON → 400 with a message saying what's wrong
req.body()
```

## Testing a handler

You can call a handler without starting a server:

```java
var handler = router.find("GET", "/orders/42").orElseThrow();
var result  = handler.handler().handle(new Request("GET", "/orders/42", handler.params()));
```

Or start a real server on a free port: `Server.start(0, router)`, then read `server.port()`. `ServerTest.java` shows how.

## How it works

- `Router.java` matches method and path to a handler. Routes are checked in order, and the first match wins.
- `Server.java` runs on the JDK's built-in HTTP server, with one virtual thread per request. Blocking code is fine. It's the only file that knows which server is underneath.
- `Request.java`, `Response.java` and `HttpError.java` are small value types.

Every request is logged as one line: `GET /orders/42 -> 200 (3 ms)`.

Requires the `json` block.
