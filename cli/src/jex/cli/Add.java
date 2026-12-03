package jex.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** jex add <block>...: copies blocks (and the blocks they require) into the project. */
final class Add {

    static int run(Registry registry, Project project, List<String> names) throws IOException {
        if (names.isEmpty()) throw new JexException("Name the blocks to add, like: jex add http. See them with: jex list");

        var installed = project.installed();
        var blocks = registry.withRequirements(names);

        var toAdd = new ArrayList<Block>();
        for (var block : blocks) {
            if (!installed.containsKey(block.name())) {
                toAdd.add(block);
            } else if (names.contains(block.name())) {
                System.out.println("· " + block.name() + " is already added. To get a newer version: jex update " + block.name());
            }
        }
        if (toAdd.isEmpty()) return 0;

        // Check every file first, so we never stop halfway through.
        for (var block : toAdd) {
            for (var file : block.files()) {
                if (Files.exists(project.path(file.target()))) {
                    throw new JexException(file.target() + " already exists, and adding " + block.name()
                            + " would overwrite it. Move it aside, then run jex add again.");
                }
            }
        }

        for (var block : toAdd) {
            var neededBy = blocks.stream()
                    .filter(other -> other.requires().contains(block.name()) && !installed.containsKey(other.name()))
                    .map(Block::name)
                    .toList();
            var note = names.contains(block.name()) || neededBy.isEmpty() ? "" : "  (needed by " + String.join(", ", neededBy) + ")";
            System.out.println("+ " + block.name() + " " + block.version() + "  " + block.purpose() + note);

            var targets = new ArrayList<String>();
            for (var file : block.files()) {
                Project.copy(file.source(), project.path(file.target()));
                Project.copy(file.source(), project.base(block.name(), file.target()));
                targets.add(file.target());
                System.out.println("    " + file.target());
            }
            for (var dependency : block.dependencies()) Pom.add(project.pom(), dependency, false);
            for (var dependency : block.testDependencies()) Pom.add(project.pom(), dependency, true);

            installed.put(block.name(), new Project.Installed(block.version(), targets));
            project.saveLock(installed);
        }

        var asked = toAdd.stream().filter(block -> names.contains(block.name())).toList();
        System.out.println();
        System.out.println("Next:");
        for (var block : asked) {
            if (!block.wire().isBlank()) System.out.println("  " + block.wire());
            System.out.println("  Docs: src/main/java/jex/" + block.name() + "/README.md");
        }
        return 0;
    }
}
