package com.a3.multi_agent_backend.agent.deepseek;

import com.a3.multi_agent_backend.agent.AgentResult.Failure;
import com.a3.multi_agent_backend.agent.ModelGateway.GatewayException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;

import java.util.TreeMap;

/** Collects SSE deltas into the same shape as a complete chat response. */
final class DeepSeekCompletionStream {
    private final ObjectMapper json;
    private final ObjectReader reader;
    private final TreeMap<Integer, ToolDelta> tools = new TreeMap<>();
    private final StringBuilder text = new StringBuilder();
    private final StringBuilder reasoning = new StringBuilder();
    private JsonNode usage;
    private String finish;
    private boolean hasReasoning;
    private boolean done;

    DeepSeekCompletionStream(ObjectMapper json, ObjectReader reader) {
        this.json = json;
        this.reader = reader;
    }

    JsonNode assemble(String body) {
        StringBuilder data = new StringBuilder();
        var lines = body.lines().iterator();
        while (lines.hasNext()) {
            String line = lines.next();
            if (line.isEmpty()) {
                dispatch(data);
            } else if (line.startsWith("data:")) {
                if (!data.isEmpty()) {
                    data.append('\n');
                }
                String value = line.substring(5);
                data.append(value.startsWith(" ") ? value.substring(1) : value);
            }
        }
        dispatch(data);
        if (!done || finish == null) {
            throw malformed();
        }

        var complete = json.createObjectNode();
        if (usage != null) {
            complete.set("usage", usage);
        }
        var message = complete.putArray("choices").addObject().put("finish_reason", finish)
                .putObject("message").put("role", "assistant");
        if (text.isEmpty()) {
            message.putNull("content");
        } else {
            message.put("content", text.toString());
        }
        if (hasReasoning) {
            message.put("reasoning_content", reasoning.toString());
        }
        if (!tools.isEmpty()) {
            var calls = message.putArray("tool_calls");
            for (var entry : tools.entrySet()) {
                if (entry.getKey() != calls.size()) {
                    throw malformed();
                }
                var tool = entry.getValue();
                calls.addObject().put("id", tool.id.toString()).put("type", tool.type)
                        .putObject("function").put("name", tool.name.toString()).put("arguments", tool.arguments.toString());
            }
        }
        return complete;
    }

    private void dispatch(StringBuilder data) {
        if (data.isEmpty()) {
            return;
        }
        if (done) {
            throw malformed();
        }
        String event = data.toString();
        data.setLength(0);
        if ("[DONE]".equals(event)) {
            done = true;
            return;
        }
        try {
            JsonNode chunk = reader.readTree(event);
            if (chunk == null || !chunk.isObject()) {
                throw malformed();
            }
            JsonNode choices = chunk.path("choices");
            if (!choices.isArray() || choices.size() > 1) {
                throw malformed();
            }
            if (chunk.path("usage").isObject()) {
                usage = chunk.get("usage");
            }
            if (!choices.isEmpty()) {
                acceptChoice(choices.get(0));
            }
        } catch (JsonProcessingException error) {
            throw malformed();
        }
    }

    private void acceptChoice(JsonNode choice) {
        JsonNode index = choice.path("index");
        if (finish != null || !index.isIntegralNumber() || !index.canConvertToInt() || index.intValue() != 0) {
            throw malformed();
        }
        JsonNode delta = choice.path("delta");
        JsonNode role = delta.path("role");
        if (!role.isNull() && !role.isMissingNode() && !"assistant".equals(role.asText())) {
            throw malformed();
        }
        append(text, delta.path("content"));
        JsonNode detail = delta.path("reasoning_content");
        hasReasoning |= detail.isTextual();
        append(reasoning, detail);
        JsonNode fragments = delta.path("tool_calls");
        if (fragments.isArray()) {
            fragments.forEach(this::acceptTool);
        } else if (!fragments.isMissingNode() && !fragments.isNull()) {
            throw malformed();
        }
        if (choice.path("finish_reason").isTextual()) {
            finish = choice.get("finish_reason").textValue();
        }
    }

    private void acceptTool(JsonNode fragment) {
        JsonNode index = fragment.path("index");
        if (!index.isIntegralNumber() || !index.canConvertToInt() || index.intValue() < 0 || index.intValue() > 31) {
            throw malformed();
        }
        var tool = tools.computeIfAbsent(index.intValue(), ignored -> new ToolDelta());
        JsonNode type = fragment.path("type");
        if (type.isTextual()) {
            if (tool.type != null && !tool.type.equals(type.textValue())) {
                throw malformed();
            }
            tool.type = type.textValue();
        }
        append(tool.id, fragment.path("id"));
        append(tool.name, fragment.path("function").path("name"));
        append(tool.arguments, fragment.path("function").path("arguments"));
    }

    private static void append(StringBuilder target, JsonNode fragment) {
        if (fragment.isTextual()) {
            target.append(fragment.textValue());
        } else if (!fragment.isMissingNode() && !fragment.isNull()) {
            throw malformed();
        }
    }

    private static GatewayException malformed() {
        return new GatewayException(Failure.INVALID_MODEL_RESPONSE);
    }

    private static final class ToolDelta {
        private final StringBuilder id = new StringBuilder();
        private final StringBuilder name = new StringBuilder();
        private final StringBuilder arguments = new StringBuilder();
        private String type;
    }
}
