package jex.agent;

import com.anthropic.core.ObjectMappers;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.MessageCreateParams;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Uses a fake model with scripted replies, so these tests need no network and no API key. */
class AgentTest {

    record FindOrder(String id) {}

    record Order(String id, String status) {}

    enum Size { SMALL, LARGE }

    record Search(String query, int limit, Optional<Size> size, List<String> tags) {}

    /** Replies with the given messages in order, and remembers every request it got. */
    static final class FakeModel implements Agent.Model {
        final Deque<String> replies = new ArrayDeque<>();
        final List<MessageCreateParams> requests = new ArrayList<>();

        FakeModel reply(String json) {
            replies.add(json);
            return this;
        }

        @Override
        public BetaMessage send(MessageCreateParams request) {
            requests.add(request);
            try {
                return ObjectMappers.jsonMapper().readValue(replies.remove(), BetaMessage.class);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }

        String lastRequestJson() throws Exception {
            return ObjectMappers.jsonMapper().writeValueAsString(requests.get(requests.size() - 1).messages());
        }
    }

    static String toolCall(String id, String name, String input) {
        return """
                {"id": "msg_%s", "type": "message", "role": "assistant", "model": "claude-opus-5-5",
                 "content": [{"type": "tool_use", "id": "%s", "name": "%s", "input": %s}],
                 "stop_reason": "tool_use", "usage": {"input_tokens": 10, "output_tokens": 10}}
                """.formatted(id, id, name, input);
    }

    static String answer(String text) {
        return """
                {"id": "msg_end", "type": "message", "role": "assistant", "model": "claude-opus-5-5",
                 "content": [{"type": "text", "text": "%s"}],
                 "stop_reason": "end_turn", "usage": {"input_tokens": 10, "output_tokens": 10}}
                """.formatted(text);
    }

    @Test
    void runsToolsUntilClaudeAnswers() throws Exception {
        var looked = new ArrayList<String>();
        var model = new FakeModel()
                .reply(toolCall("toolu_1", "find_order", "{\"id\": \"42\"}"))
                .reply(answer("Order 42 has shipped."));
        var agent = new Agent(model).log(false)
                .instructions("You help with orders.")
                .tool("find_order", "Look up an order", FindOrder.class, in -> {
                    looked.add(in.id());
                    return new Order(in.id(), "shipped");
                });

        assertEquals("Order 42 has shipped.", agent.ask("Where is order 42?"));
        assertEquals(List.of("42"), looked);
        assertEquals(2, model.requests.size());

        var sent = model.lastRequestJson();
        assertTrue(sent.contains("\"tool_use_id\":\"toolu_1\""), sent);
        assertTrue(sent.contains("{\\\"id\\\":\\\"42\\\",\\\"status\\\":\\\"shipped\\\"}"), sent);

        // question, tool call, tool result, answer
        assertEquals(4, agent.history().size());
    }

    @Test
    void textToolsTakeOneString() {
        var model = new FakeModel()
                .reply(toolCall("toolu_1", "shout", "{\"input\": \"hi\"}"))
                .reply(answer("done"));
        var heard = new ArrayList<String>();
        new Agent(model).log(false)
                .tool("shout", "Shout something", text -> {
                    heard.add(text);
                    return text.toUpperCase();
                })
                .ask("Shout hi");
        assertEquals(List.of("hi"), heard);
    }

    @Test
    void badInputIsReportedAndTheToolDoesNotRun() throws Exception {
        var model = new FakeModel()
                .reply(toolCall("toolu_1", "search", "{\"query\": \"pens\"}")) // limit is missing
                .reply(answer("Sorry."));
        new Agent(model).log(false)
                .tool("search", "Search", Search.class, in -> { throw new AssertionError("should not run"); })
                .ask("Find pens");

        var sent = model.lastRequestJson();
        assertTrue(sent.contains("\"is_error\":true"), sent);
        assertTrue(sent.contains("Invalid input: $.limit: missing, expected int"), sent);
    }

    @Test
    void toolErrorsAreSentBackToClaude() throws Exception {
        var model = new FakeModel()
                .reply(toolCall("toolu_1", "find_order", "{\"id\": \"999\"}"))
                .reply(answer("That order doesn't exist."));
        var agent = new Agent(model).log(false)
                .tool("find_order", "Look up an order", FindOrder.class, in -> {
                    throw new IllegalArgumentException("No order " + in.id());
                });

        assertEquals("That order doesn't exist.", agent.ask("Where is order 999?"));
        var sent = model.lastRequestJson();
        assertTrue(sent.contains("\"is_error\":true"), sent);
        assertTrue(sent.contains("No order 999"), sent);
    }

    @Test
    void unknownToolsAreErrorsToo() throws Exception {
        var model = new FakeModel()
                .reply(toolCall("toolu_1", "delete_everything", "{}"))
                .reply(answer("I can't do that."));
        new Agent(model).log(false).ask("Delete everything");
        assertTrue(model.lastRequestJson().contains("There's no tool called delete_everything"));
    }

    @Test
    void refusalsStopAndLeaveTheConversationClean() {
        var model = new FakeModel().reply("""
                {"id": "msg_1", "type": "message", "role": "assistant", "model": "claude-opus-5-5",
                 "content": [], "stop_reason": "refusal",
                 "stop_details": {"type": "refusal", "category": null, "explanation": "Not something I can help with."},
                 "usage": {"input_tokens": 10, "output_tokens": 0}}
                """);
        var agent = new Agent(model).log(false);

        var e = assertThrows(AgentException.class, () -> agent.ask("Something bad"));
        assertEquals("Claude declined to answer: Not something I can help with.", e.getMessage());
        assertEquals(0, agent.history().size());
    }

    @Test
    void givesUpAfterMaxTurns() {
        var model = new FakeModel()
                .reply(toolCall("toolu_1", "shout", "{\"input\": \"a\"}"))
                .reply(toolCall("toolu_2", "shout", "{\"input\": \"b\"}"));
        var agent = new Agent(model).log(false).maxTurns(2).tool("shout", "Shout", text -> text);

        var e = assertThrows(AgentException.class, () -> agent.ask("Loop forever"));
        assertTrue(e.getMessage().startsWith("Gave up after 2 turns"));
    }

    @Test
    void requestsUseTheDefaultsAndDescribeTools() {
        var model = new FakeModel().reply(answer("hi"));
        new Agent(model).log(false)
                .instructions("Be brief.")
                .tool("search", "Search the catalog", Search.class, in -> List.of())
                .ask("hello");

        var request = model.requests.get(0);
        assertEquals("claude-opus-5-5", request.model().asString());
        assertEquals(16_000L, request.maxTokens());
        var betas = request.betas().orElseThrow().stream().map(Object::toString).toList();
        assertEquals(List.of("server-side-fallback-2026-07-01"), betas);
        assertEquals("Be brief.", request.system().orElseThrow().asString());
    }

    @Test
    void schemasComeFromRecords() {
        assertEquals(Map.of(
                "type", "object",
                "properties", Map.of(
                        "query", Map.of("type", "string"),
                        "limit", Map.of("type", "integer"),
                        "size", Map.of("type", "string", "enum", List.of("SMALL", "LARGE")),
                        "tags", Map.of("type", "array", "items", Map.of("type", "string"))),
                "required", List.of("query", "limit", "tags")), Tool.schema(Search.class));
    }
}
