# {{name}}

A jex project: plain Java 21 with Maven. There's no framework. Every line that runs is either in this repo or in the JDK.

## Layout

- `src/main/java/app/`: the application. `Main.java` creates every object and connects them by calling constructors.
- `src/main/java/jex/<block>/`: blocks added with `jex add`. They're ordinary project code, not a library, so read them and change them freely. Each block has a `README.md`: read it before using the block.
- `src/test/java/`: JUnit 5 tests. Each block brings its own tests.
- `jex.lock` and `.jex/base/`: written by jex to track blocks. Commit them, and don't edit them by hand.

## Commands

| Command | What it does |
|---|---|
| `jex run` | Compile and start the app |
| `jex test` | Run all tests. `jex test -Dtest=RouterTest` runs one class |
| `jex list` | Blocks that can be added |
| `jex add <block>` | Copy a block's source into `src/main/java/jex/<block>/` |
| `jex diff <block>` | Show how our copy of a block differs from the original |
| `jex update <block>` | Merge upstream changes into our copy (`--dry-run` to preview) |

## Rules

1. **Wire by hand.** Create objects in `Main` and pass them in through constructors. No dependency injection containers, no classpath scanning, no annotation-driven frameworks (Spring, Jakarta EE, Micronaut).
2. **Check `jex list` before adding a library.** If a block covers what you need, add the block. If you do add a Maven dependency, keep it small and say why in the change.
3. **Change blocks when it helps.** They're ours. Keep the block's `README.md` true and its tests passing. `jex diff <block>` shows what we changed.
4. **Prefer records** for data, and plain classes with constructor arguments for everything else.
5. **Errors should explain themselves.** Throw with a message that says what was expected and what was found.
6. **Run `jex test` before calling a change done.**
