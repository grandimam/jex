package jex.json;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Json: turn JSON text into Java values, and back.
 *
 *   Object data     = Json.parse("{\"name\": \"Ada\"}");  // Map, List, String, Long, Double, Boolean or null
 *   User user       = Json.read(text, User.class);         // straight into a record
 *   List<User> list = Json.readList(text, User.class);
 *   String text     = Json.write(user);                    // records, maps, lists, strings, numbers...
 *
 * Records are matched by component name: record User(String name, int age) reads {"name": ..., "age": ...}.
 * Unknown keys are ignored. A missing key becomes null (or Optional.empty()). A missing int, long,
 * double or boolean is an error, because Java has no "null int".
 *
 * Errors say exactly where the problem is: "$.items[2].qty: expected a number, got "two"".
 *
 * No annotations, no configuration. This file is all there is.
 */
public final class Json {

    private Json() {}

    // ------------------------------------------------------------------------------------------
    // Reading
    // ------------------------------------------------------------------------------------------

    /** Parses JSON text into plain Java values: Map, List, String, Long, Double, Boolean or null. */
    public static Object parse(String text) {
        if (text == null) throw new JsonException("Can't parse null as JSON");
        var parser = new Parser(text);
        parser.skipSpace();
        var value = parser.value();
        parser.skipSpace();
        if (!parser.atEnd()) throw parser.error("unexpected text after the JSON value");
        return value;
    }

    /** Parses JSON text straight into a type, usually a record. */
    public static <T> T read(String text, Class<T> type) {
        return convert(parse(text), type);
    }

    /** Parses a JSON array into a list of the given type. */
    public static <T> List<T> readList(String text, Class<T> itemType) {
        var value = parse(text);
        if (!(value instanceof List<?> items)) throw mismatch("$", "an array", value);
        var out = new ArrayList<T>(items.size());
        for (int i = 0; i < items.size(); i++) {
            out.add(cast(to(items.get(i), itemType, "$[" + i + "]")));
        }
        return out;
    }

    /** Converts already-parsed JSON (maps, lists...) into a type, usually a record. */
    public static <T> T convert(Object value, Class<T> type) {
        return cast(to(value, type, "$"));
    }

    /** Like convert, for generic types such as List<Order> taken from a method or record component. */
    public static Object convert(Object value, Type type) {
        return to(value, type, "$");
    }

    @SuppressWarnings("unchecked")
    private static <T> T cast(Object value) {
        return (T) value;
    }

    private static Object to(Object value, Type type, String path) {
        if (type instanceof ParameterizedType generic) return toGeneric(value, generic, path);
        if (type instanceof WildcardType wildcard) return to(value, wildcard.getUpperBounds()[0], path);
        if (!(type instanceof Class<?> target)) {
            throw new JsonException(path + ": can't read into " + type.getTypeName());
        }

        if (target.isPrimitive()) {
            if (value == null) throw new JsonException(path + ": missing, expected " + target.getName());
            target = boxed(target);
        }
        if (value == null) return target == Optional.class ? Optional.empty() : null;

        if (target == Object.class) return value;
        if (target == String.class) return expect(value, String.class, "a string", path);
        if (target == Boolean.class) return expect(value, Boolean.class, "true or false", path);
        if (target == Character.class) return toChar(expect(value, String.class, "a string", path), path);
        if (Number.class.isAssignableFrom(target)) {
            return toNumber(expect(value, Number.class, "a number", path), target, path);
        }
        if (target.isEnum()) return toEnum(expect(value, String.class, "a string", path), target, path);
        if (target.isRecord()) return toRecord(expect(value, Map.class, "an object", path), target, path);
        if (target.isArray()) {
            return toArray(expect(value, List.class, "an array", path), target.getComponentType(), path);
        }
        if (target == List.class || target == Collection.class || target == Iterable.class) {
            return toList(value, Object.class, path);
        }
        if (target == Set.class) return toSet(value, Object.class, path);
        if (target == Map.class) return toMap(value, Object.class, path);
        if (target == Optional.class) return Optional.of(value);
        if (target == UUID.class || TemporalAccessor.class.isAssignableFrom(target)) {
            return toTime(expect(value, String.class, "a string", path), target, path);
        }
        throw new JsonException(path + ": can't read into " + target.getSimpleName()
                + ". Use a record, List, Map, String, number, boolean or enum.");
    }

    private static Object toGeneric(Object value, ParameterizedType generic, String path) {
        var raw = (Class<?>) generic.getRawType();
        var args = generic.getActualTypeArguments();
        if (raw == Optional.class) return value == null ? Optional.empty() : Optional.of(to(value, args[0], path));
        if (value == null) return null;
        if (raw == List.class || raw == Collection.class || raw == Iterable.class) return toList(value, args[0], path);
        if (raw == Set.class) return toSet(value, args[0], path);
        if (raw == Map.class) return toMap(value, args[1], path);
        return to(value, raw, path);
    }

    private static List<Object> toList(Object value, Type itemType, String path) {
        List<?> items = expect(value, List.class, "an array", path);
        var out = new ArrayList<Object>(items.size());
        for (int i = 0; i < items.size(); i++) {
            out.add(to(items.get(i), itemType, path + "[" + i + "]"));
        }
        return out;
    }

    private static Set<Object> toSet(Object value, Type itemType, String path) {
        return new LinkedHashSet<>(toList(value, itemType, path));
    }

    private static Map<String, Object> toMap(Object value, Type valueType, String path) {
        Map<?, ?> map = expect(value, Map.class, "an object", path);
        var out = new LinkedHashMap<String, Object>();
        map.forEach((key, item) -> out.put((String) key, to(item, valueType, path + "." + key)));
        return out;
    }

    private static Object toArray(List<?> items, Class<?> itemType, String path) {
        var array = Array.newInstance(itemType, items.size());
        for (int i = 0; i < items.size(); i++) {
            Array.set(array, i, to(items.get(i), itemType, path + "[" + i + "]"));
        }
        return array;
    }

    private static Object toRecord(Map<?, ?> fields, Class<?> type, String path) {
        var components = type.getRecordComponents();
        var types = new Class<?>[components.length];
        var args = new Object[components.length];
        for (int i = 0; i < components.length; i++) {
            var component = components[i];
            types[i] = component.getType();
            args[i] = to(fields.get(component.getName()), component.getGenericType(), path + "." + component.getName());
        }
        try {
            Constructor<?> constructor = type.getDeclaredConstructor(types);
            constructor.setAccessible(true);
            return constructor.newInstance(args);
        } catch (InvocationTargetException e) {
            // The record's own constructor rejected the values, e.g. a check in a compact constructor.
            var cause = e.getCause();
            throw new JsonException(path + ": " + cause.getMessage(), cause);
        } catch (ReflectiveOperationException e) {
            throw new JsonException(path + ": can't create " + type.getSimpleName() + ": " + e.getMessage(), e);
        }
    }

    private static Object toNumber(Number n, Class<?> target, String path) {
        if (target == Number.class) return n;
        if (target == Double.class) return n.doubleValue();
        if (target == Float.class) return n.floatValue();
        if (target == BigDecimal.class) return n instanceof BigDecimal d ? d : new BigDecimal(n.toString());

        // Whole numbers from here on.
        if (!isWhole(n)) throw mismatch(path, "a whole number", n);
        if (target == BigInteger.class) return new BigDecimal(n.toString()).toBigInteger();
        long v = n.longValue();
        if (target == Long.class) return v;
        if (target == Integer.class && v == (int) v) return (int) v;
        if (target == Short.class && v == (short) v) return (short) v;
        if (target == Byte.class && v == (byte) v) return (byte) v;
        throw new JsonException(path + ": " + n + " doesn't fit in " + target.getSimpleName());
    }

    private static boolean isWhole(Number n) {
        if (n instanceof Long || n instanceof Integer || n instanceof Short || n instanceof Byte || n instanceof BigInteger) {
            return true;
        }
        if (n instanceof BigDecimal d) return d.stripTrailingZeros().scale() <= 0;
        double d = n.doubleValue();
        return d == Math.rint(d) && !Double.isInfinite(d);
    }

    private static Object toEnum(String name, Class<?> type, String path) {
        var constants = type.getEnumConstants();
        for (var constant : constants) {
            if (((Enum<?>) constant).name().equals(name)) return constant;
        }
        for (var constant : constants) {
            if (((Enum<?>) constant).name().equalsIgnoreCase(name)) return constant;
        }
        var names = Arrays.stream(constants).map(c -> ((Enum<?>) c).name()).toList();
        throw new JsonException(path + ": \"" + name + "\" is not one of " + names);
    }

    private static Object toChar(String text, String path) {
        if (text.length() != 1) throw mismatch(path, "a single character", text);
        return text.charAt(0);
    }

    private static Object toTime(String text, Class<?> type, String path) {
        try {
            if (type == UUID.class) return UUID.fromString(text);
            if (type == LocalDate.class) return LocalDate.parse(text);
            if (type == LocalDateTime.class) return LocalDateTime.parse(text);
            if (type == LocalTime.class) return LocalTime.parse(text);
            if (type == Instant.class) return Instant.parse(text);
            if (type == OffsetDateTime.class) return OffsetDateTime.parse(text);
        } catch (RuntimeException e) {
            throw new JsonException(path + ": \"" + text + "\" is not a valid " + type.getSimpleName(), e);
        }
        throw new JsonException(path + ": can't read into " + type.getSimpleName());
    }

    private static Class<?> boxed(Class<?> type) {
        if (type == int.class) return Integer.class;
        if (type == long.class) return Long.class;
        if (type == double.class) return Double.class;
        if (type == boolean.class) return Boolean.class;
        if (type == float.class) return Float.class;
        if (type == short.class) return Short.class;
        if (type == byte.class) return Byte.class;
        if (type == char.class) return Character.class;
        return type;
    }

    private static <T> T expect(Object value, Class<T> type, String what, String path) {
        if (!type.isInstance(value)) throw mismatch(path, what, value);
        return type.cast(value);
    }

    private static JsonException mismatch(String path, String expected, Object actual) {
        return new JsonException(path + ": expected " + expected + ", got " + describe(actual));
    }

    private static String describe(Object value) {
        return switch (value) {
            case null -> "null";
            case String s -> "\"" + (s.length() > 40 ? s.substring(0, 40) + "..." : s) + "\"";
            case Map<?, ?> map -> "an object";
            case List<?> list -> "an array";
            default -> String.valueOf(value);
        };
    }

    // ------------------------------------------------------------------------------------------
    // Writing
    // ------------------------------------------------------------------------------------------

    /** Turns a value into JSON text: records, maps, lists, arrays, strings, numbers, booleans, enums, null. */
    public static String write(Object value) {
        var out = new StringBuilder();
        write(value, out);
        return out.toString();
    }

    private static void write(Object value, StringBuilder out) {
        switch (value) {
            case null -> out.append("null");
            case String s -> quote(s, out);
            case Character c -> quote(c.toString(), out);
            case Boolean b -> out.append(b);
            case BigDecimal d -> out.append(d.toPlainString());
            case Double d when d.isNaN() || d.isInfinite() -> throw new JsonException("JSON has no way to write " + d);
            case Float f when f.isNaN() || f.isInfinite() -> throw new JsonException("JSON has no way to write " + f);
            case Number n -> out.append(n);
            case Enum<?> e -> quote(e.name(), out);
            case Optional<?> o -> write(o.orElse(null), out);
            case UUID u -> quote(u.toString(), out);
            case TemporalAccessor t -> quote(t.toString(), out);
            case Map<?, ?> map -> writeObject(map, out);
            case Iterable<?> items -> writeArray(items, out);
            case Record record -> writeRecord(record, out);
            default -> {
                if (!value.getClass().isArray()) {
                    throw new JsonException("Json.write can't write a " + value.getClass().getName()
                            + ". Use a record, Map, List, String, number, boolean or enum.");
                }
                var items = new ArrayList<Object>();
                for (int i = 0; i < Array.getLength(value); i++) items.add(Array.get(value, i));
                writeArray(items, out);
            }
        }
    }

    private static void writeObject(Map<?, ?> map, StringBuilder out) {
        out.append('{');
        var first = true;
        for (var entry : map.entrySet()) {
            if (!first) out.append(',');
            first = false;
            quote(String.valueOf(entry.getKey()), out);
            out.append(':');
            write(entry.getValue(), out);
        }
        out.append('}');
    }

    private static void writeArray(Iterable<?> items, StringBuilder out) {
        out.append('[');
        var first = true;
        for (var item : items) {
            if (!first) out.append(',');
            first = false;
            write(item, out);
        }
        out.append(']');
    }

    private static void writeRecord(Record record, StringBuilder out) {
        var fields = new LinkedHashMap<String, Object>();
        for (var component : record.getClass().getRecordComponents()) {
            try {
                var accessor = component.getAccessor();
                accessor.setAccessible(true);
                fields.put(component.getName(), accessor.invoke(record));
            } catch (ReflectiveOperationException e) {
                throw new JsonException("Can't read " + record.getClass().getSimpleName() + "." + component.getName(), e);
            }
        }
        writeObject(fields, out);
    }

    private static void quote(String s, StringBuilder out) {
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                default -> {
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        out.append('"');
    }

    // ------------------------------------------------------------------------------------------
    // The parser: reads one JSON value, character by character.
    // ------------------------------------------------------------------------------------------

    private static final class Parser {
        private final String text;
        private int pos;

        Parser(String text) {
            this.text = text;
        }

        boolean atEnd() {
            return pos >= text.length();
        }

        void skipSpace() {
            while (!atEnd() && Character.isWhitespace(text.charAt(pos))) pos++;
        }

        Object value() {
            if (atEnd()) throw error("unexpected end of input");
            char c = text.charAt(pos);
            if (c == '{') return object();
            if (c == '[') return array();
            if (c == '"') return string();
            if (c == '-' || (c >= '0' && c <= '9')) return number();
            if (text.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
            if (text.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
            if (text.startsWith("null", pos)) { pos += 4; return null; }
            throw error("unexpected character '" + c + "'");
        }

        private Map<String, Object> object() {
            var map = new LinkedHashMap<String, Object>();
            pos++; // {
            skipSpace();
            if (peek('}')) { pos++; return map; }
            while (true) {
                skipSpace();
                if (!peek('"')) throw error("expected a key in double quotes");
                var key = string();
                skipSpace();
                expect(':');
                skipSpace();
                map.put(key, value());
                skipSpace();
                if (peek(',')) { pos++; continue; }
                if (peek('}')) { pos++; return map; }
                throw error("expected ',' or '}'");
            }
        }

        private List<Object> array() {
            var list = new ArrayList<Object>();
            pos++; // [
            skipSpace();
            if (peek(']')) { pos++; return list; }
            while (true) {
                skipSpace();
                list.add(value());
                skipSpace();
                if (peek(',')) { pos++; continue; }
                if (peek(']')) { pos++; return list; }
                throw error("expected ',' or ']'");
            }
        }

        private String string() {
            pos++; // opening quote
            var out = new StringBuilder();
            while (true) {
                if (atEnd()) throw error("unterminated string");
                char c = text.charAt(pos++);
                if (c == '"') return out.toString();
                if (c != '\\') { out.append(c); continue; }
                if (atEnd()) throw error("unterminated string");
                char escaped = text.charAt(pos++);
                switch (escaped) {
                    case '"', '\\', '/' -> out.append(escaped);
                    case 'n' -> out.append('\n');
                    case 'r' -> out.append('\r');
                    case 't' -> out.append('\t');
                    case 'b' -> out.append('\b');
                    case 'f' -> out.append('\f');
                    case 'u' -> {
                        if (pos + 4 > text.length()) throw error("bad \\u escape");
                        try {
                            out.append((char) Integer.parseInt(text.substring(pos, pos + 4), 16));
                        } catch (NumberFormatException e) {
                            throw error("bad \\u escape");
                        }
                        pos += 4;
                    }
                    default -> throw error("unknown escape \\" + escaped);
                }
            }
        }

        private Object number() {
            int start = pos;
            if (peek('-')) pos++;
            digits();
            var decimal = false;
            if (peek('.')) {
                decimal = true;
                pos++;
                digits();
            }
            if (peek('e') || peek('E')) {
                decimal = true;
                pos++;
                if (peek('+') || peek('-')) pos++;
                digits();
            }
            var number = text.substring(start, pos);
            if (decimal) return Double.parseDouble(number);
            try {
                return Long.parseLong(number);
            } catch (NumberFormatException tooBig) {
                return new BigDecimal(number);
            }
        }

        private void digits() {
            int start = pos;
            while (!atEnd() && text.charAt(pos) >= '0' && text.charAt(pos) <= '9') pos++;
            if (pos == start) throw error("expected a digit");
        }

        private boolean peek(char c) {
            return !atEnd() && text.charAt(pos) == c;
        }

        private void expect(char c) {
            if (!peek(c)) throw error("expected '" + c + "'");
            pos++;
        }

        JsonException error(String message) {
            int line = 1;
            int column = 1;
            for (int i = 0; i < Math.min(pos, text.length()); i++) {
                if (text.charAt(i) == '\n') {
                    line++;
                    column = 1;
                } else {
                    column++;
                }
            }
            return new JsonException("Invalid JSON at line " + line + ", column " + column + ": " + message);
        }
    }
}
