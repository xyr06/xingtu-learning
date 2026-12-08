package com.a3.multi_agent_backend.agent;

import java.util.Objects;
import java.util.Set;

public record AgentRequest(String content, ExecutionContext context, String systemInstruction) {
    public AgentRequest(String content, ExecutionContext context) {
        this(content, context, null);
    }

    public AgentRequest {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("content is required");
        }
        Objects.requireNonNull(context, "context");
    }

    /** Constructed by the application from authenticated identity and authorized capabilities. */
    public record ExecutionContext(String userId, Set<String> allowedTools) {
        public ExecutionContext {
            if (userId == null || userId.isBlank()) {
                throw new IllegalArgumentException("userId is required");
            }
            allowedTools = Set.copyOf(allowedTools);
        }
    }
}
