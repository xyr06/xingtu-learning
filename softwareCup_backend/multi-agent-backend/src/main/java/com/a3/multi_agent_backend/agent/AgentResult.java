package com.a3.multi_agent_backend.agent;

public record AgentResult(Status status, String answer, Failure failure, int modelCalls, int toolCalls) {
    public enum Status {
        SUCCEEDED, FAILED, CANCELLED
    }

    public enum Failure {
        MODEL_FAILED, MODEL_NOT_CONFIGURED, MODEL_UNAUTHORIZED, MODEL_UNAVAILABLE, MODEL_RATE_LIMITED, MODEL_TIMEOUT, MODEL_UNREACHABLE,
        INVALID_MODEL_RESPONSE, MODEL_BUDGET_EXCEEDED, TOOL_BUDGET_EXCEEDED, TOOL_LOOP_DETECTED, DEADLINE_EXCEEDED
    }
}
