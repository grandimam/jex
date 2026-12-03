package jex.cli;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** jex run and jex test: thin wrappers around Maven, so you don't need to learn its commands. */
final class Maven {

    static int run(Project project, List<String> goals, List<String> extra) throws IOException, InterruptedException {
        var command = new ArrayList<String>();
        command.add(executable(project));
        command.add("-q");
        command.addAll(goals);
        command.addAll(extra);
        return new ProcessBuilder(command).directory(project.root.toFile()).inheritIO().start().waitFor();
    }

    static int test(Project project, List<String> extra) throws IOException, InterruptedException {
        var exit = run(project, List.of("test"), extra);
        System.out.println(exit == 0 ? "✓ Tests passed" : "✗ Tests failed (details above)");
        return exit;
    }

    private static String executable(Project project) {
        var wrapper = project.root.resolve("mvnw");
        if (Files.isExecutable(wrapper)) return wrapper.toString();
        for (var dir : System.getenv().getOrDefault("PATH", "").split(File.pathSeparator)) {
            if (!dir.isEmpty() && Files.isExecutable(Path.of(dir, "mvn"))) return "mvn";
        }
        throw new JexException("Maven isn't installed. Install it (macOS: brew install maven, "
                + "others: https://maven.apache.org/install.html), then try again.");
    }
}
