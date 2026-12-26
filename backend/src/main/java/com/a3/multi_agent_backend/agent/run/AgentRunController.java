package com.a3.multi_agent_backend.agent.run;

import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog;
import com.a3.multi_agent_backend.agent.verification.QaCitationAccess;
import com.a3.multi_agent_backend.agent.planning.NativeStudyPlanner;
import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.service.ContentSafetyService;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@RestController
@RequestMapping("/agent/runs")
public class AgentRunController {
    private final AgentRunStore store;
    private final ContentSafetyService safety;
    private final PublicCourseCatalog catalog;
    private final QaCitationAccess citations;
    private final NativeStudyPlanner planner;
    private final ScheduledExecutorService events;
    private final com.a3.multi_agent_backend.agent.credential.AgentModelConfigService modelConfigs;

    public AgentRunController(AgentRunStore store, ContentSafetyService safety, PublicCourseCatalog catalog,
                              QaCitationAccess citations,
                              NativeStudyPlanner planner,
                              com.a3.multi_agent_backend.agent.credential.AgentModelConfigService modelConfigs,
                              @Qualifier("chatStreamHeartbeatExecutor") ScheduledExecutorService events) {
        this.store = store;
        this.safety = safety;
        this.catalog = catalog;
        this.citations = citations;
        this.planner = planner;
        this.modelConfigs = modelConfigs;
        this.events = events;
    }

    @PostMapping
    public ResponseEntity<BaseResponse<AgentRun.View>> create(@Valid @RequestBody AgentRun.Create request) {
        String owner = currentUser();
        modelConfigs.requireEnabled(owner);
        var checked = safety.checkInput(request.message());
        if (!checked.allowed()) {
            throw new BusinessException(ErrorCode.FORBIDDEN_ERROR.getCode(), checked.message());
        }
        var safe = new AgentRun.Create(request.clientRequestId().strip(),
                request.sessionId() == null || request.sessionId().isBlank() ? null : request.sessionId().strip(),
                checked.safeText().strip(), request.courseId(), request.mode(), request.targetTaskId(),
                safePlanning(request.planning()));
        if (safe.mode() != null && safe.mode().requiresTask()
                && (safe.targetTaskId() == null || safe.targetTaskId().isBlank())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请指定已确认的阶段任务");
        }
        return ResponseEntity.accepted().body(ResultUtils.success(visible(store.create(owner, safe)), "已受理"));
    }

    @GetMapping("/{runId}")
    public BaseResponse<AgentRun.View> get(@PathVariable String runId) {
        return ResultUtils.success(visible(store.get(currentUser(), runId)), "查询成功");
    }

    @GetMapping
    public BaseResponse<List<AgentRun.Activity>> list() {
        return ResultUtils.success(store.list(currentUser()), "查询成功");
    }

    @GetMapping("/{runId}/timeline")
    public BaseResponse<AgentRun.Trace> timeline(@PathVariable String runId,
                                               @RequestParam(defaultValue = "0") long after) {
        return ResultUtils.success(store.trace(currentUser(), runId, after), "查询成功");
    }

    @PostMapping("/{runId}/input")
    public BaseResponse<AgentRun.View> input(@PathVariable String runId, @Valid @RequestBody AgentRun.Input input) {
        String owner = currentUser();
        modelConfigs.requireEnabled(owner);
        if (store.get(owner, runId).status() == AgentRun.Status.WAITING_INPUT && input.courseId() != null) {
            catalog.require(input.courseId());
        }
        var safe = new AgentRun.Input(input.questionId(), input.expectedVersion(), input.courseId(),
                safePlanning(input.planning()), input.mode(), input.targetTaskId());
        return ResultUtils.success(visible(store.resume(owner, runId, safe)), "输入已受理");
    }

    @PostMapping("/{runId}/confirm")
    public BaseResponse<AgentRun.View> confirm(@PathVariable String runId, @Valid @RequestBody AgentRun.Confirm input) {
        modelConfigs.requireEnabled();
        return ResultUtils.success(visible(store.confirm(currentUser(), runId, input, planner::confirm)), "操作成功");
    }

    private AgentRun.Planning safePlanning(AgentRun.Planning input) {
        return input == null ? null : new AgentRun.Planning(safeText(input.goal()), safeText(input.foundation()),
                input.deadline(), input.dailyMinutes(), input.startDate(), input.weekendMinutes(),
                input.weakPoints() == null ? null : input.weakPoints().stream().map(this::safeText).toList(),
                input.preferences() == null ? null : input.preferences().stream().map(this::safeText).toList(),
                input.reviewMove(), safeText(input.learningHistory()), safeText(input.availableSlots()), safeText(input.courseName()))
                .withSchedule(input.examDate(), input.weekdaysOnly());
    }

    private String safeText(String text) {
        if (text == null) {
            return null;
        }
        var checked = safety.checkInput(text.strip());
        if (!checked.allowed()) {
            throw new BusinessException(ErrorCode.FORBIDDEN_ERROR.getCode(), checked.message());
        }
        return checked.safeText();
    }

    @PostMapping("/{runId}/cancel")
    public BaseResponse<AgentRun.View> cancel(@PathVariable String runId) {
        return ResultUtils.success(visible(store.cancel(currentUser(), runId)), "操作成功");
    }

    @DeleteMapping("/{runId}")
    public BaseResponse<Boolean> delete(@PathVariable String runId) {
        store.delete(currentUser(), runId);
        return ResultUtils.success(true, "任务已删除");
    }

    private AgentRun.View visible(AgentRun.View run) {
        var result = citations.visibleRun(currentUser(), run.result());
        if (result == run.result()) {
            return run;
        }
        return new AgentRun.View(run.runId(), run.sessionId(), run.status(), run.version(), run.lastEventSeq(),
                run.attempts(), run.expiresAt(), run.nextAction(), result, run.error(), run.historyCleared());
    }

    @GetMapping(value = "/{runId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@PathVariable String runId, @RequestParam(defaultValue = "0") long after,
                             @RequestHeader(name = "Last-Event-ID", required = false) String lastEventId,
                             HttpServletResponse response) {
        String owner = currentUser();
        long cursor = Math.max(after, cursor(lastEventId));
        var run = store.get(owner, runId);
        if (after < 0 || cursor > run.lastEventSeq()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "事件游标无效");
        }
        if (run.historyCleared()) {
            response.setStatus(HttpServletResponse.SC_NO_CONTENT);
            return null;
        }
        response.addHeader(HttpHeaders.CACHE_CONTROL, "no-transform");
        response.setHeader("X-Accel-Buffering", "no");
        var emitter = new SseEmitter(TimeUnit.SECONDS.toMillis(25));
        var subscription = new EventSubscription(store, owner, runId, cursor, emitter);
        emitter.onCompletion(subscription::close);
        emitter.onTimeout(() -> {
            subscription.close();
            emitter.complete();
        });
        emitter.onError(error -> subscription.close());
        subscription.start(events);
        return emitter;
    }

    private static long cursor(String lastEventId) {
        if (lastEventId == null || lastEventId.isBlank()) {
            return 0;
        }
        try {
            long number = Long.parseLong(lastEventId);
            if (number >= 0) {
                return number;
            }
        } catch (NumberFormatException ignored) {
        }
        throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "事件游标无效");
    }

    private static String currentUser() {
        Map<String, Object> claims = ThreadLocalUtil.get();
        if (claims == null || claims.get("id") == null || claims.get("id").toString().isBlank()) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR.getCode(), "请先登录");
        }
        return claims.get("id").toString();
    }

    private static final class EventSubscription {
        private final AgentRunStore store;
        private final String owner;
        private final String runId;
        private final SseEmitter emitter;
        private final AtomicBoolean closed = new AtomicBoolean();
        private final AtomicReference<ScheduledFuture<?>> future = new AtomicReference<>();
        private long cursor;

        private EventSubscription(AgentRunStore store, String owner, String runId, long cursor, SseEmitter emitter) {
            this.store = store;
            this.owner = owner;
            this.runId = runId;
            this.cursor = cursor;
            this.emitter = emitter;
        }

        private void start(ScheduledExecutorService executor) {
            future.set(executor.scheduleWithFixedDelay(this::poll, 0, 200, TimeUnit.MILLISECONDS));
            if (closed.get()) {
                close();
            }
        }

        private void poll() {
            if (closed.get()) {
                return;
            }
            try {
                for (AgentRun.Event event : store.events(owner, runId, cursor)) {
                    emitter.send(SseEmitter.event().id(Long.toString(event.eventSeq()))
                            .name(event.type()).data(event, MediaType.APPLICATION_JSON));
                    cursor = event.eventSeq();
                }
                var run = store.get(owner, runId);
                if (run.historyCleared() || ((run.status().terminal() || run.status() == AgentRun.Status.WAITING_INPUT
                        || run.status() == AgentRun.Status.WAITING_CONFIRMATION)
                        && cursor >= run.lastEventSeq())) {
                    close();
                    emitter.complete();
                }
            } catch (IOException | IllegalStateException | BusinessException error) {
                close();
                emitter.complete();
            }
        }

        private void close() {
            closed.set(true);
            ScheduledFuture<?> task = future.get();
            if (task != null) {
                task.cancel(false);
            }
        }
    }
}
