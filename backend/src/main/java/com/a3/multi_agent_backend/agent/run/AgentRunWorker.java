package com.a3.multi_agent_backend.agent.run;

import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog;
import com.a3.multi_agent_backend.agent.planning.NativeStudyPlanner;
import com.a3.multi_agent_backend.agent.planning.PlanningEnricher;
import com.a3.multi_agent_backend.agent.run.AgentRun.Mode;
import com.a3.multi_agent_backend.agent.run.AgentRun.Status;
import com.a3.multi_agent_backend.agent.run.AgentRunStore.Lease;
import com.a3.multi_agent_backend.agent.verification.VerifiedCourseQa;
import com.a3.multi_agent_backend.agent.verification.NativeQuestionAnswering;
import com.a3.multi_agent_backend.agent.verification.QaAnswer;
import org.springframework.beans.factory.annotation.Autowired;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.service.ContentSafetyService;
import com.a3.multi_agent_backend.service.impl.ChatConversationContext;
import io.micrometer.core.instrument.Metrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

@Component
@ConditionalOnProperty(name = "agent.runtime.worker-enabled", havingValue = "true", matchIfMissing = true)
public class AgentRunWorker {
    private static final Logger LOG = LoggerFactory.getLogger(AgentRunWorker.class);
    private final AgentRunStore store;
    private final PublicCourseCatalog catalog;
    private final VerifiedCourseQa qa;
    private final NativeQuestionAnswering nativeQa;
    private final PlanningEnricher planningEnricher;
    private final ContentSafetyService safety;
    private final NativeStudyPlanner planner;
    private final ChatConversationContext conversationContext;
    private volatile boolean ready;
    @Autowired private StarConversationAgent conversation;
    @org.springframework.beans.factory.annotation.Value("${agent.conversation.model-enabled:true}")
    private boolean modelConversation;

    AgentRunWorker(AgentRunStore store, PublicCourseCatalog catalog, VerifiedCourseQa qa,
                          ContentSafetyService safety, NativeStudyPlanner planner, ChatConversationContext conversationContext) {
        this(store, catalog, qa, safety, planner, conversationContext, null);
    }

    public AgentRunWorker(AgentRunStore store, PublicCourseCatalog catalog, VerifiedCourseQa qa,
                          ContentSafetyService safety, NativeStudyPlanner planner, ChatConversationContext conversationContext,
                          NativeQuestionAnswering nativeQa) {
        this(store, catalog, qa, safety, planner, conversationContext, nativeQa, null);
    }

    @Autowired
    public AgentRunWorker(AgentRunStore store, PublicCourseCatalog catalog, VerifiedCourseQa qa,
                          ContentSafetyService safety, NativeStudyPlanner planner, ChatConversationContext conversationContext,
                          NativeQuestionAnswering nativeQa, PlanningEnricher planningEnricher) {
        this.store = store;
        this.catalog = catalog;
        this.qa = qa;
        this.nativeQa = nativeQa;
        this.planningEnricher = planningEnricher;
        this.safety = safety;
        this.planner = planner;
        this.conversationContext = conversationContext;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        ready = true;
    }

    @Scheduled(fixedDelayString = "${agent.runtime.poll-ms:500}")
    public void poll() {
        if (ready) {
            processNext();
        }
    }

    boolean processNext() {
        Lease lease = store.claim();
        if (lease == null) {
            return false;
        }
        String mode = lease.input().mode().apiName();
        String outcome = "interrupted";
        long started = System.nanoTime();
        try {
            var input = lease.input();
            if (input.mode() == Mode.CHAT) {
                store.step(lease, "GUIDANCE");
                store.complete(lease, Status.SUCCEEDED, modelConversation
                        ? java.util.Map.of("answer",conversation.chat(lease.owner(),lease.sessionId(),input.message(),"无"))
                        : AgentGuidance.reply(input.message()), null);
                outcome = "completed";
                return true;
            }
            if (input.mode() != Mode.LEARNING_QA) {
                store.step(lease, "PLANNING");
                if(java.util.Set.of(Mode.LEARNING_PATH,Mode.PATH_UPDATE,Mode.DAILY_PLAN,Mode.FEEDBACK_ADJUSTMENT).contains(input.mode()))
                    planner.ensureCustomCourseOutline(lease.owner(),input.taskId(),input.mode());
                var draft = planner.prepare(lease.owner(), input.mode(), input.courseId(), input.taskId(), input.planning());
                if (planningEnricher != null) draft = planningEnricher.enrich(lease.owner(), draft, new Cancellation(store, lease));
                store.draftReady(lease, draft);
                outcome = "draft";
                return true;
            }
            var course = input.courseId() == null ? null : catalog.require(input.courseId());
            var prompt = conversationContext.prepare(lease.owner(), lease.sessionId(), input.message(), lease.createdAt(), null);
            if (course == null && !prompt.retrieval().equals(input.message())
                    && input.message().strip().matches("(?:那|那么|它|这个|这里|上面|刚才|双方|两边|前者|后者|再解释|具体|详细|展开|举个例子).*")) {
                Long recentCourse = store.recentChatCourse(lease.owner(), lease.sessionId());
                if (recentCourse != null) course = catalog.require(recentCourse);
            }
            if (nativeQa != null) {
                var answer = nativeQa.answer(lease.owner(), course, prompt.generation(), prompt.retrieval(),
                        new Cancellation(store, lease), stage -> store.step(lease, stage.name()));
                var safetyCheck = safety.checkOutput(answer.answer());
                if (!safetyCheck.allowed() || !answer.answer().equals(safetyCheck.safeText())) {
                    answer = QaAnswer.unavailable(safetyCheck.message(), "OUTPUT_BLOCKED", answer.materialStatus(), null);
                }
                boolean failed = "UNAVAILABLE".equals(answer.answerStatus());
                boolean cancelled = "CANCELLED".equals(answer.answerStatus());
                store.complete(lease, cancelled ? Status.CANCELLED : failed ? Status.FAILED : Status.SUCCEEDED,
                        answer, failed ? answer.answerErrorCode() : null);
                outcome = answer.answerStatus().toLowerCase(java.util.Locale.ROOT);
                return true;
            }
            var result = qa.answer(course, prompt.generation(), prompt.retrieval(), new Cancellation(store, lease),
                    stage -> store.step(lease, stage.name()));
            var checked = safety.checkOutput(result.answer());
            if (!checked.allowed() || !result.answer().equals(checked.safeText())) {
                store.complete(lease, Status.FAILED, null, "OUTPUT_BLOCKED");
                outcome = "output_blocked";
                return true;
            }
            String reason = String.valueOf(result.trust().getOrDefault("reason", ""));
            boolean failed = reason.startsWith("MODEL_") || "INVALID_MODEL_RESPONSE".equals(reason)
                    || "DEADLINE_EXCEEDED".equals(reason)
                    || "CANCELLED".equals(reason);
            store.complete(lease, failed ? Status.FAILED : Status.SUCCEEDED, result, failed ? reason : null);
            outcome = failed ? reason.toLowerCase(java.util.Locale.ROOT) : "completed";
        } catch (BusinessException unavailable) {
            boolean qaRun = lease.input().mode() == Mode.LEARNING_QA;
            store.complete(lease, Status.FAILED, qaRun ? null : java.util.Map.of("message", unavailable.getMessage()),
                    qaRun ? "COURSE_UNAVAILABLE" : "PLANNING_UNAVAILABLE");
            outcome = qaRun ? "course_unavailable" : "planning_unavailable";
        } catch (RuntimeException failure) {
            LOG.warn("Agent run {} failed with {}", lease.id(), failure.getClass().getSimpleName());
            store.complete(lease, Status.FAILED, null, "EXECUTION_FAILED");
            outcome = "execution_failed";
        } finally {
            long elapsed = System.nanoTime() - started;
            Metrics.timer("agent.run.attempt", "mode", mode, "outcome", outcome)
                    .record(elapsed, TimeUnit.NANOSECONDS);
            LOG.atInfo().addKeyValue("runId", lease.id()).addKeyValue("mode", mode)
                    .addKeyValue("outcome", outcome).addKeyValue("elapsedMs", TimeUnit.NANOSECONDS.toMillis(elapsed))
                    .log("Agent run attempt finished");
        }
        return true;
    }

    private static final class Cancellation implements BooleanSupplier {
        private final AgentRunStore store;
        private final Lease lease;
        private long lastChecked;
        private boolean cancelled;

        private Cancellation(AgentRunStore store, Lease lease) {
            this.store = store;
            this.lease = lease;
        }

        @Override
        public boolean getAsBoolean() {
            long now = System.nanoTime();
            if (!cancelled && (lastChecked == 0 || now - lastChecked >= TimeUnit.MILLISECONDS.toNanos(500))) {
                cancelled = !store.active(lease);
                lastChecked = now;
            }
            return cancelled;
        }
    }
}
