package jex.cli;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** The jex command line. Each command lives in its own class in this package. */
public final class Main {

    static final String VERSION = "0.1.0";

    private static final String HELP = """
            jex %s: Java building blocks you own.

            Usage: jex <command> [arguments]

            Start
              new <name>          Create a project in a new folder called <name>

            Blocks
              list                Show the blocks you can add
              add <block>...      Copy blocks into this project. Their source becomes yours.
              diff <block>        Show how your copy of a block differs from the original
              update [block]...   Merge upstream changes into your blocks (all of them if none named)
                                  --dry-run shows what would change, without writing anything

            Build (needs Maven)
              run [args]          Compile and start the app
              test [args]         Run the tests. Extra args go to Maven, e.g. -Dtest=RouterTest

            Each block's README.md sits next to its code, in src/main/java/jex/<block>/.
            """;

    public static void main(String[] args) {
        try {
            System.exit(run(args));
        } catch (JexException e) {
            System.err.println("✗ " + e.getMessage());
            System.exit(1);
        } catch (Exception e) {
            System.err.println("✗ " + e);
            System.exit(1);
        }
    }

    static int run(String[] args) throws Exception {
        if (args.length == 0 || List.of("help", "--help", "-h").contains(args[0])) {
            System.out.print(HELP.formatted(VERSION));
            return 0;
        }
        var rest = List.of(Arrays.copyOfRange(args, 1, args.length));
        var here = Path.of("").toAbsolutePath();

        return switch (args[0]) {
            case "new" -> New.run(home(), here, rest);
            case "list" -> ListBlocks.run(registry(), here);
            case "add" -> Add.run(registry(), Project.find(here), rest);
            case "diff" -> Diff.run(Project.find(here), rest);
            case "update" -> Update.run(registry(), Project.find(here), rest);
            case "run" -> Maven.run(Project.find(here), List.of("compile", "exec:java"),
                    rest.isEmpty() ? List.of() : List.of("-Dexec.args=" + String.join(" ", rest)));
            case "test" -> Maven.test(Project.find(here), rest);
            case "version", "--version" -> {
                System.out.println("jex " + VERSION);
                yield 0;
            }
            default -> throw new JexException("There's no command '" + args[0] + "'. Run `jex help` to see them.");
        };
    }

    /** Where jex is installed. bin/jex sets this. */
    static Path home() {
        var home = System.getProperty("jex.home");
        if (home == null) throw new JexException("jex.home isn't set. Run jex through bin/jex.");
        return Path.of(home);
    }

    /** Where blocks come from: the registry folder next to jex, unless JEX_REGISTRY points elsewhere. */
    static Registry registry() {
        var override = System.getenv("JEX_REGISTRY");
        return new Registry(override != null ? Path.of(override) : home().resolve("registry"));
    }
}
