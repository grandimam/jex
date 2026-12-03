package jex.agent;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.models.beta.messages.BetaContentBlockParam;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaMessageParam;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.BetaTextBlock;
import com.anthropic.models.beta.messages.MessageCreateParams;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Agent: Claude, plus Java methods it may call (tools), in a loop you can read.
 *
 *   record FindOrder(String id) {}
 *
 *   var support = new Agent()
 *       .instructions("You help customers with their orders. Be brief.")
 *       .tool("find_order", "Look up an order by its id", FindOrder.class, in -> orders.find(in.id()));
 *
 *   String answer = support.ask("Where is order 42?");
 *
 * How ask() works:
 *   1. Send the conversation and the tool list to Claude.
 *   2. If Claude asks to call tools, run them and send back what they returned (or the error).
 *   3. Repeat until Claude answers in plain text.
 *
 * The conversation is kept between ask() calls, so follow-up questions work. reset() starts over.
 * Needs an API key in ANTHROPIC_API_KEY (or a profile from `ant auth login`).
 */
public final class Agent {

    /** The one call the agent makes. The default sends it to Claude; tests pass a fake. */
    @FunctionalInterface
    public interface Model {
        BetaMessage send(MessageCreateParams request);
    }

    private final Model model;
    private final Map<String, Tool> tools = new LinkedHashMap<>();
    private final List<BetaMessageParam> history = new ArrayList<>();

    private String modelId = "claude-opus-5-5";
    private String instructions;
    private String effort = "medium";
    private long maxTokens = 16_000;
    private int maxTurns = 20;
    private boolean fallbacks = true;
    private boolean log = true;

    /** An agent that talks to Claude, using the API key in ANTHROPIC_API_KEY. */
    public Agent() {
        this(claude());
    }

    public Agent(Model model) {
        this.model = model;
    }

    // ---- Setup. Each returns this, so calls chain.

    /** What the agent is for and how it should behave. Sent as the system prompt. */
    public Agent instructions(String instructions) {
        this.instructions = instructions;
        return this;
    }

    /**
     * A tool whose input is a record. Claude sees the record's fields as the tool's parameters:
     *   record FindOrder(String id) {}  ->  {"id": string}
     * Whatever run returns is sent back to Claude: text as is, anything else as JSON.
     * If run throws, Claude sees the error message and can try something else.
     */
    public <T> Agent tool(String name, String description, Class<T> input, Function<T, Object> run) {
        return add(Tool.of(name, description, input, run));
    }

    /** A tool that takes one piece of text, e.g. a search query or an id. */
    public Agent tool(String name, String description, Function<String, Object> run) {
        return add(Tool.ofText(name, description, run));
    }

    private Agent add(Tool tool) {
        if (tools.containsKey(tool.name())) throw new IllegalArgumentException("There's already a tool called " + tool.name());
        tools.put(tool.name(), tool);
        return this;
    }

    /** Which Claude model to use. Default: claude-opus-5-5. */
    public Agent model(String modelId) {
        this.modelId = modelId;
        return this;
    }

    /** How hard Claude thinks: low, medium (default), high, xhigh or max. Higher is slower and costs more. */
    public Agent effort(String effort) {
        this.effort = effort;
        return this;
    }

    /** The longest reply Claude may write in one turn. Default: 16,000 tokens. */
    public Agent maxTokens(long maxTokens) {
        this.maxTokens = maxTokens;
        return this;
    }

    /** How many round trips one ask() may take before giving up. Default: 20. */
    public Agent maxTurns(int maxTurns) {
        this.maxTurns = maxTurns;
        return this;
    }

    /**
     * If Claude declines a request, retry it on a fallback model on Anthropic's side. On by default.
     * Turn it off for models that don't support server-side fallbacks, such as Haiku.
     */
    public Agent fallbacks(boolean on) {
        this.fallbacks = on;
        return this;
    }

    /** Print a line for every tool call. On by default. */
    public Agent log(boolean on) {
        this.log = on;
        return this;
    }

    // ---- Running

    /** Asks a question and returns Claude's final answer, running any tools it calls along the way. */
    public String ask(String question) {
        var start = history.size();
        history.add(BetaMessageParam.ofUser(question));
        try {
            for (int turn = 1; turn <= maxTurns; turn++) {
                var reply = model.send(request());
                history.add(reply.toParam()); // everything Claude sent, unchanged, so the next turn sees it

                var stop = reply.stopReason().orElse(BetaStopReason.END_TURN);
                if (stop.equals(BetaStopReason.REFUSAL)) {
                    var why = reply.stopDetails().flatMap(d -> d.explanation()).orElse("no reason given");
                    throw new AgentException("Claude declined to answer: " + why);
                }
                if (stop.equals(BetaStopReason.MAX_TOKENS)) {
                    throw new AgentException("Claude's reply was cut off at " + maxTokens + " tokens. Raise maxTokens(...).");
                }
                if (stop.equals(BetaStopReason.PAUSE_TURN)) continue; // a long turn paused: sending it back resumes it

                var calls = reply.content().stream().flatMap(block -> block.toolUse().stream()).toList();
                if (calls.isEmpty()) return text(reply);

                var results = new ArrayList<BetaContentBlockParam>();
                for (var call : calls) results.add(run(call.id(), call.name(), call._input().convert(Object.class)));
                history.add(BetaMessageParam.ofUserOfContentBlockParams(results)); // all results in one message
            }
            throw new AgentException("Gave up after " + maxTurns + " turns without a final answer. Raise maxTurns(...).");
        } catch (RuntimeException e) {
            history.subList(start, history.size()).clear(); // leave the conversation as it was before this question
            throw e;
        }
    }

    /** Forget the conversation so far. */
    public void reset() {
        history.clear();
    }

    /** The conversation so far, in the API's own format. */
    public List<BetaMessageParam> history() {
        return Collections.unmodifiableList(history);
    }

    // ---- Inside the loop

    private MessageCreateParams request() {
        var request = MessageCreateParams.builder()
                .model(modelId)
                .maxTokens(maxTokens)
                .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.of(effort)).build())
                .messages(List.copyOf(history));
        if (instructions != null) request.system(instructions);
        for (var tool : tools.values()) request.addTool(tool.definition());
        if (fallbacks) request.addBeta("server-side-fallback-2026-07-01").fallbacksDefault();
        return request.build();
    }

    private BetaContentBlockParam run(String id, String name, Object input) {
        var tool = tools.get(name);
        if (log) System.out.println("[agent] " + name + " " + jex.json.Json.write(input));
        if (tool == null) return Tool.error(id, "There's no tool called " + name + ". Tools: " + tools.keySet());
        return tool.call(id, input);
    }

    private static String text(BetaMessage reply) {
        return reply.content().stream()
                .flatMap(block -> block.text().stream())
                .map(BetaTextBlock::text)
                .collect(Collectors.joining("\n"));
    }

    /** Talks to the Claude API. The client is created on first use, so building an Agent never fails. */
    private static Model claude() {
        var client = new AnthropicClient[1];
        return request -> {
            if (client[0] == null) client[0] = AnthropicOkHttpClient.fromEnv();
            return client[0].beta().messages().create(request);
        };
    }
}
