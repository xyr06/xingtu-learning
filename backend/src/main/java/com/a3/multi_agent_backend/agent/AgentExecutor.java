package com.a3.multi_agent_backend.agent;

import com.a3.multi_agent_backend.agent.AgentResult.Failure;
import com.a3.multi_agent_backend.agent.AgentResult.Status;
import com.a3.multi_agent_backend.agent.ModelGateway.Answer;
import com.a3.multi_agent_backend.agent.ModelGateway.Decision;
import com.a3.multi_agent_backend.agent.ModelGateway.GatewayException;
import com.a3.multi_agent_backend.agent.ModelGateway.Message;
import com.a3.multi_agent_backend.agent.ModelGateway.SystemMessage;
import com.a3.multi_agent_backend.agent.ModelGateway.ToolCall;
import com.a3.multi_agent_backend.agent.ModelGateway.ToolCalls;
import com.a3.multi_agent_backend.agent.ModelGateway.ToolResult;
import com.a3.multi_agent_backend.agent.ModelGateway.UserMessage;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class AgentExecutor {
    private final ModelGateway gateway;
    private final ToolRegistry registry;
    private final Limits limits;
    private final Clock clock;

    public AgentExecutor(ModelGateway gateway, ToolRegistry registry, Limits limits) {
        this(gateway, registry, limits, Clock.systemUTC());
    }

    AgentExecutor(ModelGateway gateway, ToolRegistry registry, Limits limits, Clock clock) {
        this.gateway = Objects.requireNonNull(gateway, "gateway");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.clock = clock;
    }

    public AgentResult execute(AgentRequest request, BooleanSupplier cancellation, Consumer<Event> events) {
        RunControl control = new RunControl(clock, limits.timeout(), cancellation);
        events.accept(new Event(EventType.ACCEPTED, 0, 0, null));
        AgentResult result = run(request, control, events);
        events.accept(new Event(EventType.valueOf(result.status().name()),
                result.modelCalls(), result.toolCalls(), result.failure()));
        return result;
    }

    private AgentResult run(AgentRequest request, RunControl control, Consumer<Event> events) {
        AgentResult stopped = stopped(control, 0, 0);
        if (stopped != null) {
            return stopped;
        }
        ModelGateway.Session session;
        try {
            session = Objects.requireNonNull(gateway.openSession());
        } catch (RuntimeException exception) {
            return modelFailure(exception, control, 0, 0);
        }

        List<Message> history = new ArrayList<>();
        if (request.systemInstruction() != null && !request.systemInstruction().isBlank()) {
            history.add(new SystemMessage(request.systemInstruction()));
        }
        history.add(new UserMessage(request.content()));
        List<ToolRegistry.Definition> tools = registry.availableTo(request.context());
        Set<String> usedCallIds = new HashSet<>();
        Set<ToolInvocation> attemptedInvocations = new HashSet<>();
        int modelCount = 0;
        int toolCount = 0;

        while (true) {
            stopped = stopped(control, modelCount, toolCount);
            if (stopped != null) {
                return stopped;
            }
            if (modelCount >= limits.maxModelCalls()) {
                return failed(Failure.MODEL_BUDGET_EXCEEDED, modelCount, toolCount);
            }
            events.accept(new Event(EventType.MODEL_CALL, modelCount, toolCount, null));
            stopped = stopped(control, modelCount, toolCount);
            if (stopped != null) {
                return stopped;
            }
            modelCount++;
            Decision decision;
            try {
                decision = session.next(List.copyOf(history), tools, control);
            } catch (RuntimeException exception) {
                return modelFailure(exception, control, modelCount, toolCount);
            }
            stopped = stopped(control, modelCount, toolCount);
            if (stopped != null) {
                return stopped;
            }
            if (decision instanceof Answer answer && answer.content() != null && !answer.content().isBlank()) {
                return new AgentResult(Status.SUCCEEDED, answer.content(), null, modelCount, toolCount);
            }
            if (!(decision instanceof ToolCalls batch) || batch.calls().isEmpty()) {
                return failed(Failure.INVALID_MODEL_RESPONSE, modelCount, toolCount);
            }
            if (modelCount >= limits.maxModelCalls()) {
                return failed(Failure.MODEL_BUDGET_EXCEEDED, modelCount, toolCount);
            }
            if (batch.calls().size() > limits.maxToolCalls() - toolCount) {
                return failed(Failure.TOOL_BUDGET_EXCEEDED, modelCount, toolCount);
            }
            for (ToolCall call : batch.calls()) {
                if (call.id() == null || call.id().isBlank() || call.name() == null || call.name().isBlank()
                        || !usedCallIds.add(call.id())) {
                    return failed(Failure.INVALID_MODEL_RESPONSE, modelCount, toolCount);
                }
            }
            for (ToolCall call : batch.calls()) {
                if (!attemptedInvocations.add(new ToolInvocation(call.name(), call.argumentsJson()))) {
                    return failed(Failure.TOOL_LOOP_DETECTED, modelCount, toolCount);
                }
            }
            history.add(batch);
            for (ToolCall call : batch.calls()) {
                events.accept(new Event(EventType.TOOL_CALL, modelCount, toolCount, null));
                stopped = stopped(control, modelCount, toolCount);
                if (stopped != null) {
                    return stopped;
                }
                toolCount++;
                String result = registry.invoke(call, request.context(), control);
                history.add(new ToolResult(call.id(), result));
            }
        }
    }

    private static AgentResult stopped(RunControl control, int modelCount, int toolCount) {
        if (control.isCancelled()) {
            return new AgentResult(Status.CANCELLED, null, null, modelCount, toolCount);
        }
        return control.remainingTime().isZero()
                ? failed(Failure.DEADLINE_EXCEEDED, modelCount, toolCount) : null;
    }

    private static AgentResult modelFailure(RuntimeException exception, RunControl control, int modelCount, int toolCount) {
        AgentResult stopped = stopped(control, modelCount, toolCount);
        Failure failure = exception instanceof GatewayException gatewayException
                ? gatewayException.failure() : Failure.MODEL_FAILED;
        return stopped != null ? stopped : failed(failure, modelCount, toolCount);
    }

    private static AgentResult failed(Failure failure, int modelCount, int toolCount) {
        return new AgentResult(Status.FAILED, null, failure, modelCount, toolCount);
    }

    private record ToolInvocation(String name, String argumentsJson) {
    }

    public record Limits(int maxModelCalls, int maxToolCalls, Duration timeout) {
        public static Limits defaults() {
            return new Limits(8, 8, Duration.ofSeconds(120));
        }

        public Limits {
            if (maxModelCalls < 1 || maxToolCalls < 0 || timeout == null || timeout.isZero() || timeout.isNegative()) {
                throw new IllegalArgumentException("Invalid execution limits");
            }
        }
    }

    public record Event(EventType type, int completedModelCalls, int completedToolCalls, Failure failure) {
    }

    public enum EventType {
        ACCEPTED, MODEL_CALL, TOOL_CALL, SUCCEEDED, FAILED, CANCELLED
    }
}
