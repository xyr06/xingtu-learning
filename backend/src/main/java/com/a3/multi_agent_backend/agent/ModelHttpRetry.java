package com.a3.multi_agent_backend.agent;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;

/** Preserves the caller's wall-clock deadline across transient HTTP failures. */
public final class ModelHttpRetry {
    private static final long MIN_ATTEMPT_MS = 75;

    private ModelHttpRetry() {}

    public static HttpResponse<String> exchange(Duration budget, BooleanSupplier cancelled,
                                                Function<Duration, HttpResponse<String>> send,
                                                Predicate<RuntimeException> timedOut) {
        int attempts = TransactionSynchronizationManager.isActualTransactionActive() ? 1 : 3;
        long deadline = System.nanoTime() + budget.toNanos();
        for (int attempt = 1; ; attempt++) {
            var remaining = Duration.ofNanos(Math.max(1, deadline - System.nanoTime()));
            var timeout = attempt < attempts && remaining.toMillis() >= 400 ? remaining.multipliedBy(3).dividedBy(4) : remaining;
            try {
                var response = send.apply(timeout);
                if (!switch (response.statusCode()) {
                    case 502, 503, 504 -> true;
                    default -> false;
                } || attempt == attempts || !backoff(deadline, attempt, cancelled)) return response;
            } catch (RuntimeException failure) {
                if (!timedOut.test(failure) || attempt == attempts || !backoff(deadline, attempt, cancelled)) throw failure;
            }
        }
    }

    private static boolean backoff(long deadline, int attempt, BooleanSupplier cancelled) {
        long pause = 120L * attempt;
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()
                || deadline - System.nanoTime() < Duration.ofMillis(pause + MIN_ATTEMPT_MS).toNanos()) return false;
        try {
            Thread.sleep(pause);
            return !cancelled.getAsBoolean() && deadline > System.nanoTime();
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
