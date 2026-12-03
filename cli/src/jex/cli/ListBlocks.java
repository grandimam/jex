package jex.cli;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

/** jex list: the blocks you can add, and which ones this project already has. */
final class ListBlocks {

    static int run(Registry registry, Path here) throws IOException {
        Map<String, Project.Installed> installed;
        try {
            installed = Project.find(here).installed();
        } catch (JexException notInAProject) {
            installed = Map.of();
        }

        var blocks = registry.all();
        var width = blocks.stream().mapToInt(block -> block.name().length()).max().orElse(4);
        for (var block : blocks) {
            var have = installed.get(block.name());
            var status = have == null ? ""
                    : have.version().equals(block.version()) ? "   [added]"
                    : "   [added " + have.version() + ", " + block.version() + " available: jex update " + block.name() + "]";
            System.out.printf("  %-" + width + "s  %-6s  %s%s%n", block.name(), block.version(), block.purpose(), status);
        }
        System.out.println();
        System.out.println("Add one with: jex add <block>");
        return 0;
    }
}
