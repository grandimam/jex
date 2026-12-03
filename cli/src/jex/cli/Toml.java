package jex.cli;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the small part of TOML that jex's own files use:
 *   # comments, [tables] and [dotted.tables], key = "string", key = ["a", "b"], key = true, key = 42
 */
final class Toml {

    private final String text;
    private int pos;

    private Toml(String text) {
        this.text = text;
    }

    static Map<String, Object> parse(String text) {
        return new Toml(text).document();
    }

    static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    private Map<String, Object> document() {
        Map<String, Object> root = new LinkedHashMap<>();
        Map<String, Object> table = root;
        while (true) {
            skip(true);
            if (atEnd()) return root;
            if (text.charAt(pos) == '[') {
                pos++;
                table = root;
                for (var part : until(']').split("\\.")) table = child(table, part.strip());
                pos++; // ]
            } else {
                var key = until('=').strip();
                if (key.isEmpty()) throw error("missing key before '='");
                pos++; // =
                skip(false);
                table.put(key, value());
            }
            endOfLine();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> child(Map<String, Object> table, String name) {
        var existing = table.computeIfAbsent(name, k -> new LinkedHashMap<String, Object>());
        if (!(existing instanceof Map)) throw error("'" + name + "' is both a value and a table");
        return (Map<String, Object>) existing;
    }

    private Object value() {
        if (atEnd()) throw error("missing value");
        char c = text.charAt(pos);
        if (c == '"') return string();
        if (c == '[') return array();
        if (text.startsWith("true", pos)) { pos += 4; return true; }
        if (text.startsWith("false", pos)) { pos += 5; return false; }
        int start = pos;
        while (!atEnd() && (Character.isDigit(text.charAt(pos)) || text.charAt(pos) == '-')) pos++;
        if (pos == start) throw error("expected a value");
        return Long.parseLong(text.substring(start, pos));
    }

    private List<Object> array() {
        var items = new ArrayList<Object>();
        pos++; // [
        while (true) {
            skip(true);
            if (atEnd()) throw error("unclosed [");
            if (text.charAt(pos) == ']') { pos++; return items; }
            items.add(value());
            skip(true);
            if (!atEnd() && text.charAt(pos) == ',') { pos++; continue; }
            if (!atEnd() && text.charAt(pos) == ']') { pos++; return items; }
            throw error("expected ',' or ']'");
        }
    }

    private String string() {
        pos++; // opening quote
        var out = new StringBuilder();
        while (true) {
            if (atEnd() || text.charAt(pos) == '\n') throw error("unterminated string");
            char c = text.charAt(pos++);
            if (c == '"') return out.toString();
            if (c != '\\') { out.append(c); continue; }
            char escaped = text.charAt(pos++);
            out.append(switch (escaped) {
                case 'n' -> '\n';
                case 't' -> '\t';
                default -> escaped;
            });
        }
    }

    /** Skips spaces and tabs; with newlines=true also skips line breaks and comments. */
    private void skip(boolean newlines) {
        while (!atEnd()) {
            char c = text.charAt(pos);
            if (c == ' ' || c == '\t') pos++;
            else if (newlines && (c == '\n' || c == '\r')) pos++;
            else if (newlines && c == '#') skipComment();
            else return;
        }
    }

    private void skipComment() {
        while (!atEnd() && text.charAt(pos) != '\n') pos++;
    }

    private void endOfLine() {
        skip(false);
        if (!atEnd() && text.charAt(pos) == '#') skipComment();
        if (!atEnd() && text.charAt(pos) != '\n' && text.charAt(pos) != '\r') throw error("unexpected text");
    }

    private String until(char end) {
        int start = pos;
        while (!atEnd() && text.charAt(pos) != end) {
            if (text.charAt(pos) == '\n') throw error("expected '" + end + "'");
            pos++;
        }
        if (atEnd()) throw error("expected '" + end + "'");
        return text.substring(start, pos);
    }

    private boolean atEnd() {
        return pos >= text.length();
    }

    private JexException error(String message) {
        int line = 1;
        for (int i = 0; i < Math.min(pos, text.length()); i++) if (text.charAt(i) == '\n') line++;
        return new JexException("Invalid TOML at line " + line + ": " + message);
    }
}
