package com.a3.multi_agent_backend.agent.run;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class AgentRunHistoryRetention {
    private static final Logger LOG = LoggerFactory.getLogger(AgentRunHistoryRetention.class);
    private final AgentRunStore store;
    private final int retentionDays;
    private volatile boolean ready;

    AgentRunHistoryRetention(AgentRunStore store, @Value("${agent.runtime.history-retention-days:30}") int retentionDays) {
        if (retentionDays < 0) throw new IllegalArgumentException("Agent history retention days must be non-negative");
        this.store = store;
        this.retentionDays = retentionDays;
    }

    @EventListener(ApplicationReadyEvent.class)
    void ready() {
        ready = true;
    }

    @Scheduled(initialDelayString = "${agent.runtime.history-sweep-ms:60000}",
            fixedDelayString = "${agent.runtime.history-sweep-ms:60000}")
    void clearExpiredHistory() {
        if (!ready) return;
        store.clearExpiredDeletedRequests();
        if (retentionDays == 0) return;
        int cleared = store.clearExpiredHistory(retentionDays);
        if (cleared > 0) LOG.info("Cleared execution history for {} expired Agent runs", cleared);
    }
}
