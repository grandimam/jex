#!/usr/bin/env bash
# End-to-end test of the jex CLI: new, add, diff, update (clean, merged and conflicting).
# Then, unless --no-maven is given, adds every block to one project and runs all their tests.
#
#   tests/e2e.sh             full run (needs Maven; first run downloads dependencies)
#   tests/e2e.sh --no-maven  CLI checks only, a few seconds
set -euo pipefail

JEX_HOME="$(cd "$(dirname "$0")/.." && pwd)"
jex="$JEX_HOME/bin/jex"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

pass() { echo "  ✓ $1"; }
fail() { echo "  ✗ $1" >&2; exit 1; }
has() { grep -qF -- "$2" "$1" || fail "$1 should contain: $2"; }
lacks() { ! grep -qF -- "$2" "$1" || fail "$1 should not contain: $2"; }

# A private copy of the registry, so the test can play "upstream" and change blocks.
cp -R "$JEX_HOME/registry" "$work/registry"
export JEX_REGISTRY="$work/registry"
up="$work/registry/http/main/jex/http"

echo "new + add"
cd "$work"
"$jex" new demo > /dev/null
cd demo
"$jex" add http > "$work/add.txt"
has "$work/add.txt" "+ json 0.1.0"
has "$work/add.txt" "+ http 0.1.0"
has jex.lock '[blocks.http]'
[ -f .jex/base/http/src/main/java/jex/http/Router.java ] || fail "base copy missing"
pass "added http and json, wrote jex.lock and .jex/base"

"$jex" add http > "$work/again.txt"
has "$work/again.txt" "already added"
pass "adding twice is a no-op"

echo "diff"
"$jex" diff http > "$work/diff0.txt"
has "$work/diff0.txt" "No local changes to http."
# A local edit near the top of Router.java.
sed -i.bak 's|^public final class Router {|// LOCAL: our team tweaked the router\npublic final class Router {|' src/main/java/jex/http/Router.java
rm src/main/java/jex/http/Router.java.bak
"$jex" diff http > "$work/diff1.txt" || true
has "$work/diff1.txt" "+// LOCAL: our team tweaked the router"
pass "diff shows our edit"

echo "update: merge"
# Upstream changes Router.java at the bottom (far from our edit) and Server.java (which we didn't touch).
sed -i.bak 's|^        return params;|        return params; // UPSTREAM: router fix|' "$up/Router.java"
sed -i.bak 's|^    public void stop() {|    // UPSTREAM: server fix\n    public void stop() {|' "$up/Server.java"
sed -i.bak 's|^version = "0.1.0"|version = "0.2.0"|' "$work/registry/http/block.toml"
rm "$up"/*.bak "$work/registry/http/block.toml.bak"

cp src/main/java/jex/http/Router.java "$work/router-before.java"
"$jex" update http --dry-run > "$work/dry.txt"
has "$work/dry.txt" "dry run"
has "$work/dry.txt" "merged with your changes"
cmp -s src/main/java/jex/http/Router.java "$work/router-before.java" || fail "dry run changed a file"
pass "--dry-run reports the merge and writes nothing"

"$jex" update http > "$work/update.txt"
has "$work/update.txt" "http 0.1.0 -> 0.2.0"
has src/main/java/jex/http/Router.java "// LOCAL: our team tweaked the router"
has src/main/java/jex/http/Router.java "// UPSTREAM: router fix"
has src/main/java/jex/http/Server.java "// UPSTREAM: server fix"
has jex.lock 'version = "0.2.0"'
pass "kept our edit, merged upstream's, replaced the untouched file"

"$jex" update http > "$work/update2.txt"
has "$work/update2.txt" "http is up to date"
pass "a second update has nothing to do"

echo "update: conflict"
# Both sides change the same line.
sed -i.bak 's|^    private final List<Route> routes = new ArrayList<>();|    private final List<Route> routes = new ArrayList<>(); // OURS|' src/main/java/jex/http/Router.java
sed -i.bak 's|^    private final List<Route> routes = new ArrayList<>();|    private final List<Route> routes = new ArrayList<>(); // THEIRS|' "$up/Router.java"
rm src/main/java/jex/http/Router.java.bak "$up/Router.java.bak"
if "$jex" update http > "$work/conflict.txt"; then fail "update with a conflict should exit non-zero"; fi
has "$work/conflict.txt" "1 conflict with your changes"
has src/main/java/jex/http/Router.java "<<<<<<< yours"
has src/main/java/jex/http/Router.java "// THEIRS"
pass "overlapping edits become conflict markers, and the exit code says so"

echo "errors"
cd "$work"
if "$jex" add http 2> "$work/err.txt"; then fail "add outside a project should fail"; fi
has "$work/err.txt" "isn't a jex project"
if "$jex" new demo 2> "$work/err2.txt"; then fail "new over an existing folder should fail"; fi
has "$work/err2.txt" "already exists"
pass "clear errors outside a project and for existing folders"

if [ "${1:-}" = "--no-maven" ]; then
  echo "Done (CLI only)."
  exit 0
fi

echo "every block, compiled and tested with Maven"
export JEX_REGISTRY="$JEX_HOME/registry"
cd "$work"
"$jex" new all > /dev/null
cd all
blocks=$(ls "$JEX_HOME/registry")
# shellcheck disable=SC2086
"$jex" add $blocks > /dev/null
"$jex" test > "$work/mvn.txt" 2>&1 || { cat "$work/mvn.txt"; fail "block tests failed"; }
grep -h "Tests run" target/surefire-reports/*.txt | sed 's/^/    /'
pass "all block tests pass"
echo "Done."
