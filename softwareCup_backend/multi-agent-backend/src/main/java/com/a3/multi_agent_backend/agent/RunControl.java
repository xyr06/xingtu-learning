package com.a3.multi_agent_backend.agent;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.function.BooleanSupplier;

public final class RunControl {
    private final Clock clock;
    private final Instant deadline;
    private final BooleanSupplier cancellation;

    public RunControl(Duration timeout, BooleanSupplier cancellation) {
        this(Clock.systemUTC(), timeout, cancellation);
    }

    RunControl(Clock clock, Duration timeout, BooleanSupplier cancellation) {
        this.clock = clock;
        this.deadline = clock.instant().plus(timeout);
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
    }

    public Duration remainingTime() {
        Duration left = Duration.between(clock.instant(), deadline);
        return left.isNegative() ? Duration.ZERO : left;
    }

    public boolean isCancelled() {
        return Thread.currentThread().isInterrupted() || cancellation.getAsBoolean();
    }
}
