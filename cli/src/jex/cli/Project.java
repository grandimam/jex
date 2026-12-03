package jex.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A jex project: a folder with jex.toml in it.
 *
 * jex.lock records which blocks were added and which files each one wrote.
 * .jex/base/ keeps untouched copies of those files, so `jex update` can tell your edits
 * apart from upstream changes and merge the two.
 */
final class Project {

    /** A block this project has added. */
    record Installed(String version, List<String> files) {}

    final Path root;

    private Project(Path root) {
        this.root = root;
    }

    static Project find(Path from) {
        for (var dir = from; dir != null; dir = dir.getParent()) {
            if (Files.exists(dir.resolve("jex.toml"))) return new Project(dir);
        }
        throw new JexException("This isn't a jex project: there's no jex.toml here or in any folder above.\n"
                + "  Create one with: jex new <name>");
    }

    Path path(String target) {
        return root.resolve(target);
    }

    Path base(String block, String target) {
        return root.resolve(".jex/base").resolve(block).resolve(target);
    }

    Path pom() {
        return root.resolve("pom.xml");
    }

    Map<String, Installed> installed() throws IOException {
        var lock = root.resolve("jex.lock");
        var out = new TreeMap<String, Installed>();
        if (!Files.exists(lock)) return out;
        if (Toml.parse(Files.readString(lock)).get("blocks") instanceof Map<?, ?> blocks) {
            blocks.forEach((name, entry) -> {
                var fields = (Map<?, ?>) entry;
                out.put((String) name, new Installed((String) fields.get("version"), Registry.list(fields.get("files"))));
            });
        }
        return out;
    }

    void saveLock(Map<String, Installed> blocks) throws IOException {
        var out = new StringBuilder("""
                # Written by jex: the blocks this project added, and the files each one put here.
                # Untouched copies of those files live in .jex/base/, so `jex update` can merge
                # upstream changes with your edits. Commit both.
                """);
        for (var entry : new TreeMap<>(blocks).entrySet()) {
            out.append("\n[blocks.").append(entry.getKey()).append("]\n");
            out.append("version = ").append(Toml.quote(entry.getValue().version())).append('\n');
            out.append("files = [\n");
            for (var file : entry.getValue().files()) out.append("  ").append(Toml.quote(file)).append(",\n");
            out.append("]\n");
        }
        Files.writeString(root.resolve("jex.lock"), out);
    }

    static void copy(Path source, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
    }

    /** True if both files exist and have the same content. */
    static boolean same(Path a, Path b) throws IOException {
        return Files.exists(a) && Files.exists(b) && Files.mismatch(a, b) == -1;
    }
}
