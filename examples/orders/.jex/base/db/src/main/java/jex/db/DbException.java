package jex.db;

/** A database error. When a query caused it, the message includes the SQL. */
public class DbException extends RuntimeException {

    private final String sql;

    public DbException(String message, String sql, Throwable cause) {
        super(sql == null ? message : message + "\n  sql: " + sql, cause);
        this.sql = sql;
    }

    /** The query that failed, or null if the error wasn't about a query. */
    public String sql() {
        return sql;
    }
}
