package com.a3.multi_agent_backend.agent;

import java.util.List;

/** A provider adapter may retain protocol state in its per-run session. */
@FunctionalInterface
public interface ModelGateway {
    Session openSession();

    default Decision generateJson(List<Message> messages, RunControl control) {
        return openSession().next(messages, List.of(), control);
    }

    default String modelId() {
        return "unspecified";
    }

    /** Reads the adapter's local observations without making a provider request. */
    default Status status() {
        return Status.UNVERIFIED;
    }

    default Availability availability() {
        var status = status();
        return new Availability(status, status == Status.VERIFIED || status == Status.UNVERIFIED, null);
    }

    record Availability(Status status, boolean usable, String error) {}

    enum Status {
        NOT_CONFIGURED, UNVERIFIED, VERIFIED, UNAVAILABLE
    }

    @FunctionalInterface
    interface Session {
        /** Returns one complete decision, making at most one upstream request. */
        Decision next(List<Message> history, List<ToolRegistry.Definition> tools, RunControl control);
    }

    sealed interface Message permits SystemMessage, UserMessage, Answer, ToolCalls, ToolResult {
    }

    sealed interface Decision permits Answer, ToolCalls {
    }

    record SystemMessage(String content) implements Message {
    }

    record UserMessage(String content) implements Message {
    }

    record Answer(String content) implements Message, Decision {
    }

    record ToolCall(String id, String name, String argumentsJson) {
    }

    record ToolCalls(List<ToolCall> calls, String content) implements Message, Decision {
        public ToolCalls(List<ToolCall> calls) {
            this(calls, null);
        }

        public ToolCalls {
            calls = List.copyOf(calls);
        }
    }

    record ToolResult(String callId, String contentJson) implements Message {
    }

    /** Carries a safe application code without retaining provider response text. */
    final class GatewayException extends RuntimeException {
        private final AgentResult.Failure failure;

        public GatewayException(AgentResult.Failure failure) {
            super(failure.name());
            this.failure = failure;
        }

        public AgentResult.Failure failure() {
            return failure;
        }
    }
}
