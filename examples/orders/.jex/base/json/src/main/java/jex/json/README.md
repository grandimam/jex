# json

Read and write JSON. Records are the main way to describe its shape.

```java
record Item(String sku, int qty) {}

Item item        = Json.read("{\"sku\": \"A-12\", \"qty\": 2}", Item.class);
List<Item> items = Json.readList(text, Item.class);
String text      = Json.write(item);           // {"sku":"A-12","qty":2}

Object data = Json.parse(text);                // Map, List, String, Long, Double, Boolean or null
```

## Rules

- Keys match record component names exactly. Unknown keys are ignored.
- A missing key becomes `null`, or `Optional.empty()` for `Optional` fields.
- A missing `int`, `long`, `double` or `boolean` is an error, because these can't be null. Use `Integer` and the other wrapper types if a field is optional.
- Enums are read by name. Case doesn't matter: `"paid"` reads as `PAID`.
- `LocalDate`, `Instant`, `UUID` and similar types are read and written as ISO strings.
- Checks in a record's compact constructor run while reading. If one fails, its message becomes the error message.

## Errors

`JsonException` messages say where the problem is:

```
$.items[1].qty: missing, expected int
$.status: "lost" is not one of [OPEN, PAID]
Invalid JSON at line 3, column 7: expected ':'
```

## Files

- `Json.java`: the parser, the writer and the record mapping, all in one file.
- `JsonException.java`: the error type.
