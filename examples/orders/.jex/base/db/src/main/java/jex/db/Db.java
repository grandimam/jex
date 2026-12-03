package jex.db;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.function.Function;

/**
 * Db: run SQL, get records back.
 *
 *   var db = Db.connect("jdbc:postgresql://localhost:5432/shop", "user", "secret");
 *
 *   List<Order>     open  = db.all(Order.class, "select * from orders where status = ?", "open");
 *   Optional<Order> order = db.one(Order.class, "select * from orders where id = ?", 42);
 *   long id               = db.insert("insert into orders (sku, qty) values (?, ?)", "A-12", 2);
 *   int changed           = db.exec("update orders set status = ? where id = ?", "paid", id);
 *
 *   db.tx(tx -> {            // all or nothing: use tx (not db) inside
 *       tx.exec(...);
 *       tx.exec(...);
 *       return null;
 *   });
 *
 * Rows become records by column name: a column order_id (or orderId) fills the component orderId.
 * Always pass values with ?. Never glue values into the SQL string: that's how SQL injection happens.
 *
 * You need the JDBC driver for your database in pom.xml (see README.md next to this file).
 */
public final class Db {

    private final Pool pool;
    private final Connection tx; // set inside tx(...): every query then uses this one connection

    private Db(Pool pool, Connection tx) {
        this.pool = pool;
        this.tx = tx;
    }

    /** Connects with a JDBC URL, like "jdbc:postgresql://localhost:5432/shop". */
    public static Db connect(String url) {
        return connect(url, null, null);
    }

    public static Db connect(String url, String user, String password) {
        if (url == null || url.isBlank()) {
            throw new DbException("No database URL given. Is the environment variable set (e.g. DB_URL)?", null, null);
        }
        return new Db(new Pool(() -> DriverManager.getConnection(url, user, password), 10), null);
    }

    /** Uses a DataSource you already have, such as a HikariCP pool. */
    public static Db of(DataSource dataSource) {
        return new Db(new Pool(dataSource::getConnection, 0), null);
    }

    /** Every row, each turned into the given type: a record, Map, or single value like Long or String. */
    public <T> List<T> all(Class<T> type, String sql, Object... params) {
        return run(sql, params, false, statement -> {
            try (var rows = statement.executeQuery()) {
                var mapper = Rows.mapper(type, rows.getMetaData());
                var out = new ArrayList<T>();
                while (rows.next()) out.add(mapper.map(rows));
                return out;
            }
        });
    }

    /** The first row, or empty if there are none. */
    public <T> Optional<T> one(Class<T> type, String sql, Object... params) {
        return run(sql, params, false, statement -> {
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) return Optional.empty();
                return Optional.ofNullable(Rows.mapper(type, rows.getMetaData()).map(rows));
            }
        });
    }

    /** Every row as a map of column name (lowercase) to value. */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> rows(String sql, Object... params) {
        return (List<Map<String, Object>>) (List<?>) all(Map.class, sql, params);
    }

    /** Runs insert, update, delete or DDL. Returns how many rows changed. */
    public int exec(String sql, Object... params) {
        return run(sql, params, false, PreparedStatement::executeUpdate);
    }

    /** Runs an insert and returns the id the database generated for the new row. */
    public long insert(String sql, Object... params) {
        return run(sql, params, true, statement -> {
            statement.executeUpdate();
            try (var keys = statement.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("The insert produced no generated id. Use exec() for tables without one.");
                }
                return keys.getLong(1);
            }
        });
    }

    /**
     * Runs work in a transaction: if it finishes, everything is saved; if it throws, nothing is.
     * Use the Db passed to work (not the outer one) for queries that belong to the transaction.
     */
    public <T> T tx(Function<Db, T> work) {
        if (tx != null) return work.apply(this); // already in a transaction: join it

        var connection = pool.borrow();
        try {
            connection.setAutoCommit(false);
            var result = work.apply(new Db(pool, connection));
            connection.commit();
            return result;
        } catch (SQLException e) {
            rollback(connection);
            throw new DbException("Transaction failed: " + e.getMessage(), null, e);
        } catch (RuntimeException | Error e) {
            rollback(connection);
            throw e;
        } finally {
            pool.giveBackAfterTx(connection);
        }
    }

    /** Closes the idle connections this Db is holding. */
    public void close() {
        pool.closeIdle();
    }

    // ------------------------------------------------------------------------------------------

    private interface Work<R> {
        R run(PreparedStatement statement) throws SQLException;
    }

    private <R> R run(String sql, Object[] params, boolean wantKeys, Work<R> work) {
        // db.exec("... = ?", null) passes a null array, not a null value. Treat it as one null value.
        var values = params == null ? new Object[] {null} : params;
        var connection = tx != null ? tx : pool.borrow();
        try (var statement = wantKeys
                ? connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)
                : connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, toSql(values[i]));
            }
            return work.run(statement);
        } catch (SQLException e) {
            throw new DbException(e.getMessage(), sql, e);
        } catch (DbException e) {
            throw e.sql() != null ? e : new DbException(e.getMessage(), sql, e.getCause());
        } finally {
            if (tx == null) pool.giveBack(connection);
        }
    }

    private static Object toSql(Object value) {
        return switch (value) {
            case Instant instant -> Timestamp.from(instant);
            case Enum<?> e -> e.name();
            case null, default -> value;
        };
    }

    private static void rollback(Connection connection) {
        try {
            connection.rollback();
        } catch (SQLException ignored) {
            // The original error matters more than this one.
        }
    }

    /** Keeps a few open connections around, so each query doesn't have to reconnect. */
    private static final class Pool {

        interface Opener {
            Connection open() throws SQLException;
        }

        private final Opener opener;
        private final boolean keepIdle;
        private final BlockingQueue<Connection> idle;

        Pool(Opener opener, int maxIdle) {
            this.opener = opener;
            this.keepIdle = maxIdle > 0;
            this.idle = new ArrayBlockingQueue<>(Math.max(1, maxIdle));
        }

        Connection borrow() {
            Connection connection;
            while ((connection = idle.poll()) != null) {
                if (usable(connection)) return connection;
                close(connection);
            }
            try {
                return opener.open();
            } catch (SQLException e) {
                throw new DbException(connectError(e), null, e);
            }
        }

        void giveBack(Connection connection) {
            if (keepIdle && idle.offer(connection)) return;
            close(connection);
        }

        void giveBackAfterTx(Connection connection) {
            try {
                connection.setAutoCommit(true);
                giveBack(connection);
            } catch (SQLException e) {
                close(connection);
            }
        }

        void closeIdle() {
            Connection connection;
            while ((connection = idle.poll()) != null) close(connection);
        }

        private static boolean usable(Connection connection) {
            try {
                return connection.isValid(1);
            } catch (SQLException e) {
                return false;
            }
        }

        private static void close(Connection connection) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // Already broken; nothing more to do.
            }
        }

        private static String connectError(SQLException e) {
            var message = "Could not connect to the database: " + e.getMessage();
            if (e.getMessage() != null && e.getMessage().startsWith("No suitable driver")) {
                message += "\n  The JDBC driver for this database isn't in pom.xml. See jex/db/README.md.";
            }
            return message;
        }
    }
}
