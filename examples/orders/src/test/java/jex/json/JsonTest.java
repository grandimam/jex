package jex.json;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JsonTest {

    enum Status { OPEN, PAID }

    record Item(String sku, int qty) {}

    record Order(long id, List<Item> items, BigDecimal total, Status status, Optional<String> note, LocalDate placed) {}

    record Positive(int n) {
        Positive {
            if (n <= 0) throw new IllegalArgumentException("n must be positive");
        }
    }

    @Test
    void parsesPlainValues() {
        assertEquals(
                Map.of("a", 1L, "b", List.of(true, false), "c", "x"),
                Json.parse("{\"a\": 1, \"b\": [true, false], \"c\": \"x\"}"));
        assertNull(Json.parse("null"));
        assertEquals(2.5, Json.parse("2.5"));
        assertEquals("line\nbreak \u00e9", Json.parse("\"line\\nbreak \\u00e9\""));
    }

    @Test
    void writesPlainValues() {
        var map = new LinkedHashMap<String, Object>();
        map.put("name", "Ada \"the\" first");
        map.put("tags", List.of("a", "b"));
        map.put("none", null);
        assertEquals("{\"name\":\"Ada \\\"the\\\" first\",\"tags\":[\"a\",\"b\"],\"none\":null}", Json.write(map));
    }

    @Test
    void readsAndWritesRecords() {
        var text = """
                {"id": 7, "items": [{"sku": "A-12", "qty": 2}], "total": 49.98,
                 "status": "paid", "placed": "2026-12-03", "extra": "ignored"}
                """;
        var order = Json.read(text, Order.class);

        var expected = new Order(7, List.of(new Item("A-12", 2)), new BigDecimal("49.98"),
                Status.PAID, Optional.empty(), LocalDate.of(2026, 12, 3));
        assertEquals(expected, order);
        assertEquals(
                "{\"id\":7,\"items\":[{\"sku\":\"A-12\",\"qty\":2}],\"total\":49.98,"
                        + "\"status\":\"PAID\",\"note\":null,\"placed\":\"2026-12-03\"}",
                Json.write(order));
    }

    @Test
    void readsLists() {
        assertEquals(
                List.of(new Item("A", 1), new Item("B", 2)),
                Json.readList("[{\"sku\": \"A\", \"qty\": 1}, {\"sku\": \"B\", \"qty\": 2}]", Item.class));
    }

    @Test
    void saysWhatIsWrongAndWhere() {
        var missing = assertThrows(JsonException.class, () -> Json.read("{\"sku\": \"A\"}", Item.class));
        assertEquals("$.qty: missing, expected int", missing.getMessage());

        var wrongType = assertThrows(JsonException.class,
                () -> Json.read("{\"sku\": \"A\", \"qty\": \"two\"}", Item.class));
        assertEquals("$.qty: expected a number, got \"two\"", wrongType.getMessage());

        var notWhole = assertThrows(JsonException.class,
                () -> Json.read("{\"sku\": \"A\", \"qty\": 2.5}", Item.class));
        assertEquals("$.qty: expected a whole number, got 2.5", notWhole.getMessage());

        var badEnum = assertThrows(JsonException.class, () -> Json.read(
                "{\"id\": 1, \"items\": [], \"total\": 1, \"status\": \"lost\", \"placed\": \"2026-01-01\"}",
                Order.class));
        assertEquals("$.status: \"lost\" is not one of [OPEN, PAID]", badEnum.getMessage());

        var nested = assertThrows(JsonException.class, () -> Json.read(
                "{\"id\": 1, \"items\": [{\"sku\": \"A\", \"qty\": 1}, {\"sku\": \"B\"}]}", Order.class));
        assertEquals("$.items[1].qty: missing, expected int", nested.getMessage());

        var invalid = assertThrows(JsonException.class, () -> Json.parse("{\n  \"a\": 1,\n  \"b\" 2\n}"));
        assertEquals("Invalid JSON at line 3, column 7: expected ':'", invalid.getMessage());
    }

    @Test
    void recordChecksBecomeJsonErrors() {
        var e = assertThrows(JsonException.class, () -> Json.read("{\"n\": 0}", Positive.class));
        assertEquals("$: n must be positive", e.getMessage());
    }
}
