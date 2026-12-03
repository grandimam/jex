package jex.db;

import java.lang.reflect.Constructor;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Turns result rows into records, maps or single values. Db uses it; you don't need to call it. */
final class Rows {

    interface Mapper<T> {
        T map(ResultSet row) throws SQLException;
    }

    private Rows() {}

    @SuppressWarnings("unchecked")
    static <T> Mapper<T> mapper(Class<T> type, ResultSetMetaData meta) throws SQLException {
        var columns = new ArrayList<String>();
        for (int i = 1; i <= meta.getColumnCount(); i++) columns.add(meta.getColumnLabel(i).toLowerCase(Locale.ROOT));

        if (type.isRecord()) return recordMapper(type, columns);
        if (type == Map.class) {
            return row -> {
                var map = new LinkedHashMap<String, Object>();
                for (int i = 0; i < columns.size(); i++) map.put(columns.get(i), row.getObject(i + 1));
                return (T) map;
            };
        }
        // A single value, as in: select count(*) from orders
        return row -> (T) convert(row.getObject(1), type, columns.get(0));
    }

    private static <T> Mapper<T> recordMapper(Class<T> type, List<String> columns) {
        var components = type.getRecordComponents();
        var columnIndex = new int[components.length];
        var types = new Class<?>[components.length];
        for (int i = 0; i < components.length; i++) {
            var name = components[i].getName();
            columnIndex[i] = find(columns, name);
            if (columnIndex[i] < 0) {
                throw new DbException(type.getSimpleName() + "." + name
                        + " has no matching column. The query returned: " + String.join(", ", columns), null, null);
            }
            types[i] = components[i].getType();
        }

        Constructor<T> constructor;
        try {
            constructor = type.getDeclaredConstructor(types);
            constructor.setAccessible(true);
        } catch (NoSuchMethodException e) {
            throw new DbException("Can't find the constructor of " + type.getSimpleName(), null, e);
        }

        return row -> {
            var args = new Object[components.length];
            for (int i = 0; i < components.length; i++) {
                args[i] = convert(row.getObject(columnIndex[i] + 1), types[i], columns.get(columnIndex[i]));
            }
            try {
                return constructor.newInstance(args);
            } catch (ReflectiveOperationException e) {
                var cause = e.getCause() != null ? e.getCause() : e;
                throw new DbException("Can't create " + type.getSimpleName() + " from a row: " + cause.getMessage(), null, cause);
            }
        };
    }

    /** Column order_id, ORDER_ID or orderId all match the record component orderId. */
    private static int find(List<String> columns, String component) {
        var wanted = normalize(component);
        for (int i = 0; i < columns.size(); i++) {
            if (normalize(columns.get(i)).equals(wanted)) return i;
        }
        return -1;
    }

    private static String normalize(String name) {
        return name.replace("_", "").toLowerCase(Locale.ROOT);
    }

    static Object convert(Object value, Class<?> type, String column) {
        if (value == null) {
            if (type.isPrimitive()) {
                throw new DbException("Column " + column + " is NULL, but the field is a " + type.getName()
                        + ", which can't be null. Use " + boxed(type).getSimpleName() + " instead.", null, null);
            }
            return null;
        }
        var target = boxed(type);
        if (target.isInstance(value)) return value;

        if (value instanceof Number n) {
            if (target == Long.class) return n.longValue();
            if (target == Integer.class) return n.intValue();
            if (target == Double.class) return n.doubleValue();
            if (target == Float.class) return n.floatValue();
            if (target == Short.class) return n.shortValue();
            if (target == BigDecimal.class) return new BigDecimal(n.toString());
            if (target == BigInteger.class) return new BigDecimal(n.toString()).toBigInteger();
            if (target == Boolean.class) return n.intValue() != 0; // e.g. SQLite stores booleans as 0 or 1
        }
        if (target == String.class) return value.toString();
        if (target.isEnum() && value instanceof String s) return enumValue(target, s, column);
        if (target == UUID.class && value instanceof String s) return UUID.fromString(s);
        if (value instanceof java.sql.Timestamp t) {
            if (target == LocalDateTime.class) return t.toLocalDateTime();
            if (target == Instant.class) return t.toInstant();
            if (target == LocalDate.class) return t.toLocalDateTime().toLocalDate();
        }
        if (value instanceof java.sql.Date d && target == LocalDate.class) return d.toLocalDate();
        if (value instanceof java.sql.Time t && target == LocalTime.class) return t.toLocalTime();
        if (value instanceof OffsetDateTime t) {
            if (target == Instant.class) return t.toInstant();
            if (target == LocalDateTime.class) return t.toLocalDateTime();
        }
        throw new DbException("Can't put column " + column + " (a " + value.getClass().getSimpleName()
                + ") into a " + type.getSimpleName(), null, null);
    }

    private static Object enumValue(Class<?> type, String name, String column) {
        for (var constant : type.getEnumConstants()) {
            if (((Enum<?>) constant).name().equalsIgnoreCase(name)) return constant;
        }
        throw new DbException("Column " + column + " has \"" + name + "\", which isn't a " + type.getSimpleName(), null, null);
    }

    private static Class<?> boxed(Class<?> type) {
        if (type == int.class) return Integer.class;
        if (type == long.class) return Long.class;
        if (type == double.class) return Double.class;
        if (type == boolean.class) return Boolean.class;
        if (type == float.class) return Float.class;
        if (type == short.class) return Short.class;
        return type;
    }
}
