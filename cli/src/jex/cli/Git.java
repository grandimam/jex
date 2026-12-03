package jex.cli;

import java.io.IOException;
import java.nio.file.Path;

/** The two git commands jex uses: a diff between two files, and a three-way merge. */
final class Git {

    static boolean available() {
        try {
            var process = new ProcessBuilder("git", "--version").redirectErrorStream(true).start();
            process.getInputStream().readAllBytes();
            return process.waitFor() == 0;
        } catch (IOException | InterruptedException e) {
            return false;
        }
    }

    /** Prints a diff from file a to file b (paths relative to dir). */
    static void diff(Path dir, String a, String b) throws IOException, InterruptedException {
        new ProcessBuilder("git", "--no-pager", "diff", "--no-index", "--", a, b)
                .directory(dir.toFile())
                .inheritIO()
                .start()
                .waitFor();
    }

    /**
     * Merges the change from base to upstream into yours, writing the result into yours.
     * Returns the number of conflicts: 0 means a clean merge.
     */
    static int merge(Path yours, Path base, Path upstream) throws IOException, InterruptedException {
        var process = new ProcessBuilder("git", "merge-file",
                "-L", "yours", "-L", "original", "-L", "upstream",
                yours.toString(), base.toString(), upstream.toString())
                .redirectErrorStream(true)
                .start();
        var output = new String(process.getInputStream().readAllBytes());
        var conflicts = process.waitFor();
        if (conflicts < 0 || conflicts > 100) throw new JexException("git merge-file failed on " + yours + ": " + output);
        return conflicts;
    }
}
