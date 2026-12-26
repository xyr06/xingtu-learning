package com.a3.multi_agent_backend.service;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.model.dto.ChatSendDTO;
import com.a3.multi_agent_backend.model.vo.ChatMessageVO;
import com.a3.multi_agent_backend.model.vo.ChatSendVO;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Service
public class ChatStreamService {

    private static final long STREAM_TIMEOUT_MILLIS = TimeUnit.MINUTES.toMillis(10);
    private static final int DELTA_CODE_POINTS = 24;

    private final ChatService chatService;
    private final Executor streamExecutor;
    private final ScheduledExecutorService heartbeatExecutor;

    public ChatStreamService(ChatService chatService,
                             @Qualifier("chatStreamExecutor") Executor streamExecutor,
                             @Qualifier("chatStreamHeartbeatExecutor") ScheduledExecutorService heartbeatExecutor) {
        this.chatService = chatService;
        this.streamExecutor = streamExecutor;
        this.heartbeatExecutor = heartbeatExecutor;
    }

    /**
     * Opens an authenticated SSE stream while preserving the existing synchronous
     * chat transaction. Xingchen workflows currently return structured JSON as a
     * complete response, so progress is streamed while they run and the final
     * human-readable message is emitted in deltas before the structured result.
     */
    public SseEmitter streamMessage(ChatSendDTO chatSendDTO) {
        Map<String, Object> requestContext = copyCurrentRequestContext();
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MILLIS);
        AtomicBoolean closed = new AtomicBoolean(false);

        emitter.onCompletion(() -> closed.set(true));
        emitter.onTimeout(() -> {
            closed.set(true);
            emitter.complete();
        });
        emitter.onError(error -> closed.set(true));

        streamExecutor.execute(() -> runStream(chatSendDTO, requestContext, emitter, closed));
        return emitter;
    }

    private void runStream(ChatSendDTO chatSendDTO,
                           Map<String, Object> requestContext,
                           SseEmitter emitter,
                           AtomicBoolean closed) {
        long startedAt = System.currentTimeMillis();
        ScheduledFuture<?> heartbeat = null;
        ThreadLocalUtil.set(requestContext);
        try {
            sendStatus(emitter, closed, "accepted", "已收到请求，正在准备智能体上下文", 0);
            heartbeat = heartbeatExecutor.scheduleAtFixedRate(
                    () -> sendStatus(
                            emitter,
                            closed,
                            "processing",
                            "智能体正在分析并生成结果",
                            TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis() - startedAt)
                    ),
                    15,
                    15,
                    TimeUnit.SECONDS
            );

            ChatSendVO result = chatService.sendMessage(chatSendDTO, closed::get, stage -> {
                String message = switch (stage) {
                    case RETRIEVING -> "正在查找课程资料";
                    case GENERATING -> "正在根据课程资料整理答案";
                    case VERIFYING -> "正在逐条核验答案";
                    case REVISING -> "正在修订待核验内容";
                };
                sendStatus(emitter, closed, stage.name().toLowerCase(java.util.Locale.ROOT), message,
                        elapsedSeconds(startedAt));
            }, run -> sendEvent(emitter, closed, "run", Map.of("runId", run.runId(), "sessionId", run.sessionId(),
                    "status", run.status().name())));
            if (heartbeat != null) {
                heartbeat.cancel(false);
            }

            sendStatus(emitter, closed, "generating", "结果已生成，正在组织回复", elapsedSeconds(startedAt));
            ChatMessageVO assistantMessage = result.getAssistantMessage();
            String content = assistantMessage == null ? "" : assistantMessage.getContent();
            streamContent(emitter, closed, content);

            sendEvent(emitter, closed, "result", result);
            sendEvent(emitter, closed, "done", Map.of(
                    "success", true,
                    "elapsedSeconds", elapsedSeconds(startedAt)
            ));
            if (!closed.get()) {
                closed.set(true);
                emitter.complete();
            }
        } catch (BusinessException error) {
            sendStreamError(emitter, closed, error.getCode(), error.getMessage(), error.getData());
        } catch (Exception error) {
            log.error("Chat SSE stream failed, errorType={}", error.getClass().getSimpleName());
            sendStreamError(emitter, closed, ErrorCode.SYSTEM_ERROR.getCode(), "流式回复失败，请稍后重试", null);
        } finally {
            if (heartbeat != null) {
                heartbeat.cancel(false);
            }
            ThreadLocalUtil.remove();
        }
    }

    private void streamContent(SseEmitter emitter, AtomicBoolean closed, String content) {
        if (!StringUtils.hasText(content)) {
            return;
        }
        int[] codePoints = content.codePoints().toArray();
        for (int start = 0; start < codePoints.length && !closed.get(); start += DELTA_CODE_POINTS) {
            int length = Math.min(DELTA_CODE_POINTS, codePoints.length - start);
            String delta = new String(codePoints, start, length);
            sendEvent(emitter, closed, "delta", Map.of("content", delta));
        }
    }

    private void sendStatus(SseEmitter emitter,
                            AtomicBoolean closed,
                            String stage,
                            String message,
                            long elapsedSeconds) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("stage", stage);
        data.put("message", message);
        data.put("elapsedSeconds", elapsedSeconds);
        sendEvent(emitter, closed, "status", data);
    }

    private void sendStreamError(SseEmitter emitter, AtomicBoolean closed, int code, String message,
                                 Map<String, Object> details) {
        String safeMessage = StringUtils.hasText(message) ? message : "流式回复失败";
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", safeMessage);
        if (details != null) error.put("data", details);
        sendEvent(emitter, closed, "error", error);
        if (!closed.get()) {
            closed.set(true);
            emitter.complete();
        }
    }

    private void sendEvent(SseEmitter emitter, AtomicBoolean closed, String eventName, Object data) {
        if (closed.get()) {
            return;
        }
        try {
            emitter.send(SseEmitter.event()
                    .name(eventName)
                    .data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException error) {
            closed.set(true);
            log.debug("Chat SSE client disconnected while sending event {}", eventName, error);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> copyCurrentRequestContext() {
        Object context = ThreadLocalUtil.get();
        if (!(context instanceof Map<?, ?> contextMap)) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR);
        }
        return new LinkedHashMap<>((Map<String, Object>) contextMap);
    }

    private long elapsedSeconds(long startedAt) {
        return TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis() - startedAt);
    }
}
