# orders: an example jex app

A small orders API, built with `jex new orders` and `jex add http db`.

```
jex run
curl -X POST localhost:8080/orders -d '{"sku": "A-12", "qty": 2}'
curl localhost:8080/orders/1
curl -X POST localhost:8080/orders/1/cancel
jex test
```

## Where things are

- `src/main/java/app/Main.java` creates the database, the `Orders` logic and the routes. It's the whole wiring of the app, in one screen.
- `src/main/java/app/Orders.java`: list, find, place, cancel.
- `src/main/java/app/Order.java` and `NewOrder.java` are the data. `NewOrder` checks itself, so bad input becomes a 400 with a clear message.
- `src/main/java/jex/`: the `http`, `db` and `json` blocks. They're this project's code now.
- `src/test/java/app/OrdersApiTest.java` runs the real app over HTTP.

It uses H2, an in-memory database, so it runs with no setup. To use Postgres instead, swap the H2 dependency in `pom.xml` for `org.postgresql:postgresql` and set `DB_URL`.
