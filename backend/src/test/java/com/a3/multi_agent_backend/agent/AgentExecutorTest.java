package com.a3.multi_agent_backend.agent;

import com.a3.multi_agent_backend.agent.AgentExecutor.Event;
import com.a3.multi_agent_backend.agent.AgentExecutor.EventType;
import com.a3.multi_agent_backend.agent.AgentExecutor.Limits;
import com.a3.multi_agent_backend.agent.AgentRequest.ExecutionContext;
import com.a3.multi_agent_backend.agent.AgentResult.Failure;
import com.a3.multi_agent_backend.agent.AgentResult.Status;
import com.a3.multi_agent_backend.agent.ModelGateway.Answer;
import com.a3.multi_agent_backend.agent.ModelGateway.ToolCall;
import com.a3.multi_agent_backend.agent.ModelGateway.ToolCalls;
import com.a3.multi_agent_backend.agent.ModelGateway.ToolResult;
import com.a3.multi_agent_backend.agent.ModelGateway.UserMessage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

class AgentExecutorTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String LOOKUP = "lookup_course";
    private static final String VALID_ARGUMENTS = "{\"query\":\"TCP\"}";
    private static final AgentRequest REQUEST = new AgentRequest("解释 TCP", new ExecutionContext("owner-a", Set.of(LOOKUP)));

    @Test
    void correlatesToolResponseAndReturnsAnswerWithProgressEvents() {
        List<Event> events = new ArrayList<>();
        ToolRegistry registry = registry(userId -> JSON.createObjectNode().put("owner", userId));
        ModelGateway gateway = () -> (history, tools, control) -> {
            assertThat(tools).extracting(ToolRegistry.Definition::name).containsExactly(LOOKUP);
            assertThat(history.get(0)).isEqualTo(new UserMessage("解释 TCP"));
            if (history.size() == 1) {
                return calls(new ToolCall("call-1", LOOKUP, VALID_ARGUMENTS));
            }
            assertThat(history.get(1)).isEqualTo(calls(new ToolCall("call-1", LOOKUP, VALID_ARGUMENTS)));
            assertThat(history.get(2)).isEqualTo(new ToolResult("call-1", "{\"owner\":\"owner-a\"}"));
            return new Answer("TCP 是面向连接的传输协议。");
        };
        var executor = new AgentExecutor(gateway, registry, Limits.defaults());

        AgentResult result = executor.execute(REQUEST, () -> false, events::add);

        assertThat(result).isEqualTo(new AgentResult(Status.SUCCEEDED, "TCP 是面向连接的传输协议。", null, 2, 1));
        assertThat(events).extracting(Event::type).containsExactly(
                EventType.ACCEPTED, EventType.MODEL_CALL, EventType.TOOL_CALL, EventType.MODEL_CALL, EventType.SUCCEEDED);
    }

    @Test
    void hidesUnauthorizedToolsAndReturnsErrorWithoutCallingThem() {
        var registry = registry(userId -> {
            throw new AssertionError("Unauthorized tool ran");
        });
        ModelGateway gateway = () -> (history, tools, control) -> {
            assertThat(tools).isEmpty();
            if (history.size() == 1) {
                return calls(new ToolCall("call-1", LOOKUP, VALID_ARGUMENTS));
            }
            assertThat(history.get(2)).isEqualTo(new ToolResult("call-1", "{\"error\":\"TOOL_NOT_AVAILABLE\"}"));
            return new Answer("没有可用的课程资料。");
        };
        var request = new AgentRequest("读取课程", new ExecutionContext("owner-b", Set.of()));

        AgentResult result = execute(gateway, registry, Limits.defaults(), request);

        assertThat(result.status()).isEqualTo(Status.SUCCEEDED);
        assertThat(result.toolCalls()).isEqualTo(1);
    }

    @Test
    void rejectsMalformedAndIdentitySpoofingArgumentsBeforeToolRuns() {
        var registry = registry(userId -> {
            throw new AssertionError("Tool accepted invalid arguments");
        });
        ModelGateway gateway = () -> (history, tools, control) -> {
            if (history.size() == 1) {
                return calls(new ToolCall("bad-json", LOOKUP, "{\"query\":"),
                        new ToolCall("identity", LOOKUP, "{\"query\":\"TCP\",\"userId\":\"owner-b\"}"),
                        new ToolCall("duplicates", LOOKUP, "{\"query\":\"TCP\",\"query\":\"UDP\"}"),
                        new ToolCall("trailing", LOOKUP, VALID_ARGUMENTS + "{}"));
            }
            for (int index = 2; index < history.size(); index++) {
                assertThat(((ToolResult) history.get(index)).contentJson()).isEqualTo("{\"error\":\"INVALID_ARGUMENT\"}");
            }
            return new Answer("请重新描述要查询的内容。");
        };

        assertThat(execute(gateway, registry, Limits.defaults(), REQUEST).toolCalls()).isEqualTo(4);
    }

    @Test
    void rejectsWholeBatchWhenIdsAreAmbiguousOrBudgetIsInsufficient() {
        var registry = registry(userId -> {
            throw new AssertionError("Invalid batch ran");
        });
        ModelGateway gateway = () -> (history, tools, control) -> calls(
                new ToolCall("duplicate", LOOKUP, VALID_ARGUMENTS), new ToolCall("duplicate", LOOKUP, VALID_ARGUMENTS));

        assertThat(execute(gateway, registry, Limits.defaults(), REQUEST))
                .isEqualTo(new AgentResult(Status.FAILED, null, Failure.INVALID_MODEL_RESPONSE, 1, 0));
        assertThat(execute(gateway, registry, new Limits(2, 1, Duration.ofSeconds(10)), REQUEST))
                .isEqualTo(new AgentResult(Status.FAILED, null, Failure.TOOL_BUDGET_EXCEEDED, 1, 0));
    }

    @Test
    void stopsDistinctToolRequestsAtModelLimit() {
        var invocations = new AtomicInteger();
        var registry = registry(userId -> JSON.createObjectNode().put("ok", true));
        ModelGateway gateway = () -> (history, tools, control) -> {
            int number = invocations.incrementAndGet();
            return calls(new ToolCall("call-" + number, LOOKUP, "{\"query\":\"TCP " + number + "\"}"));
        };

        AgentResult result = execute(gateway, registry, new Limits(3, 8, Duration.ofSeconds(10)), REQUEST);

        assertThat(result).isEqualTo(new AgentResult(Status.FAILED, null, Failure.MODEL_BUDGET_EXCEEDED, 3, 2));
    }

    @Test
    void stopsIdenticalToolInvocationsEvenWithNewCallIds() {
        var invocations = new AtomicInteger();
        var reads = new AtomicInteger();
        var registry = registry(userId -> JSON.createObjectNode().put("read", reads.incrementAndGet()));
        ModelGateway gateway = () -> (history, tools, control) ->
                calls(new ToolCall("call-" + invocations.incrementAndGet(), LOOKUP, VALID_ARGUMENTS));

        AgentResult result = execute(gateway, registry, Limits.defaults(), REQUEST);

        assertThat(result).isEqualTo(new AgentResult(Status.FAILED, null, Failure.TOOL_LOOP_DETECTED, 2, 1));
        assertThat(reads).hasValue(1);
    }

    @Test
    void deadlineAndCancellationPreventFurtherCalls() {
        var expired = new AtomicBoolean();
        Clock clock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return expired.get() ? Instant.EPOCH.plusSeconds(2) : Instant.EPOCH;
            }
        };
        var cancelled = new AtomicBoolean();
        ModelGateway gateway = () -> (history, tools, control) -> {
            expired.set(true);
            return calls(new ToolCall("call-1", LOOKUP, VALID_ARGUMENTS));
        };
        var registry = registry(userId -> {
            throw new AssertionError("Tool ran after deadline");
        });
        var executor = new AgentExecutor(gateway, registry, new Limits(2, 2, Duration.ofSeconds(1)), clock);

        assertThat(executor.execute(REQUEST, cancelled::get, event -> {}))
                .isEqualTo(new AgentResult(Status.FAILED, null, Failure.DEADLINE_EXCEEDED, 1, 0));

        expired.set(false);
        assertThat(executor.execute(REQUEST, cancelled::get, event -> {
            if (event.type() == EventType.MODEL_CALL) {
                cancelled.set(true);
            }
        })).isEqualTo(new AgentResult(Status.CANCELLED, null, null, 0, 0));
        assertThat(expired).isFalse();
    }

    @Test
    void modelCanContinueAfterSanitizedToolError() {
        var registry = registry(userId -> {
            throw new IllegalStateException("raw dependency detail");
        });
        ModelGateway gateway = () -> (history, tools, control) -> {
            if (history.size() == 1) {
                return calls(new ToolCall("call-1", LOOKUP, VALID_ARGUMENTS));
            }
            assertThat(history.get(2)).isEqualTo(new ToolResult("call-1", "{\"error\":\"TOOL_FAILED\"}"));
            return new Answer("课程资料暂时不可用。");
        };

        assertThat(execute(gateway, registry, Limits.defaults(), REQUEST).status()).isEqualTo(Status.SUCCEEDED);
    }

    private static AgentResult execute(ModelGateway gateway, ToolRegistry registry, Limits limits, AgentRequest request) {
        return new AgentExecutor(gateway, registry, limits).execute(request, () -> false, event -> {});
    }

    private static ToolCalls calls(ToolCall... calls) {
        return new ToolCalls(List.of(calls));
    }

    private static ToolRegistry registry(Function<String, JsonNode> read) {
        return new ToolRegistry(JSON, List.of(new ToolRegistry.ReadOnlyTool() {
            @Override
            public ToolRegistry.Definition definition() {
                return new ToolRegistry.Definition(LOOKUP, "查找课程资料", """
                        {"type":"object","properties":{"query":{"type":"string"}},
                        "required":["query"],"additionalProperties":false}
                        """);
            }

            @Override
            public boolean accepts(ObjectNode arguments) {
                return arguments.size() == 1 && arguments.path("query").isTextual();
            }

            @Override
            public JsonNode read(ObjectNode arguments, ExecutionContext context, RunControl control) {
                return read.apply(context.userId());
            }
        }));
    }
}
