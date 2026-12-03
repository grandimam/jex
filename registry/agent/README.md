# agent

Claude, plus Java methods it's allowed to call (tools), in a loop short enough to read in a minute.

```java
record FindOrder(String id) {}

var support = new Agent()
    .instructions("You help customers with their orders. Be brief.")
    .tool("find_order", "Look up an order by its id", FindOrder.class, in -> orders.find(in.id()));

String answer = support.ask("Where is order 42?");
String more   = support.ask("And when will it arrive?");   // remembers the conversation
support.reset();                                           // start over
```

Set `ANTHROPIC_API_KEY` before running, or sign in once with `ant auth login`.

## How `ask()` works

The whole loop is in `Agent.ask`:

1. Send the conversation and the tool list to Claude.
2. If Claude asks to call tools, run them and send back their results, or the error if one threw.
3. Repeat until Claude answers in plain text, then return that text.

It stops with an `AgentException` if Claude declines, if a reply hits `maxTokens`, or after `maxTurns` round trips. When that happens, the conversation goes back to how it was before the question.

## Tools

- **Input is a record.** Its fields become the tool's parameters. `Optional` fields are optional, enums become a fixed list of choices, and lists become arrays.
- **Bad input never reaches your code.** Claude's input is turned into the record first, and if it doesn't fit, Claude gets the error message instead (`$.limit: missing, expected int`) and can try again.
- **Return anything.** Text is sent as it is, and everything else is sent as JSON.
- **Throw to report a problem.** Claude sees the exception message and can try something else.
- **One piece of text?** Use `.tool("search", "Search the catalog", query -> catalog.search(query))`.

Every tool call is printed as `[agent] find_order {"id":"42"}`. Turn that off with `.log(false)`.

Tools can do anything your code can do. Don't give an agent a tool that deletes or spends without a check in front of it.

## Settings

| Method | Default | Meaning |
|---|---|---|
| `.model(...)` | `claude-opus-5-5` | Which Claude model to use |
| `.effort(...)` | `medium` | `low`, `medium`, `high`, `xhigh` or `max`. Higher is more careful, but slower and more expensive |
| `.maxTokens(...)` | `16000` | Longest reply in one turn |
| `.maxTurns(...)` | `20` | Round trips allowed per `ask()` |
| `.fallbacks(...)` | `true` | If Claude declines, Anthropic retries on a fallback model. Turn it off for models without server-side fallbacks, such as Haiku |
| `.log(...)` | `true` | Print each tool call |

## Testing

Pass your own `Agent.Model` to script Claude's replies. No network or API key is needed. `AgentTest.java` shows how.

## Files

- `Agent.java`: settings and the loop.
- `Tool.java`: turns a record into a tool definition, and runs the tool safely.
- `AgentException.java`: the reasons `ask()` can stop.

Uses the official Anthropic Java SDK (`com.anthropic:anthropic-java`) for the API calls, and the `json` block for tool inputs.
