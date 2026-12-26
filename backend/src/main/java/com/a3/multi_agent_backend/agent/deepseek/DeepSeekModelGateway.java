package com.a3.multi_agent_backend.agent.deepseek;

import com.a3.multi_agent_backend.agent.AgentResult.Failure;
import com.a3.multi_agent_backend.agent.ModelGateway;
import com.a3.multi_agent_backend.agent.RunControl;
import com.a3.multi_agent_backend.agent.ToolRegistry.Definition;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.micrometer.core.instrument.Metrics;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** DeepSeek Chat Completions adapter. Only completed decisions leave the adapter. */
@Component
public final class DeepSeekModelGateway implements ModelGateway {
    private static final String COMPLETIONS_PATH = "/chat/completions";
    private static final int MAX_OUTPUT_TOKENS = 1_024;
    private static final int THINKING_OUTPUT_TOKENS = 4_096;
    private static final Duration MAX_CALL_TIME = Duration.ofSeconds(30);

    private final ObjectMapper json;
    private final ObjectReader reader;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final boolean sessionThinking;
    private final boolean sessionStreaming;
    private volatile Availability observed = new Availability(Status.UNVERIFIED, true, null);

    public DeepSeekModelGateway(ObjectMapper json, String baseUrl, String apiKey, String model) {
        this(json, baseUrl, apiKey, model, false, false);
    }

    @Autowired
    public DeepSeekModelGateway(ObjectMapper json,
                                @Value("${model.deepseek.base-url:https://api.deepseek.com}") String baseUrl,
                                @Value("${model.deepseek.api-key:}") String apiKey,
                                @Value("${agent.native.deepseek.model:deepseek-flash}") String model,
                                @Value("${agent.native.deepseek.session-thinking:false}") boolean sessionThinking,
                                @Value("${agent.native.deepseek.session-streaming:false}") boolean sessionStreaming) {
        this.json = json;
        this.reader = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
        this.baseUrl = baseUrl.strip();
        this.apiKey = apiKey.strip();
        this.model = model.strip();
        this.sessionThinking = sessionThinking;
        this.sessionStreaming = sessionStreaming;
    }

    @Override
    public Session openSession() {
        URI endpoint = configuredEndpoint();
        Map<Message, String> reasoning = new IdentityHashMap<>();
        return (history, tools, control) -> complete(endpoint, history, tools, control, false,
                sessionThinking, sessionStreaming, reasoning);
    }

    @Override
    public Decision generateJson(List<Message> messages, RunControl control) {
        return complete(configuredEndpoint(), messages, List.of(), control, true, false, false, Map.of());
    }

    @Override
    public String modelId() {
        return model;
    }

    @Override
    public Status status() {
        return availability().status();
    }

    @Override
    public Availability availability() {
        if (!hasConfiguration()) {
            return new Availability(Status.NOT_CONFIGURED, false, Failure.MODEL_NOT_CONFIGURED.name());
        }
        try {
            endpoint();
        } catch (GatewayException invalid) {
            return new Availability(Status.NOT_CONFIGURED, false, invalid.failure().name());
        }
        return observed;
    }

    private boolean hasConfiguration() {
        return !baseUrl.isBlank() && !apiKey.isBlank() && !model.isBlank();
    }

    private URI configuredEndpoint() {
        if (!hasConfiguration()) {
            throw new GatewayException(Failure.MODEL_NOT_CONFIGURED);
        }
        return endpoint();
    }

    private Decision complete(URI endpoint, List<Message> history, List<Definition> tools, RunControl control,
                              boolean jsonOutput, boolean thinking, boolean streaming, Map<Message, String> reasoning) {
        ObjectNode payload = json.createObjectNode()
                .put("model", model).put("max_tokens", thinking ? THINKING_OUTPUT_TOKENS : MAX_OUTPUT_TOKENS)
                .put("stream", streaming);
        payload.putObject("thinking").put("type", thinking ? "enabled" : "disabled");
        if (thinking) {
            payload.put("reasoning_effort", "low");
        }
        if (streaming) {
            payload.putObject("stream_options").put("include_usage", true);
        }
        if (jsonOutput) {
            payload.putObject("response_format").put("type", "json_object");
        }
        var messages = payload.putArray("messages");
        boolean echoReasoning = thinking && !tools.isEmpty();
        for (Message message : history) {
            ObjectNode encoded = encode(message);
            if (echoReasoning && (message instanceof ToolCalls || message instanceof Answer)) {
                if (!reasoning.containsKey(message)) {
                    throw new GatewayException(Failure.INVALID_MODEL_RESPONSE);
                }
                encoded.put("reasoning_content", reasoning.get(message));
            }
            messages.add(encoded);
        }
        if (!tools.isEmpty()) {
            var definitions = payload.putArray("tools");
            for (Definition tool : tools) {
                var function = definitions.addObject().put("type", "function").putObject("function");
                function.put("name", tool.name()).put("description", tool.description());
                function.set("parameters", parse(tool.inputSchemaJson(), Failure.MODEL_FAILED));
            }
        }

        Duration remaining = control.remainingTime();
        Duration timeout = remaining.compareTo(MAX_CALL_TIME) < 0 ? remaining : MAX_CALL_TIME;
        if (timeout.isZero() || control.isCancelled()) {
            throw new GatewayException(Failure.MODEL_TIMEOUT);
        }
        String requestBody = payload.toString();
        long started = System.nanoTime();
        String outcome = "interrupted";
        try {
            var response = com.a3.multi_agent_backend.agent.ModelHttpRetry.exchange(timeout, control::isCancelled,
                    attempt -> exchange(HttpRequest.newBuilder(endpoint).timeout(attempt)
                            .header("Authorization", "Bearer " + apiKey)
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(requestBody)).build(), attempt, control),
                    error -> error instanceof GatewayException failure && failure.failure() == Failure.MODEL_TIMEOUT);
            if (response.statusCode() == 200) {
                if (streaming && !response.headers().firstValue("Content-Type").orElse("")
                        .toLowerCase(java.util.Locale.ROOT).startsWith("text/event-stream")) {
                    throw new GatewayException(Failure.INVALID_MODEL_RESPONSE);
                }
                JsonNode body = streaming ? new DeepSeekCompletionStream(json, reader).assemble(response.body())
                        : parse(response.body(), Failure.INVALID_MODEL_RESPONSE);
                recordTokens(body.path("usage"), "prompt_tokens", "input");
                recordTokens(body.path("usage"), "completion_tokens", "output");
                Decision result = decode(body);
                if (echoReasoning && result instanceof Message message) {
                    var detail = body.path("choices").path(0).path("message").path("reasoning_content");
                    if (!detail.isTextual()) {
                        throw new GatewayException(Failure.INVALID_MODEL_RESPONSE);
                    }
                    reasoning.put(message, detail.textValue());
                }
                observed = new Availability(Status.VERIFIED, true, null);
                outcome = "completed";
                return result;
            }
            if (com.a3.multi_agent_backend.agent.credential.DeepSeekModelProbe.modelFailure(response.statusCode(), response.body())) {
                throw new GatewayException(Failure.MODEL_UNAVAILABLE);
            }
            throw new GatewayException(switch (response.statusCode()) {
                case 401, 403 -> Failure.MODEL_UNAUTHORIZED;
                case 429 -> Failure.MODEL_RATE_LIMITED;
                case 408, 504 -> Failure.MODEL_TIMEOUT;
                default -> Failure.MODEL_FAILED;
            });
        } catch (GatewayException failure) {
            if (!control.isCancelled()) {
                observed = new Availability(Status.UNAVAILABLE, false, failure.failure().name());
            }
            outcome = failure.failure().name().toLowerCase(java.util.Locale.ROOT);
            throw failure;
        } finally {
            Metrics.timer("agent.model.request", "provider", "deepseek", "outcome", outcome)
                    .record(System.nanoTime() - started, TimeUnit.NANOSECONDS);
        }
    }

    private static void recordTokens(JsonNode usage, String field, String direction) {
        JsonNode count = usage.path(field);
        if (count.isIntegralNumber() && count.canConvertToInt() && count.intValue() > 0) {
            Metrics.counter("agent.model.tokens", "provider", "deepseek", "direction", direction)
                    .increment(count.intValue());
        }
    }

    private HttpResponse<String> exchange(HttpRequest request, Duration timeout, RunControl control) {
        long deadline = System.nanoTime() + timeout.toNanos();
        var pending = http.sendAsync(request, ignored -> new BoundedCompletionBody());
        try {
            while (!control.isCancelled()) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0 || control.remainingTime().isZero()) {
                    break;
                }
                try {
                    return pending.get(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(100)), TimeUnit.NANOSECONDS);
                } catch (TimeoutException ignored) {
                    // Poll for cancellation while waiting for the complete response.
                }
            }
            throw new GatewayException(Failure.MODEL_TIMEOUT);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new GatewayException(Failure.MODEL_TIMEOUT);
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof GatewayException gatewayFailure) {
                throw gatewayFailure;
            }
            if (exception.getCause() instanceof HttpTimeoutException) {
                throw new GatewayException(Failure.MODEL_TIMEOUT);
            }
            throw new GatewayException(exception.getCause() instanceof java.io.IOException
                    ? Failure.MODEL_UNREACHABLE : Failure.MODEL_FAILED);
        } finally {
            pending.cancel(true);
        }
    }

    private ObjectNode encode(Message message) {
        ObjectNode encoded = json.createObjectNode();
        if (message instanceof SystemMessage system) {
            return encoded.put("role", "system").put("content", system.content());
        }
        if (message instanceof UserMessage user) {
            return encoded.put("role", "user").put("content", user.content());
        }
        if (message instanceof ToolResult result) {
            return encoded.put("role", "tool").put("tool_call_id", result.callId()).put("content", result.contentJson());
        }
        if (message instanceof Answer answer) {
            return encoded.put("role", "assistant").put("content", answer.content());
        }
        var assistant = (ToolCalls) message;
        encoded.put("role", "assistant").put("content", assistant.content());
        var calls = encoded.putArray("tool_calls");
        for (ToolCall call : assistant.calls()) {
            var function = calls.addObject().put("id", call.id()).put("type", "function").putObject("function");
            function.put("name", call.name()).put("arguments", call.argumentsJson());
        }
        return encoded;
    }

    private Decision decode(JsonNode body) {
        JsonNode choice = body.path("choices").path(0);
        JsonNode message = choice.path("message");
        if (!"assistant".equals(message.path("role").asText())) {
            throw new GatewayException(Failure.INVALID_MODEL_RESPONSE);
        }
        String finish = choice.path("finish_reason").asText();
        JsonNode calls = message.path("tool_calls");
        JsonNode content = message.path("content");
        if ("stop".equals(finish) && (calls.isMissingNode() || calls.isNull() || (calls.isArray() && calls.isEmpty()))
                && content.isTextual() && !content.textValue().isBlank()) {
            return new Answer(content.textValue());
        }
        if (!"tool_calls".equals(finish) || !calls.isArray() || calls.isEmpty()) {
            throw new GatewayException(Failure.INVALID_MODEL_RESPONSE);
        }
        List<ToolCall> decoded = new ArrayList<>();
        for (JsonNode call : calls) {
            JsonNode function = call.path("function");
            if (!"function".equals(call.path("type").asText()) || !call.path("id").isTextual()
                    || !function.path("name").isTextual() || !function.path("arguments").isTextual()) {
                throw new GatewayException(Failure.INVALID_MODEL_RESPONSE);
            }
            decoded.add(new ToolCall(call.path("id").textValue(), function.path("name").textValue(),
                    function.path("arguments").textValue()));
        }
        return new ToolCalls(decoded, content.textValue());
    }

    private JsonNode parse(String raw, Failure malformed) {
        try {
            JsonNode parsed = reader.readTree(raw);
            if (parsed != null && parsed.isObject()) {
                return parsed;
            }
        } catch (JsonProcessingException exception) {
            throw new GatewayException(malformed);
        }
        throw new GatewayException(malformed);
    }

    private URI endpoint() {
        try {
            String trimmed = baseUrl.replaceAll("/+$", "");
            URI uri = URI.create(trimmed.endsWith(COMPLETIONS_PATH) ? trimmed : trimmed + COMPLETIONS_PATH);
            boolean localHttp = "http".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && Set.of("localhost", "127.0.0.1", "[::1]").contains(uri.getHost());
            if (uri.getHost() != null && uri.getRawUserInfo() == null && uri.getRawQuery() == null
                    && uri.getRawFragment() == null && ("https".equalsIgnoreCase(uri.getScheme()) || localHttp)) {
                return uri;
            }
        } catch (IllegalArgumentException ignored) {
            // Keep configured URLs and secrets out of failure messages.
        }
        throw new GatewayException(Failure.MODEL_NOT_CONFIGURED);
    }
}
