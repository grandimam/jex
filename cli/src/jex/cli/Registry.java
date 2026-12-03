package jex.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The folder of blocks jex can add. */
final class Registry {

    private final Path dir;

    Registry(Path dir) {
        this.dir = dir;
    }

    List<Block> all() throws IOException {
        if (!Files.isDirectory(dir)) throw new JexException("No block registry at " + dir);
        var blocks = new ArrayList<Block>();
        try (var entries = Files.list(dir)) {
            for (var path : entries.sorted().toList()) {
                if (Files.exists(path.resolve("block.toml"))) blocks.add(load(path));
            }
        }
        return blocks;
    }

    Block get(String name) throws IOException {
        var path = dir.resolve(name);
        if (!name.matches("[a-z0-9-]+") || !Files.exists(path.resolve("block.toml"))) {
            var names = all().stream().map(Block::name).toList();
            throw new JexException("There's no block called '" + name + "'. Blocks: " + String.join(", ", names));
        }
        return load(path);
    }

    /** The named blocks plus every block they require, required ones first. */
    List<Block> withRequirements(List<String> names) throws IOException {
        var ordered = new LinkedHashMap<String, Block>();
        for (var name : names) visit(name, ordered, new LinkedHashSet<>());
        return new ArrayList<>(ordered.values());
    }

    private void visit(String name, Map<String, Block> ordered, Set<String> path) throws IOException {
        if (ordered.containsKey(name)) return;
        if (!path.add(name)) throw new JexException("These blocks require each other in a loop: " + path);
        var block = get(name);
        for (var required : block.requires()) visit(required, ordered, path);
        path.remove(name);
        ordered.put(name, block);
    }

    private static Block load(Path dir) throws IOException {
        var toml = Toml.parse(Files.readString(dir.resolve("block.toml")));
        return new Block(
                text(toml, "name", dir),
                text(toml, "version", dir),
                text(toml, "purpose", dir),
                list(toml, "requires"),
                list(toml, "dependencies"),
                list(toml, "test-dependencies"),
                toml.getOrDefault("wire", "").toString(),
                dir);
    }

    private static String text(Map<String, Object> toml, String key, Path dir) {
        if (!(toml.get(key) instanceof String value)) {
            throw new JexException(dir.resolve("block.toml") + " needs " + key + " = \"...\"");
        }
        return value;
    }

    static List<String> list(Object value) {
        if (!(value instanceof List<?> items)) return List.of();
        return items.stream().map(Object::toString).toList();
    }

    private static List<String> list(Map<String, Object> toml, String key) {
        return list(toml.get(key));
    }
}
