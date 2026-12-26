package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.agent.AgentEngineSelection;

import com.a3.multi_agent_backend.agent.run.AgentRunWorker;
import com.a3.multi_agent_backend.agent.run.AgentRunStore;
import com.a3.multi_agent_backend.agent.planning.NativeStudyPlanner;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog;
import com.a3.multi_agent_backend.agent.verification.NativeQuestionAnswering;
import com.a3.multi_agent_backend.agent.verification.QaAnswer;
import com.a3.multi_agent_backend.agent.verification.VerifiedCourseQa;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.service.ChatArtifactService;
import com.a3.multi_agent_backend.service.ContentSafetyService;
import com.a3.multi_agent_backend.service.LearningPathService;
import com.a3.multi_agent_backend.utils.JwtUtil;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

@ActiveProfiles("demo")
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "app.env-imports=optional:file:./.env.chat-delete-unused[.properties]",
        "agent.engine=native", "agent.runtime.worker-enabled=false"
})
class ChatSessionDeletionIntegrationTest {
    // Isolate orchestration from server configuration admission; model execution remains real or locally stubbed.
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private com.a3.multi_agent_backend.agent.credential.AgentModelConfigService modelAdmission;
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JwtUtil jwt;
    @Autowired private ObjectMapper json;
    @Autowired private ChatArtifactService artifacts;
    @Autowired private AgentRunStore store;
    @Autowired private PublicCourseCatalog catalog;
    @Autowired private VerifiedCourseQa verifier;
    @Autowired private ContentSafetyService safety;
    @Autowired private NativeStudyPlanner planner;
    @Autowired private ChatConversationContext conversationContext;
    @MockitoBean private NativeQuestionAnswering nativeQuestionAnswering;
    @MockitoBean private LearningPathService learningPaths;
    @MockitoSpyBean private AgentEngineSelection engine;
    private String owner;
    private String session;
    private String token;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.doNothing().when(modelAdmission).requireEnabled(org.mockito.ArgumentMatchers.anyString());
        org.mockito.Mockito.doNothing().when(modelAdmission).requireEnabled();
        owner = "chat-" + id().substring(0, 16);
        session = id();
        token = jwt.genToken(Map.of("id", owner));
        jdbc.update("INSERT INTO chat_session(id, user_id, title) VALUES (?, ?, '并发测试')", session, owner);
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM chat_artifact WHERE session_id = ?", session);
        jdbc.update("DELETE FROM chat_message WHERE session_id = ?", session);
        jdbc.update("DELETE FROM chat_session WHERE id = ?", session);
    }

    @Test
    void deletingSessionWhileAnswerIsInProgressDiscardsLateMessageAndCitation() throws Exception {
        Long course = jdbc.queryForObject(
                "SELECT id FROM course_knowledge_graph WHERE course_name = '计算机网络' AND course_version = 'v1'",
                Long.class);
        var providerStarted = new CountDownLatch(1);
        var finishProvider = new CountDownLatch(1);
        when(nativeQuestionAnswering.answer(anyString(), any(), anyString(), anyString(), any(), any())).thenAnswer(call ->
                awaitResult(providerStarted, finishProvider, () -> new QaAnswer("合成回复 [1]", "COURSE_MATERIAL", "SUPPORTED",
                        null, "EMPTY", null, List.of(Map.of("sourceId", "fixture", "excerpt", "合成摘要")), Map.of("passed", true))));
        var send = CompletableFuture.runAsync(() -> {
            try {
                mvc.perform(post("/chat/send").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsBytes(Map.of("mode", "learning_qa", "sessionId", session,
                                        "courseKnowledgeId", course, "content", "TCP 超时重传的作用是什么？"))))
                        .andExpect(jsonPath("$.code").value(404));
            } catch (Exception error) {
                throw new IllegalStateException(error);
            }
        });
        var worker = new AgentRunWorker(store, catalog, verifier, safety, planner, conversationContext, nativeQuestionAnswering);
        var processing = CompletableFuture.runAsync(() -> {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (System.nanoTime() < deadline && !Boolean.TRUE.equals(ReflectionTestUtils.invokeMethod(worker, "processNext"))) {
                java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(25));
            }
        });
        try {
            assertThat(providerStarted.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(chatMessages()).isEqualTo(1);
            String otherToken = jwt.genToken(Map.of("id", "other-chat-delete-reader"));
            mvc.perform(delete("/chat/sessions/{id}", session).header("Token", otherToken))
                    .andExpect(jsonPath("$.code").value(404));
            deleteWhileProviderIsPaused();
        } finally {
            finishProvider.countDown();
        }
        send.get(10, TimeUnit.SECONDS);
        processing.get(10, TimeUnit.SECONDS);
        assertNoSessionData();
    }

    @Test
    void deletingSessionWhileLegacyDailyDraftIsInProgressDiscardsItsLateArtifact() throws Exception {
        org.mockito.Mockito.doReturn(false).when(engine).nativeEngine();
        String path = id();
        String message = id();
        jdbc.update("""
                INSERT INTO chat_message(id, user_id, session_id, role, content) VALUES (?, ?, ?, 'assistant', 'path')
                """, message, owner, session);
        jdbc.update("""
                INSERT INTO chat_artifact(artifact_id, user_id, session_id, message_id,
                    artifact_type, operation_type, target_task_id, payload_json, status)
                VALUES (?, ?, ?, ?, 'path', 'build', 'test-task', '{}', 'imported')
                """, path, owner, session, message);
        var providerStarted = new CountDownLatch(1);
        var finishProvider = new CountDownLatch(1);
        when(learningPaths.generateDailyPlanDraft("test-task")).thenAnswer(call ->
                awaitResult(providerStarted, finishProvider, () -> Map.of("dailyPlans", List.of())));
        var generate = CompletableFuture.supplyAsync(() -> {
            ThreadLocalUtil.set(Map.of("id", owner));
            try {
                artifacts.generateDailyPlanDraft(path, "生成每日计划");
                throw new AssertionError("Deleted session accepted a late draft");
            } catch (BusinessException error) {
                return error.getCode();
            } finally {
                ThreadLocalUtil.remove();
            }
        });
        try {
            assertThat(providerStarted.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(chatMessages()).isEqualTo(2);
            deleteWhileProviderIsPaused();
        } finally {
            finishProvider.countDown();
        }
        assertThat(generate.get(10, TimeUnit.SECONDS)).isEqualTo(404);
        assertNoSessionData();
    }

    private void deleteWhileProviderIsPaused() throws Exception {
        CompletableFuture.runAsync(() -> {
            try {
                mvc.perform(delete("/chat/sessions/{id}", session).header("Token", token))
                        .andExpect(jsonPath("$.code").value(200));
            } catch (Exception error) {
                throw new IllegalStateException(error);
            }
        }).get(5, TimeUnit.SECONDS);
    }

    private static <T> T awaitResult(CountDownLatch entered, CountDownLatch released, Supplier<T> result)
            throws InterruptedException {
        entered.countDown();
        if (!released.await(15, TimeUnit.SECONDS)) throw new AssertionError("Timed out waiting to complete fixture");
        return result.get();
    }

    private long chatMessages() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM chat_message WHERE session_id = ?", Long.class, session);
    }

    private void assertNoSessionData() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_session WHERE id = ?", Long.class, session)).isZero();
        assertThat(chatMessages()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_artifact WHERE session_id = ?", Long.class, session))
                .isZero();
    }

    private static String id() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
