package com.a3.multi_agent_backend.agent.deepseek;

import com.a3.multi_agent_backend.agent.AgentExecutor;
import com.a3.multi_agent_backend.agent.AgentRequest;
import com.a3.multi_agent_backend.agent.AgentRequest.ExecutionContext;
import com.a3.multi_agent_backend.agent.AgentResult;
import com.a3.multi_agent_backend.agent.AgentResult.Failure;
import com.a3.multi_agent_backend.agent.ModelGateway;
import com.a3.multi_agent_backend.agent.ModelGateway.GatewayException;
import com.a3.multi_agent_backend.agent.ModelGateway.ToolCalls;
import com.a3.multi_agent_backend.agent.ModelGateway.ToolResult;
import com.a3.multi_agent_backend.agent.ModelGateway.UserMessage;
import com.a3.multi_agent_backend.agent.RunControl;
import com.a3.multi_agent_backend.agent.ToolRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeepSeekModelGatewayTest {
    private static final String LOOKUP = "lookup";
    private static final AgentRequest REQUEST = new AgentRequest("请检索 TCP。",
            new ExecutionContext("tester", Set.of(LOOKUP)), "只根据检索资料回答。");
    private static final String TOOL_RESPONSE = """
            {"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":null,
            "tool_calls":[{"id":"call_1","type":"function","function":{"name":"lookup","arguments":"{}"}}]}}]}
            """;
    private static final String ANSWER_RESPONSE = """
            {"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":"依据 TCP-123 回答。"}}]}
            """;
    private final ObjectMapper json = new ObjectMapper();
    private final LinkedBlockingQueue<Response> responses = new LinkedBlockingQueue<>();
    private final LinkedBlockingQueue<Received> requests = new LinkedBlockingQueue<>();
    private final CountDownLatch releaseResponse = new CountDownLatch(1);
    private final CountDownLatch wrotePrefix = new CountDownLatch(1);
    private HttpServer server;
    private String baseUrl;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                requests.add(new Received(exchange.getRequestHeaders().getFirst("Authorization"),
                        json.readTree(exchange.getRequestBody())));
                Response response = responses.poll(10, TimeUnit.SECONDS);
                if (response == null) {
                    exchange.sendResponseHeaders(500, -1);
                    return;
                }
                if (response.waitForRelease()) {
                    releaseResponse.await(5, TimeUnit.SECONDS);
                }
                byte[] body = response.body().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", response.streaming() ? "text/event-stream" : "application/json");
                exchange.sendResponseHeaders(response.status(), response.streaming() ? 0 : body.length);
                if (response.pauseAt() > 0) {
                    exchange.getResponseBody().write(body, 0, response.pauseAt());
                    exchange.getResponseBody().flush();
                    wrotePrefix.countDown();
                    releaseResponse.await(5, TimeUnit.SECONDS);
                    exchange.getResponseBody().write(body, response.pauseAt(), body.length - response.pauseAt());
                } else {
                    exchange.getResponseBody().write(body);
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/";
    }

    @AfterEach
    void stopServer() {
        releaseResponse.countDown();
        server.stop(0);
    }

    @Test
    void sendsToolDefinitionAndReturnsMatchingToolResult() {
        responses.add(new Response(200, TOOL_RESPONSE, false));
        responses.add(new Response(200, ANSWER_RESPONSE, false));

        AgentResult result = execute("fixture-key", Duration.ofSeconds(5), () -> false);

        assertThat(result).isEqualTo(new AgentResult(AgentResult.Status.SUCCEEDED, "依据 TCP-123 回答。", null, 2, 1));
        Received first = requests.remove();
        assertThat(first.authorization()).isEqualTo("Bearer fixture-key");
        assertThat(first.body().at("/thinking/type").asText()).isEqualTo("disabled");
        assertThat(first.body().at("/messages/0/role").asText()).isEqualTo("system");
        assertThat(first.body().at("/tools/0/function/parameters/type").asText()).isEqualTo("object");
        JsonNode second = requests.remove().body();
        assertThat(second.at("/messages/2/tool_calls/0/id").asText()).isEqualTo("call_1");
        assertThat(second.at("/messages/3/tool_call_id").asText()).isEqualTo("call_1");
        assertThat(second.at("/messages/3/content").textValue()).isEqualTo("{\"sourceId\":\"TCP-123\"}");
        assertThat(requests).isEmpty();
    }

    @Test
    void mapsProviderFailuresWithoutRetryOrFallback() {
        responses.add(new Response(401, "untrusted provider text", false));
        responses.add(new Response(429, "untrusted provider text", false));
        responses.add(new Response(200, "{\"choices\":[]} trailing", false));
        Duration timeout = Duration.ofSeconds(5);

        assertThat(execute("fixture-key", timeout, () -> false).failure()).isEqualTo(Failure.MODEL_UNAUTHORIZED);
        assertThat(execute("fixture-key", timeout, () -> false).failure()).isEqualTo(Failure.MODEL_RATE_LIMITED);
        assertThat(execute("fixture-key", timeout, () -> false).failure()).isEqualTo(Failure.INVALID_MODEL_RESPONSE);
        assertThat(requests).hasSize(3);
        assertThat(execute("", timeout, () -> false))
                .isEqualTo(new AgentResult(AgentResult.Status.FAILED, null, Failure.MODEL_NOT_CONFIGURED, 0, 0));
        assertThat(requests).hasSize(3);
    }

    @Test
    void reportsObservedProviderStatusWithoutProbing() {
        var configured = new DeepSeekModelGateway(json, baseUrl, "fixture-key", "fixture-model");
        var missing = new DeepSeekModelGateway(json, baseUrl, "", "fixture-model");
        assertThat(missing.status()).isEqualTo(ModelGateway.Status.NOT_CONFIGURED);
        assertThat(configured.status()).isEqualTo(ModelGateway.Status.UNVERIFIED);
        assertThat(requests).isEmpty();

        responses.add(new Response(200, ANSWER_RESPONSE, false));
        var conversation = List.<ModelGateway.Message>of(new UserMessage("fixture"));
        var window = Duration.ofSeconds(5);
        configured.openSession().next(conversation, List.of(), new RunControl(window, () -> false));
        assertThat(configured.status()).isEqualTo(ModelGateway.Status.VERIFIED);
        assertThat(requests).hasSize(1);

        responses.add(new Response(401, "fixture response", false));
        assertThatThrownBy(() -> configured.openSession().next(conversation, List.of(), new RunControl(window, () -> false)))
                .isInstanceOfSatisfying(GatewayException.class,
                        failure -> assertThat(failure.failure()).isEqualTo(Failure.MODEL_UNAUTHORIZED));
        assertThat(configured.status()).isEqualTo(ModelGateway.Status.UNAVAILABLE);
        assertThat(configured.availability().error()).isEqualTo("MODEL_UNAUTHORIZED");
        assertThat(requests).hasSize(2);
    }

    @Test
    void assemblesToolsByIndexAndEchoesReasoningOnlyInsideOwningSession() throws Exception {
        var gateway = new DeepSeekModelGateway(json, baseUrl, "fixture-key", "fixture-model", true, true);
        var conversation = new java.util.ArrayList<ModelGateway.Message>(List.of(new UserMessage("fixture")));
        var tools = List.of(new ToolRegistry.Definition(LOOKUP, "Read fixture", "{\"type\":\"object\"}"));
        ObjectNode first = json.createObjectNode().put("role", "assistant").put("reasoning_content", "内部");
        var indexed = first.putArray("tool_calls");
        fragment(indexed.addObject(), 1, "call-1", LOOKUP, "{\"q\":");
        fragment(indexed.addObject(), 0, "call-0", LOOKUP, "{\"q\":");
        ObjectNode second = json.createObjectNode().put("reasoning_content", "标记");
        fragment(second.putArray("tool_calls").addObject(), 0, null, null, "\"甲\"}");
        ObjectNode third = json.createObjectNode();
        fragment(third.putArray("tool_calls").addObject(), 1, null, null, "\"乙\"}");
        String stream = chunk(first, null) + chunk(second, null) + chunk(third, "tool_calls") + "data: [DONE]\r\n\r\n";
        int boundary = stream.substring(0, stream.indexOf("甲")).getBytes(StandardCharsets.UTF_8).length + 1;
        responses.add(new Response(200, stream, false, true, boundary));
        responses.add(new Response(200, chunk(json.createObjectNode().put("reasoning_content", "仅协议")
                .put("content", "安全结果"), "stop") + "data: [DONE]\r\n\r\n", false, true, 0));

        var session = gateway.openSession();
        var run = CompletableFuture.supplyAsync(() -> session.next(conversation, tools, control()));
        assertThat(wrotePrefix.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(run).isNotDone();
        releaseResponse.countDown();
        var calls = (ToolCalls) run.get(5, TimeUnit.SECONDS);
        assertThat(calls.calls()).extracting(ModelGateway.ToolCall::id).containsExactly("call-0", "call-1");
        assertThat(calls.calls()).extracting(ModelGateway.ToolCall::argumentsJson).containsExactly("{\"q\":\"甲\"}", "{\"q\":\"乙\"}");
        assertThat(calls.content()).isNull();
        conversation.add(calls);
        conversation.add(new ToolResult("call-0", "{\"error\":\"TOOL_FAILED\"}"));
        conversation.add(new ToolResult("call-1", "{\"value\":\"fixture\"}"));

        assertThat(session.next(conversation, tools, control())).isEqualTo(new ModelGateway.Answer("安全结果"));
        assertThat(requests.remove().body().at("/thinking/type").asText()).isEqualTo("enabled");
        var continuation = requests.remove().body();
        assertThat(continuation.at("/messages/1/reasoning_content").asText()).isEqualTo("内部标记");
        assertThat(continuation.at("/messages/2/tool_call_id").asText()).isEqualTo("call-0");
        assertThat(continuation.at("/messages/3/tool_call_id").asText()).isEqualTo("call-1");
        assertThatThrownBy(() -> gateway.openSession().next(conversation, tools, control()))
                .isInstanceOfSatisfying(GatewayException.class,
                        failure -> assertThat(failure.failure()).isEqualTo(Failure.INVALID_MODEL_RESPONSE));
        assertThat(requests).isEmpty();
    }

    @Test
    void rejectsTruncatedToolStreamAndOversizedProtocolBodies() {
        var gateway = new DeepSeekModelGateway(json, baseUrl, "fixture-key", "fixture-model", false, true);
        var conversation = List.<ModelGateway.Message>of(new UserMessage("fixture"));
        ObjectNode delta = json.createObjectNode().put("role", "assistant");
        fragment(delta.putArray("tool_calls").addObject(), 0, "call-0", LOOKUP, "{}");
        responses.add(new Response(200, chunk(delta, "tool_calls"), false, true, 0));
        responses.add(new Response(200, " ".repeat(BoundedCompletionBody.MAX_BYTES + 1), false, true, 0));
        for (int attempt = 0; attempt < 2; attempt++) {
            assertThatThrownBy(() -> gateway.openSession().next(conversation, List.of(), control()))
                    .isInstanceOfSatisfying(GatewayException.class,
                            failure -> assertThat(failure.failure()).isEqualTo(Failure.INVALID_MODEL_RESPONSE));
        }
    }

    @Test
    void cancellingAFragmentedStreamDoesNotExecuteItsTool() throws Exception {
        var gateway = new DeepSeekModelGateway(json, baseUrl, "fixture-key", "fixture-model", false, true);
        ObjectNode delta = json.createObjectNode().put("role", "assistant");
        fragment(delta.putArray("tool_calls").addObject(), 0, "call-0", LOOKUP, "{");
        ObjectNode continuation = json.createObjectNode();
        fragment(continuation.putArray("tool_calls").addObject(), 0, null, null, "}");
        String prefix = chunk(delta, null);
        responses.add(new Response(200, prefix + chunk(continuation, "tool_calls") + "data: [DONE]\r\n\r\n",
                false, true, prefix.getBytes(StandardCharsets.UTF_8).length));
        var cancelled = new AtomicBoolean();
        var executor = new AgentExecutor(gateway, new ToolRegistry(json, List.of()), AgentExecutor.Limits.defaults());
        var pending = CompletableFuture.supplyAsync(() -> executor.execute(REQUEST, cancelled::get, ignored -> {}));

        assertThat(wrotePrefix.await(5, TimeUnit.SECONDS)).isTrue();
        cancelled.set(true);
        assertThat(pending.get(3, TimeUnit.SECONDS))
                .isEqualTo(new AgentResult(AgentResult.Status.CANCELLED, null, null, 1, 0));
    }

    private String chunk(ObjectNode delta, String finish) {
        var event = json.createObjectNode();
        var choice = event.putArray("choices").addObject().put("index", 0).put("finish_reason", finish);
        choice.set("delta", delta);
        return "data: " + event + "\r\n\r\n";
    }

    private static void fragment(ObjectNode tool, int index, String id, String name, String arguments) {
        tool.put("index", index);
        if (id != null) {
            tool.put("id", id).put("type", "function");
        }
        tool.putObject("function").put("name", name).put("arguments", arguments);
    }

    private static RunControl control() {
        return new RunControl(Duration.ofSeconds(5), () -> false);
    }

    @Test
    void abortsInFlightModelRequestWhenRunIsCancelled() throws Exception {
        responses.add(new Response(200, ANSWER_RESPONSE, true));
        var cancelled = new AtomicBoolean();
        var run = CompletableFuture.supplyAsync(() -> execute("fixture-key", Duration.ofSeconds(10), cancelled::get));

        assertThat(requests.poll(5, TimeUnit.SECONDS)).isNotNull();
        cancelled.set(true);

        assertThat(run.get(3, TimeUnit.SECONDS))
                .isEqualTo(new AgentResult(AgentResult.Status.CANCELLED, null, null, 1, 0));
    }

    @Test
    void runDeadlineBoundsAnInFlightRequest() throws Exception {
        responses.add(new Response(200, ANSWER_RESPONSE, true));
        var run = CompletableFuture.supplyAsync(() -> execute("fixture-key", Duration.ofSeconds(2), () -> false));

        assertThat(requests.poll(5, TimeUnit.SECONDS)).isNotNull();

        assertThat(run.get(4, TimeUnit.SECONDS))
                .isEqualTo(new AgentResult(AgentResult.Status.FAILED, null, Failure.DEADLINE_EXCEEDED, 1, 0));
    }

    private AgentResult execute(String key, Duration timeout, BooleanSupplier cancellation) {
        var gateway = new DeepSeekModelGateway(json, baseUrl, key, "fixture-model");
        var registry = new ToolRegistry(json, List.of(new ToolRegistry.ReadOnlyTool() {
            @Override
            public ToolRegistry.Definition definition() {
                return new ToolRegistry.Definition(LOOKUP, "Read fixture", "{\"type\":\"object\"}");
            }

            @Override
            public boolean accepts(ObjectNode arguments) {
                return arguments.isEmpty();
            }

            @Override
            public JsonNode read(ObjectNode arguments, ExecutionContext context, RunControl control) {
                return json.createObjectNode().put("sourceId", "TCP-123");
            }
        }));
        return new AgentExecutor(gateway, registry, new AgentExecutor.Limits(3, 2, timeout))
                .execute(REQUEST, cancellation, event -> {});
    }

    private record Response(int status, String body, boolean waitForRelease, boolean streaming, int pauseAt) {
        Response(int status, String body, boolean waitForRelease) {
            this(status, body, waitForRelease, false, 0);
        }
    }

    private record Received(String authorization, JsonNode body) {
    }
}
