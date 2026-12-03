package jex.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * A block in the registry: a folder with block.toml, README.md, main/ (code) and test/ (tests).
 *
 *   registry/http/main/jex/http/Router.java  ->  src/main/java/jex/http/Router.java
 *   registry/http/test/jex/http/RouterTest.java  ->  src/test/java/jex/http/RouterTest.java
 *   registry/http/README.md  ->  src/main/java/jex/http/README.md
 */
record Block(String name, String version, String purpose, List<String> requires,
             List<String> dependencies, List<String> testDependencies, String wire, Path dir) {

    /** A file the block puts into a project: where it comes from, and its path in the project. */
    record File(Path source, String target) {}

    List<File> files() throws IOException {
        var out = new ArrayList<File>();
        addTree(dir.resolve("main"), "src/main/java/", out);
        addTree(dir.resolve("test"), "src/test/java/", out);
        var readme = dir.resolve("README.md");
        if (Files.exists(readme)) out.add(new File(readme, "src/main/java/jex/" + name + "/README.md"));
        return out;
    }

    private static void addTree(Path root, String targetPrefix, List<File> out) throws IOException {
        if (!Files.isDirectory(root)) return;
        try (var paths = Files.walk(root)) {
            for (var path : paths.filter(Files::isRegularFile).sorted().toList()) {
                out.add(new File(path, targetPrefix + root.relativize(path).toString().replace('\\', '/')));
            }
        }
    }
}
