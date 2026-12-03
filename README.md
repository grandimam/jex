# jex

**The Java framework that's just your code.**

Frameworks like Spring save typing by hiding code behind annotations and conventions. That was a good deal when people wrote every line. With agents writing most of the code, the hidden part becomes the problem:

- **Agents can't see it**, so they guess how the framework behaves.
- **People new to Java can't learn it**, because the behavior isn't in their files.

jex works the other way, the way shadcn/ui works for React. `jex add http` copies a small, readable, tested block of plain Java into your project. From then on it's your code: you read it, you change it, and stack traces end in your files.

```
$ jex new shop && cd shop
$ jex add http db

+ json 0.1.0  Read and write JSON, straight into records  (needed by http)
+ http 0.1.0  Route HTTP requests to plain functions
+ db 0.1.0    Run SQL and get records back
```

```java
public static void main(String[] args) {
    var db     = Db.connect(System.getenv("DB_URL"));
    var orders = new Orders(db);

    var router = new Router()
        .get("/orders/{id}", req -> orders.find(req.param("id")))
        .post("/orders",     req -> Response.created(orders.place(req.json(NewOrder.class))));

    Server.start(8080, router);
}
```

No annotations, no dependency injection, no classpath scanning. `main` is the whole wiring of the app.

## Install

You need JDK 21+, Maven, and git (git is used to merge block updates).

```
git clone <this repo> ~/jex
ln -s ~/jex/bin/jex /usr/local/bin/jex     # or add ~/jex/bin to your PATH
jex help
```

The first run compiles the CLI, which takes about a second. It has no dependencies.

## Blocks

| Block | What it gives you | Dependencies |
|---|---|---|
| `json` | `Json.read(text, Order.class)`, `Json.write(order)`, with errors like `$.items[2].qty: expected a number` | none |
| `http` | `Router` + `Server`. Handlers are plain functions: return a record and get JSON back | JDK only (+ json) |
| `db` | `db.all(Order.class, "select ...", args)`, `db.insert`, `db.tx(...)` | your JDBC driver |
| `agent` | `new Agent().tool("find_order", ..., in -> orders.find(in.id())).ask("Where is order 42?")` | Anthropic Java SDK (+ json) |

Each block brings its own tests, and its own `README.md` that sits next to its code.

## Commands

| Command | |
|---|---|
| `jex new <name>` | Create a project: `pom.xml`, `Main.java`, and `AGENTS.md` so coding agents know the rules |
| `jex list` | Blocks you can add |
| `jex add <block>...` | Copy blocks, and the blocks they need, into `src/main/java/jex/` |
| `jex diff <block>` | How your copy differs from the original |
| `jex update [block]` | Merge upstream changes into your copy. `--dry-run` previews |
| `jex run` / `jex test` | Compile and run, or run the tests (Maven underneath) |

## Updates without losing your edits

`jex add` keeps an untouched copy of every block file in `.jex/base/`. `jex update` compares three versions of each file: the original, yours, and the new upstream one.

- **You didn't change it:** it's replaced with upstream.
- **Upstream didn't change it:** yours is kept.
- **Both changed:** git merges them. Overlapping edits get `<<<<<<< yours` markers, and the command exits non-zero so an agent notices.

```
$ jex update http
http 0.1.0 -> 0.2.0
  ~ src/main/java/jex/http/Server.java
  ~ src/main/java/jex/http/Router.java  merged with your changes
```

## Built for agents

- **Every line that runs is in the repo or the JDK.** An agent can read all of it, and doesn't have to guess what a library version does.
- **`AGENTS.md` comes with every new project.** It covers the layout, the commands and the rules (wire by hand, check `jex list` before adding a library, run `jex test`). `CLAUDE.md` points to it.
- **Errors say what was expected and what was found.** For example, `Order.qty has no matching column. The query returned: id, sku`.
- **No prompts.** Every command runs without asking anything.

## Example

`examples/orders` is a complete app made with `jex new` and `jex add http db`. It has an orders API, an in-memory database, and tests that call it over HTTP.

## Writing a block

A block is a folder in `registry/`:

```
registry/http/
  block.toml           name, version, purpose, requires, dependencies, test-dependencies, wire
  README.md            copied next to the code
  main/jex/http/...    copied to src/main/java/jex/http/
  test/jex/http/...    copied to src/test/java/jex/http/
```

Keep it small enough to read in one sitting, put a plain-English comment at the top of each file, depend on the JDK when you can, and ship tests.

## Repo layout

```
bin/jex          launcher: compiles and runs the CLI
cli/src/         the CLI (plain Java, no dependencies)
registry/        the blocks
templates/new/   what `jex new` creates
examples/orders  an app built with jex
tests/e2e.sh     end-to-end test: CLI flows (merge, conflict, dry run) + every block's tests
```

## Limits (v0.1)

- **The registry is the `registry/` folder in this repo.** Point `JEX_REGISTRY` at another folder to use your own. Fetching blocks from a remote registry isn't built yet.
- **`bin/jex` is a bash script.** It works on macOS and Linux. On Windows, use WSL.
- **`Server` runs on the JDK's built-in HTTP server, with virtual threads.** That's fine for most services. For heavy traffic, swap that one file for Jetty.
