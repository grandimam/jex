# db

Run SQL and get records back. You write the SQL, and `Db` does the JDBC plumbing.

```java
record Order(long id, String sku, int qty) {}

var db = Db.connect(System.getenv("DB_URL"));

List<Order>     open  = db.all(Order.class, "select * from orders where status = ?", "open");
Optional<Order> order = db.one(Order.class, "select * from orders where id = ?", 42);
long count            = db.one(Long.class, "select count(*) from orders").orElse(0L);
long id               = db.insert("insert into orders (sku, qty) values (?, ?)", "A-12", 2);
int changed           = db.exec("update orders set qty = ? where id = ?", 3, id);
```

## Transactions

```java
db.tx(tx -> {
    tx.exec("update stock set qty = qty - ? where sku = ?", 2, "A-12");
    tx.insert("insert into orders (sku, qty) values (?, ?)", "A-12", 2);
    return null;
});
```

Inside `tx(...)`, use `tx`, not `db`. If the code throws, nothing is saved.

## Rules

- Always pass values with `?`. Never glue values into the SQL string, because that's how SQL injection happens.
- Rows become records by column name. `order_id`, `ORDER_ID` and `orderId` all fill the component `orderId`.
- Every record component needs a column. A missing column is an error that lists what the query did return.
- A NULL column can't go into an `int`, `long` or `boolean`. Use `Integer` and the other wrapper types for nullable columns.
- Enums are stored and read by name.

## Your database's driver

`Db` works with any database that has a JDBC driver. Add the driver to `pom.xml`, inside `<dependencies>`:

| Database | Driver |
|---|---|
| Postgres | `org.postgresql:postgresql:42.7.4` |
| MySQL | `com.mysql:mysql-connector-j:9.1.0` |
| SQLite | `org.xerial:sqlite-jdbc:3.47.1.0` |
| H2 (in-memory, good for tests) | `com.h2database:h2:2.3.232` |

## Connections

`Db.connect` keeps up to 10 idle connections around so it doesn't reconnect for every query. For heavy production load, use a real pool and hand it over: `Db.of(hikariDataSource)`.

## Files

- `Db.java`: queries, transactions and the small connection pool.
- `Rows.java`: turns rows into records, maps or single values.
- `DbException.java`: errors, including the SQL that failed.
