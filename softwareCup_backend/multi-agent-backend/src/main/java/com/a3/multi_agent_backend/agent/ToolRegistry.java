package com.a3.multi_agent_backend.agent;

import com.a3.multi_agent_backend.agent.AgentRequest.ExecutionContext;
import com.a3.multi_agent_backend.agent.ModelGateway.ToolCall;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class ToolRegistry {
    private static final int MAX_ARGUMENT_CHARS = 16_384;
    private static final int MAX_RESULT_CHARS = 16_384;

    private final Map<String, ReadOnlyTool> tools;
    private final ObjectReader jsonReader;

    public ToolRegistry(ObjectMapper mapper, Collection<? extends ReadOnlyTool> tools) {
        this.jsonReader = mapper.reader()
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
        Map<String, ReadOnlyTool> registered = new LinkedHashMap<>();
        for (ReadOnlyTool tool : tools) {
            String name = tool.definition().name();
            if (registered.putIfAbsent(name, tool) != null) {
                throw new IllegalArgumentException("Duplicate tool: " + name);
            }
        }
        this.tools = Map.copyOf(registered);
    }

    List<Definition> availableTo(ExecutionContext context) {
        return tools.keySet().stream()
                .filter(context.allowedTools()::contains)
                .sorted()
                .map(name -> tools.get(name).definition())
                .toList();
    }

    String invoke(ToolCall call, ExecutionContext context, RunControl control) {
        ReadOnlyTool tool = tools.get(call.name());
        if (tool == null || !context.allowedTools().contains(call.name())) {
            return toolError("TOOL_NOT_AVAILABLE");
        }
        String rawArguments = call.argumentsJson();
        if (rawArguments == null || rawArguments.length() > MAX_ARGUMENT_CHARS) {
            return toolError("INVALID_ARGUMENT");
        }
        try {
            if (!(jsonReader.readTree(rawArguments) instanceof ObjectNode arguments) || !tool.accepts(arguments)) {
                return toolError("INVALID_ARGUMENT");
            }
            JsonNode result = tool.read(arguments, context, control);
            if (result == null) {
                return toolError("TOOL_FAILED");
            }
            String output = result.toString();
            return output.length() <= MAX_RESULT_CHARS ? output : toolError("RESULT_TOO_LARGE");
        } catch (JsonProcessingException exception) {
            return toolError("INVALID_ARGUMENT");
        } catch (RuntimeException exception) {
            return toolError("TOOL_FAILED");
        }
    }

    private static String toolError(String code) {
        return "{\"error\":\"" + code + "\"}";
    }

    public record Definition(String name, String description, String inputSchemaJson) {
        public Definition {
            if (name == null || !name.matches("[a-zA-Z0-9_-]{1,64}")) {
                throw new IllegalArgumentException("Invalid tool name");
            }
            Objects.requireNonNull(description, "description");
            Objects.requireNonNull(inputSchemaJson, "inputSchemaJson");
        }
    }

    public interface ReadOnlyTool {
        Definition definition();

        /** Validates the tool's declared input shape before read is called. */
        boolean accepts(ObjectNode arguments);

        /** Authorize the data lookup against context.userId(), then return structured data. */
        JsonNode read(ObjectNode arguments, ExecutionContext context, RunControl control);
    }
}
