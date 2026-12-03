package jex.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

/** jex diff <block>: how this project's copy of a block differs from what jex added. */
final class Diff {

    static int run(Project project, List<String> names) throws IOException, InterruptedException {
        if (names.size() != 1) throw new JexException("Usage: jex diff <block>");
        var name = names.get(0);
        var installed = project.installed();
        var block = installed.get(name);
        if (block == null) throw new JexException(name + " isn't added to this project. Added: " + installed.keySet());

        var git = Git.available();
        var changed = 0;
        for (var target : block.files()) {
            var current = project.path(target);
            var base = project.base(name, target);
            if (!Files.exists(current)) {
                System.out.println("- " + target + "  (deleted)");
                changed++;
            } else if (!Project.same(base, current)) {
                changed++;
                if (git) Git.diff(project.root, project.root.relativize(base).toString(), target);
                else System.out.println("~ " + target + "  (changed; install git to see how)");
            }
        }
        if (changed == 0) System.out.println("No local changes to " + name + ".");
        return 0;
    }
}
