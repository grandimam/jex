package jex.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** jex new <name>: creates a project folder from templates/new. */
final class New {

    static int run(Path home, Path here, List<String> args) throws IOException {
        if (args.size() != 1) throw new JexException("Usage: jex new <name>");
        var name = args.get(0);
        if (!name.matches("[a-zA-Z][a-zA-Z0-9_-]*")) {
            throw new JexException("Use letters, digits, - and _ for the name, starting with a letter: '" + name + "'");
        }
        var dir = here.resolve(name);
        if (Files.exists(dir)) throw new JexException(dir + " already exists.");

        var template = home.resolve("templates/new");
        try (var paths = Files.walk(template)) {
            for (var source : paths.filter(Files::isRegularFile).sorted().toList()) {
                var target = dir.resolve(template.relativize(source).toString());
                Files.createDirectories(target.getParent());
                Files.writeString(target, Files.readString(source).replace("{{name}}", name));
            }
        }

        System.out.println("✓ Created " + name + "/");
        System.out.println();
        System.out.println("  cd " + name);
        System.out.println("  jex add http       # see every block with: jex list");
        System.out.println("  jex run");
        return 0;
    }
}
