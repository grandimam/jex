package jex.agent;

import com.anthropic.core.JsonValue;
import com.anthropic.models.beta.messages.BetaContentBlockParam;
import com.anthropic.models.beta.messages.BetaTool;
import com.anthropic.models.beta.messages.BetaToolResultBlockParam;
import jex.json.Json;
import jex.json.JsonException;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * A Java function Claude can call: its name, a description, the shape of its input, and the code to run.
 * The input shape is a JSON schema built from a record's fields. Agent uses this; you call Agent.tool(...).
 */
final class Tool {

    private final String name;
    private final BetaTool definition;
    private final Function<Object, Object> run;

    private Tool(String name, BetaTool definition, Function<Object, Object> run) {
        this.name = name;
        this.definition = definition;
        this.run = run;
    }

    static <T> Tool of(String name, String description, Class<T> input, Function<T, Object> run) {
        if (!input.isRecord()) throw new IllegalArgumentException("A tool's input must be a record: " + input.getName());
        var schema = schema(input);
        @SuppressWarnings("unchecked")
        var properties = (Map<String, Object>) schema.get("properties");
        @SuppressWarnings("unchecked")
        var required = (List<String>) schema.get("required");
        // Turning the JSON Claude sent into the record also checks it: a bad input never reaches run.
        return new Tool(name, definition(name, description, properties, required), raw -> run.apply(Json.convert(raw, input)));
    }

    static Tool ofText(String name, String description, Function<String, Object> run) {
        var properties = Map.<String, Object>of("input", Map.of("type", "string"));
        return new Tool(name, definition(name, description, properties, List.of("input")),
                raw -> run.apply(Json.convert(((Map<?, ?>) raw).get("input"), String.class)));
    }

    String name() {
        return name;
    }

    BetaTool definition() {
        return definition;
    }

    /** Runs the tool and wraps the outcome as a tool_result for Claude: the value, or the error. */
    BetaContentBlockParam call(String id, Object input) {
        try {
            var result = run.apply(input);
            var text = result instanceof String s ? s : Json.write(result);
            return result(id, text);
        } catch (JsonException e) {
            return error(id, "Invalid input: " + e.getMessage());
        } catch (RuntimeException e) {
            return error(id, e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
        }
    }

    static BetaContentBlockParam error(String id, String message) {
        return BetaContentBlockParam.ofToolResult(BetaToolResultBlockParam.builder()
                .toolUseId(id).content(message).isError(true).build());
    }

    private static BetaContentBlockParam result(String id, String text) {
        return BetaContentBlockParam.ofToolResult(BetaToolResultBlockParam.builder()
                .toolUseId(id).content(text).build());
    }

    private static BetaTool definition(String name, String description, Map<String, Object> properties, List<String> required) {
        if (!name.matches("[a-zA-Z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("Tool names use letters, digits, _ and -, up to 64 characters: " + name);
        }
        var props = BetaTool.InputSchema.Properties.builder();
        properties.forEach((key, value) -> props.putAdditionalProperty(key, JsonValue.from(value)));
        return BetaTool.builder()
                .name(name)
                .description(description)
                .inputSchema(BetaTool.InputSchema.builder().properties(props.build()).required(required).build())
                .build();
    }

    // ---- JSON schema from Java types

    /** The JSON schema for a type, as plain maps and lists. Records become objects; Optional fields aren't required. */
    static Map<String, Object> schema(Type type) {
        if (type instanceof ParameterizedType generic) {
            var raw = (Class<?>) generic.getRawType();
            var args = generic.getActualTypeArguments();
            if (raw == Optional.class) return schema(args[0]);
            if (Collection.class.isAssignableFrom(raw)) return Map.of("type", "array", "items", schema(args[0]));
            if (Map.class.isAssignableFrom(raw)) return Map.of("type", "object");
            return schema(raw);
        }
        if (!(type instanceof Class<?> c)) return Map.of();

        if (c == String.class || c == char.class || c == Character.class || c == UUID.class
                || TemporalAccessor.class.isAssignableFrom(c)) return Map.of("type", "string");
        if (c == int.class || c == long.class || c == short.class || c == byte.class || c == Integer.class
                || c == Long.class || c == Short.class || c == Byte.class || c == BigInteger.class) return Map.of("type", "integer");
        if (c == double.class || c == float.class || c == Double.class || c == Float.class
                || c == BigDecimal.class || c == Number.class) return Map.of("type", "number");
        if (c == boolean.class || c == Boolean.class) return Map.of("type", "boolean");
        if (c.isEnum()) {
            var names = Arrays.stream(c.getEnumConstants()).map(e -> ((Enum<?>) e).name()).toList();
            return Map.of("type", "string", "enum", names);
        }
        if (c.isArray()) return Map.of("type", "array", "items", schema(c.getComponentType()));
        if (Collection.class.isAssignableFrom(c)) return Map.of("type", "array");
        if (Map.class.isAssignableFrom(c)) return Map.of("type", "object");
        if (c.isRecord()) {
            var properties = new LinkedHashMap<String, Object>();
            var required = new ArrayList<String>();
            for (var component : c.getRecordComponents()) {
                properties.put(component.getName(), schema(component.getGenericType()));
                if (component.getType() != Optional.class) required.add(component.getName());
            }
            return Map.of("type", "object", "properties", properties, "required", required);
        }
        return Map.of();
    }
}
