package jex.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * jex update [block]...: brings upstream changes into the project's copies of blocks.
 *
 * For each file, jex compares three versions: the original it added (in .jex/base/),
 * your current copy, and the new upstream one.
 *   - You didn't touch it        -> it's replaced with upstream.
 *   - Upstream didn't change it  -> your copy is kept.
 *   - Both changed               -> git merges the two. Overlapping edits get conflict markers.
 */
final class Update {

    static int run(Registry registry, Project project, List<String> args) throws IOException, InterruptedException {
        var dryRun = args.contains("--dry-run");
        var names = args.stream().filter(arg -> !arg.startsWith("--")).toList();
        var installed = project.installed();
        if (installed.isEmpty()) {
            System.out.println("No blocks added yet. See what's available with: jex list");
            return 0;
        }
        for (var name : names) {
            if (!installed.containsKey(name)) throw new JexException(name + " isn't added to this project. Added: " + installed.keySet());
        }

        var git = Git.available();
        var conflicts = 0;
        for (var name : names.isEmpty() ? List.copyOf(installed.keySet()) : names) {
            conflicts += update(registry.get(name), installed, project, dryRun, git);
        }
        if (!dryRun) project.saveLock(installed);

        if (conflicts > 0) {
            System.out.println();
            System.out.println("Fix the conflicts: look for <<<<<<< yours. Then run: jex test");
            return 1;
        }
        return 0;
    }

    /** Updates one block. Returns the number of merge conflicts. */
    private static int update(Block upstream, Map<String, Project.Installed> installed, Project project,
                              boolean dryRun, boolean git) throws IOException, InterruptedException {
        var name = upstream.name();
        var before = installed.get(name);
        var lines = new ArrayList<String>();
        var targets = new ArrayList<String>();
        var conflicts = 0;

        for (var file : upstream.files()) {
            var target = file.target();
            var current = project.path(target);
            var base = project.base(name, target);
            targets.add(target);

            if (Project.same(base, file.source())) continue; // nothing new upstream

            if (!Files.exists(current) && Files.exists(base)) {
                lines.add("  ! " + target + "  upstream changed it, but you deleted it. Leaving it deleted.");
            } else if (!Files.exists(current)) {
                lines.add("  + " + target);
                if (!dryRun) Project.copy(file.source(), current);
            } else if (!Files.exists(base)) {
                lines.add("  ! " + target + "  already exists and isn't from jex. Upstream version saved as " + target + ".upstream");
                if (!dryRun) Project.copy(file.source(), Path.of(current + ".upstream"));
            } else if (Project.same(base, current)) {
                lines.add("  ~ " + target);
                if (!dryRun) Project.copy(file.source(), current);
            } else if (!git) {
                lines.add("  ! " + target + "  you changed it and so did upstream. Install git so jex can merge them;"
                        + " for now the upstream version is saved as " + target + ".upstream");
                if (!dryRun) Project.copy(file.source(), Path.of(current + ".upstream"));
            } else {
                var merged = conflictsAfterMerge(current, base, file.source(), dryRun);
                conflicts += merged;
                lines.add(merged == 0
                        ? "  ~ " + target + "  merged with your changes"
                        : "  ! " + target + "  " + merged + " conflict" + (merged == 1 ? "" : "s") + " with your changes");
            }
            if (!dryRun) Project.copy(file.source(), base);
        }

        // Files this block used to have, but doesn't any more.
        for (var old : before.files()) {
            if (targets.contains(old)) continue;
            var current = project.path(old);
            var base = project.base(name, old);
            if (Project.same(base, current)) {
                lines.add("  - " + old);
                if (!dryRun) Files.delete(current);
            } else if (Files.exists(current)) {
                lines.add("  ! " + old + "  upstream removed it, but you changed it. Keeping your copy.");
            }
            if (!dryRun) Files.deleteIfExists(base);
        }

        var versionChange = before.version().equals(upstream.version())
                ? before.version()
                : before.version() + " -> " + upstream.version();
        if (lines.isEmpty()) {
            System.out.println("· " + name + " is up to date (" + upstream.version() + ")");
        } else {
            System.out.println(name + " " + versionChange + (dryRun ? "  (dry run: nothing written)" : ""));
            lines.forEach(System.out::println);
        }

        for (var required : upstream.requires()) {
            if (!installed.containsKey(required)) System.out.println("  " + name + " now needs " + required + ". Add it with: jex add " + required);
        }
        if (!dryRun) {
            for (var dependency : upstream.dependencies()) Pom.add(project.pom(), dependency, false);
            for (var dependency : upstream.testDependencies()) Pom.add(project.pom(), dependency, true);
            installed.put(name, new Project.Installed(upstream.version(), targets));
        }
        return conflicts;
    }

    private static int conflictsAfterMerge(Path current, Path base, Path upstream, boolean dryRun)
            throws IOException, InterruptedException {
        if (!dryRun) return Git.merge(current, base, upstream);
        var scratch = Files.createTempFile("jex-merge", ".java");
        try {
            Files.copy(current, scratch, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return Git.merge(scratch, base, upstream);
        } finally {
            Files.deleteIfExists(scratch);
        }
    }
}
