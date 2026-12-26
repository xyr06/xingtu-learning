package com.a3.multi_agent_backend.agent.run;

import com.a3.multi_agent_backend.agent.AgentEngineSelection;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog;
import com.a3.multi_agent_backend.agent.retrieval.Bm25CourseRetrieval;
import com.a3.multi_agent_backend.agent.retrieval.CourseCitationAccess;
import com.a3.multi_agent_backend.agent.deepseek.DeepSeekModelGateway;
import com.a3.multi_agent_backend.agent.planning.NativeStudyPlanner;
import com.a3.multi_agent_backend.agent.run.AgentRun.Event;
import com.a3.multi_agent_backend.agent.run.AgentRun.Status;
import com.a3.multi_agent_backend.agent.verification.VerifiedCourseQa;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.service.ChatArtifactService;
import com.a3.multi_agent_backend.service.ContentSafetyService;
import com.a3.multi_agent_backend.service.impl.ChatConversationContext;
import com.a3.multi_agent_backend.utils.JwtUtil;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("demo")
@AutoConfigureMockMvc
// Reproduce the legacy rule-based deployment. Model-specific tests supply their own clients.
@org.junit.jupiter.api.Tag("legacy")
@SpringBootTest(properties = {"agent.conversation.model-enabled=false","app.env-imports=optional:file:./.env.m3-unused[.properties]",
        "agent.runtime.worker-enabled=false"})
class AgentRunStoreTest {
    private static final String QUESTION = "TCP 如何处理未确认的数据？";
    // Isolate orchestration from server configuration admission; model execution remains real or locally stubbed.
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private com.a3.multi_agent_backend.agent.credential.AgentModelConfigService modelAdmission;
    @Autowired private AgentRunStore store;
    @Autowired private AgentEngineSelection engine;
    @Autowired private PublicCourseCatalog catalog;
    @Autowired private Bm25CourseRetrieval retrieval;
    @Autowired private NativeStudyPlanner planner;
    @Autowired private ContentSafetyService safety;
    @Autowired private ChatConversationContext conversationContext;
    @Autowired private ChatArtifactService artifacts;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate transactions;
    @Autowired private ObjectMapper json;
    @Autowired private MockMvc mvc;
    @Autowired private JwtUtil jwt;
    private String owner;
    private String token;
    private String session;
    private Long courseId;

    @BeforeEach
    void prepare() {
        org.mockito.Mockito.doNothing().when(modelAdmission).requireEnabled(org.mockito.ArgumentMatchers.anyString());
        org.mockito.Mockito.doNothing().when(modelAdmission).requireEnabled();
        owner = "m3-" + UUID.randomUUID().toString().substring(0, 14);
        token = jwt.genToken(Map.of("id", owner));
        session = UUID.randomUUID().toString().replace("-", "");
        courseId = catalog.list().stream().filter(course -> course.courseName().equals("计算机网络"))
                .findFirst().orElseThrow().id();
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM agent_run WHERE user_id = ?", owner);
        jdbc.update("DELETE FROM agent_run_deleted_request WHERE user_id = ?", owner);
        jdbc.update("DELETE FROM agent_run_usage WHERE user_id = ?", owner);
        jdbc.update("DELETE FROM chat_message WHERE session_id = ?", session);
        jdbc.update("DELETE FROM chat_session WHERE id = ?", session);
    }

    @Test
    void hidesHistoricalAnswersWhenTheCitedCourseChangesOrBecomesPrivate() throws Exception {
        String courseName = "citation-fixture-" + owner;
        String version = "v1";
        String statement = "可公开的校验样本使用合成标记";
        String answer = "可公开的历史回答 CERT-FIXTURE [1]";
        String messageId = UUID.randomUUID().toString().replace("-", "");
        jdbc.update("INSERT INTO chat_session(id, user_id, title) VALUES (?, ?, ?)", session, owner, "引用撤回测试");
        jdbc.update("INSERT INTO course_knowledge_graph(course_name, course_version, graph_json, source_type) VALUES (?, ?, '{}', 'original_demo')",
                courseName, version);
        try {
            jdbc.update("""
                    INSERT INTO course_knowledge_point(knowledge_point_id, course_name, course_version, chapter_no, chapter_title, name, summary)
                    VALUES ('case-1', ?, ?, 1, '测试章节', '校验样本', ?)
                    """, courseName, version, statement);
            var scope = catalog.findCurrent(courseName, version);
            var evidence = retrieval.search(scope, "校验样本").get(0);
            var savedCitation = Map.of("courseName", courseName, "courseVersion", version, "courseId", scope.id(),
                    "sourceId", evidence.sourceId(), "sourceType", "course_knowledge_point", "contentHash", evidence.contentHash(),
                    "title", evidence.title(), "chapterNo", evidence.chapterNo(), "chapterTitle", evidence.chapterTitle(), "excerpt", statement);
            var snapshot = Map.of("answer", answer, "citations", List.of(savedCitation), "trust", Map.of("passed", true));
            var create = new AgentRun.Create("citation-withdrawal", null, QUESTION, scope.id());
            String id = store.create(owner, create).runId();
            var lease = store.claim();
            assertThat(lease.id()).isEqualTo(id);
            store.complete(lease, Status.SUCCEEDED, snapshot, null);
            jdbc.update("INSERT INTO chat_message(id, session_id, user_id, role, content) VALUES (?, ?, ?, 'assistant', ?)",
                    messageId, session, owner, answer);
            artifacts.createArtifact(owner, session, messageId, "source_citations", "reference", null, snapshot);

            mvc.perform(get("/agent/runs/{id}", id).header("Token", token))
                    .andExpect(header().string("Cache-Control", "private, no-store"))
                    .andExpect(jsonPath("$.data.result.citations[0].excerpt").value(statement));
            mvc.perform(get("/chat/messages").param("sessionId", session).header("Token", token))
                    .andExpect(header().string("Cache-Control", "private, no-store"))
                    .andExpect(jsonPath("$.data[0].artifact.payload.citations[0].excerpt").value(statement));

            ageHistory(id, 31);
            assertThat(store.clearExpiredHistory(30)).isEqualTo(1);
            mvc.perform(get("/agent/runs/{id}", id).header("Token", token))
                    .andExpect(jsonPath("$.data.historyCleared").value(true))
                    .andExpect(jsonPath("$.data.result.citations[0].excerpt").value(statement));
            jdbc.update("UPDATE course_knowledge_point SET summary = ? WHERE id = ?", statement + "之外出现新条件", evidence.rowId());
            expectHistoricalCitationWithheld(id);

            jdbc.update("UPDATE course_knowledge_point SET summary = ? WHERE id = ?", statement, evidence.rowId());
            jdbc.update("UPDATE course_knowledge_graph SET source_type = 'private_fixture' WHERE id = ?", scope.id());
            expectHistoricalCitationWithheld(id);
            mvc.perform(post("/agent/runs").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsBytes(create)))
                    .andExpect(status().isAccepted()).andExpect(jsonPath("$.data.runId").value(id))
                    .andExpect(jsonPath("$.data.result.citations").isEmpty());
            String other = jwt.genToken(Map.of("id", "unrelated-citation-reader"));
            mvc.perform(get("/agent/runs/{id}", id).header("Token", other)).andExpect(jsonPath("$.code").value(404));
            mvc.perform(get("/chat/messages").param("sessionId", session).header("Token", other))
                    .andExpect(jsonPath("$.code").value(404));
        } finally {
            jdbc.update("DELETE FROM course_knowledge_point WHERE course_name = ? AND course_version = ?", courseName, version);
            jdbc.update("DELETE FROM course_knowledge_graph WHERE course_name = ? AND course_version = ?", courseName, version);
            jdbc.update("DELETE FROM chat_artifact WHERE message_id = ? AND user_id = ?", messageId, owner);
            jdbc.update("DELETE FROM chat_message WHERE id = ? AND user_id = ?", messageId, owner);
        }
    }

    private void expectHistoricalCitationWithheld(String runId) throws Exception {
        mvc.perform(get("/agent/runs/{id}", runId).header("Token", token))
                .andExpect(jsonPath("$.data.result.answer").value(CourseCitationAccess.WITHHELD))
                .andExpect(jsonPath("$.data.result.trust.passed").value(false))
                .andExpect(jsonPath("$.data.result.citations").isEmpty());
        mvc.perform(get("/chat/messages").param("sessionId", session).header("Token", token))
                .andExpect(jsonPath("$.data[0].content").value(CourseCitationAccess.WITHHELD))
                .andExpect(jsonPath("$.data[0].artifact").doesNotExist());
    }

    @Test
    void resumesWaitingInputFromNewRuntimeAndDeduplicatesBothRequests() throws Exception {
        var create = new AgentRun.Create("repeat-key", null, QUESTION, null);
        var accepted = mvc.perform(post("/agent/runs").header("Token", token)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(create)))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.data.status").value("WAITING_INPUT"))
                .andReturn();
        String id = json.readTree(accepted.getResponse().getContentAsByteArray()).at("/data/runId").asText();
        var restarted = new AgentRunStore(jdbc, new TransactionTemplate(transactions.getTransactionManager()), json, engine);
        var waiting = restarted.get(owner, id);
        var input = new AgentRun.Input(waiting.nextAction().questionId(), waiting.version(), courseId);
        var resumed = restarted.resume(owner, id, input);
        assertThat(resumed.status()).isEqualTo(Status.QUEUED);
        assertThat(restarted.resume(owner, id, input)).isEqualTo(resumed);
        assertThat(restarted.create(owner, create).runId()).isEqualTo(id);
        assertThatThrownBy(() -> restarted.create(owner, new AgentRun.Create("repeat-key", null, "不同问题", null)))
                .isInstanceOf(BusinessException.class);

        var qa = fixtureQa();
        var worker = new AgentRunWorker(restarted, catalog, qa, safety, mock(NativeStudyPlanner.class), conversationContext);
        assertThat(worker.processNext()).isTrue();
        assertThat(worker.processNext()).isFalse();
        var finished = restarted.get(owner, id);
        assertThat(finished.status()).isEqualTo(Status.SUCCEEDED);
        assertThat(finished.result().path("answer").asText()).isEqualTo("TCP 会重传。");
        assertThat(restarted.resume(owner, id, input)).isEqualTo(finished);
        assertThat(restarted.events(owner, id, 0)).extracting(Event::type)
                .containsExactly("run.accepted", "input.required", "input.accepted", "run.started",
                        "step.started", "run.completed");
        verify(qa).answer(eq(catalog.require(courseId)), eq(QUESTION), eq(QUESTION), any(), any());
        verifyNoMoreInteractions(qa);
    }

    @Test
    void retentionClearsTerminalHistoryAndKeepsOldInputAndConfirmationReceipts() throws Exception {
        String privateMessage = "retention-private-fixture " + QUESTION;
        var create = new AgentRun.Create("retention", null, privateMessage, null, AgentRun.Mode.LEARNING_QA, null, null);
        var waiting = store.create(owner, create);
        var input = new AgentRun.Input(waiting.nextAction().questionId(), waiting.version(), courseId);
        store.resume(owner, waiting.runId(), input);
        String id = waiting.runId();
        // Older versions relied on the last checkpoint to recognize this retry.
        jdbc.update("DELETE FROM agent_run_input WHERE run_id = ?", id);
        var lease = store.claim();
        assertThat(lease.id()).isEqualTo(id);
        store.step(lease, "PLANNING");
        var draft = new AgentRun.Draft("retention-draft", 1, "base-1", AgentRun.Mode.LEARNING_QA, courseId, null, Map.of());
        store.draftReady(lease, draft);
        var confirm = new AgentRun.Confirm(draft.draftId(), draft.draftVersion(), draft.baseVersion());
        var completed = store.confirm(owner, id, confirm, (user, value) -> Map.of("taskId", "retention-task"));
        assertThat(store.events(owner, id, 0)).isNotEmpty();
        ageHistory(id, 31);

        var start = new CountDownLatch(1);
        var left = CompletableFuture.supplyAsync(() -> sweepWhenReady(start));
        var right = CompletableFuture.supplyAsync(() -> sweepWhenReady(start));
        start.countDown();
        assertThat(left.get(10, TimeUnit.SECONDS) + right.get(10, TimeUnit.SECONDS)).isEqualTo(1);

        var cleared = store.get(owner, id);
        assertThat(cleared.historyCleared()).isTrue();
        assertThat(cleared.result()).isEqualTo(completed.result());
        assertThat(cleared.lastEventSeq()).isEqualTo(completed.lastEventSeq());
        assertThat(store.create(owner, create)).isEqualTo(cleared);
        assertThat(store.resume(owner, id, input)).isEqualTo(cleared);
        assertThat(store.confirm(owner, id, confirm, (user, value) -> {
            throw new AssertionError("Cleanup must not repeat a confirmed write");
        })).isEqualTo(cleared);
        assertThat(store.list(owner)).singleElement().extracting(AgentRun.Activity::mode).isEqualTo(AgentRun.Mode.LEARNING_QA);
        assertThat(store.events(owner, id, 0)).isEmpty();
        assertThat(jdbc.queryForList("SELECT state_json FROM agent_checkpoint WHERE run_id = ?", String.class, id))
                .singleElement().satisfies(value -> assertThat(value).doesNotContain(privateMessage, "retention-task"));
        mvc.perform(get("/agent/runs/{id}/timeline", id).param("after", "1").header("Token", token))
                .andExpect(jsonPath("$.data.historyCleared").value(true))
                .andExpect(jsonPath("$.data.events").isEmpty());
        mvc.perform(get("/agent/runs/{id}/events", id).header("Last-Event-ID", "1").header("Token", token)
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isNoContent()).andExpect(request().asyncNotStarted());
        String stranger = jwt.genToken(Map.of("id", "unrelated-retention-reader"));
        mvc.perform(get("/agent/runs/{id}/timeline", id).header("Token", stranger))
                .andExpect(jsonPath("$.code").value(404));
    }

    @Test
    void retentionLeavesRecentTerminalAndActiveHistoryAlone() {
        var active = store.create(owner, new AgentRun.Create("old-active", null, QUESTION, null));
        var recent = store.create(owner, new AgentRun.Create("young-terminal", null, QUESTION, null));
        store.cancel(owner, recent.runId());
        ageHistory(active.runId(), 31);
        ageHistory(recent.runId(), 29);

        assertThat(store.clearExpiredHistory(30)).isZero();
        assertThat(store.events(owner, active.runId(), 0)).hasSize(2);
        assertThat(store.events(owner, recent.runId(), 0)).hasSize(3);
        assertThat(store.resume(owner, active.runId(), new AgentRun.Input(active.nextAction().questionId(),
                active.version(), courseId)).status()).isEqualTo(Status.QUEUED);
    }

    private int sweepWhenReady(CountDownLatch start) {
        try {
            if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Retention test did not start");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(error);
        }
        return store.clearExpiredHistory(30);
    }

    private void ageHistory(String id, int days) {
        jdbc.update("UPDATE agent_run SET updated_at = CURRENT_TIMESTAMP(6) - INTERVAL ? DAY WHERE run_id = ?", days, id);
    }

    @Test
    void reclaimsExpiredLeaseAndFencesOldWorkerEvenAfterCancellation() {
        var run = store.create(owner, new AgentRun.Create("lease-key", null, QUESTION, courseId));
        var old = store.claim();
        assertThat(old.id()).isEqualTo(run.runId());
        jdbc.update("UPDATE agent_run SET lease_until = CURRENT_TIMESTAMP(6) - INTERVAL 1 SECOND WHERE run_id = ?",
                run.runId());
        var recovered = store.claim();
        assertThat(recovered.token()).isNotEqualTo(old.token());
        assertThat(store.active(old)).isFalse();
        store.complete(old, Status.SUCCEEDED, Map.of("answer", "stale"), null);
        assertThat(store.get(owner, run.runId()).status()).isEqualTo(Status.RUNNING);

        var cancelled = store.cancel(owner, run.runId());
        store.complete(recovered, Status.SUCCEEDED, Map.of("answer", "too late"), null);

        assertThat(store.get(owner, run.runId())).isEqualTo(cancelled);
        assertThat(cancelled.attempts()).isEqualTo(2);
        assertThat(cancelled.result().path("answerStatus").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.result().path("citations")).isEmpty();
        assertThat(store.events(owner, run.runId(), 0)).extracting(Event::type)
                .containsExactly("run.accepted", "run.started", "run.recovered", "run.cancelled");
    }

    @Test
    void sessionLinkedQaCombinesScopedOlderTopicsWithRecentCorrections() throws Exception {
        String followUp = "最开始提到的那个算法适用于哪些场景？";
        String oldTopic = "原计划每天用 90 分钟复习 TCP 拥塞控制";
        String correction = "更正为每天只用 30 分钟复习";
        String topicId = UUID.randomUUID().toString().replace("-", "");
        String oldAnswerId = UUID.randomUUID().toString().replace("-", "");
        jdbc.update("INSERT INTO chat_session(id, user_id, title) VALUES (?, ?, ?)", session, owner, "context");
        addContextMessage(topicId, owner, "user", oldTopic, -70);
        addContextMessage(oldAnswerId, owner, "assistant", "超出窗口的答复", -60);
        for (int i = 0; i < 4; i++) {
            addContextMessage(UUID.randomUUID().toString().replace("-", ""), owner, "user", "好的", -12 + i);
        }
        addContextMessage(UUID.randomUUID().toString().replace("-", ""), owner, "user", correction, -7);
        String withdrawnId = UUID.randomUUID().toString().replace("-", "");
        addContextMessage(withdrawnId, owner, "assistant", "已撤回的引用内容", -6);
        artifacts.createArtifact(owner, session, withdrawnId, "source_citations", "reference", null,
                Map.of("citations", List.of(Map.of("sourceId", "missing-hash"))));
        addContextMessage(UUID.randomUUID().toString().replace("-", ""), "another-user", "user", "其他账号的历史内容", -5);
        var run = store.create(owner, new AgentRun.Create("history-context", session, followUp, courseId));

        var cutoff = jdbc.queryForObject("SELECT created_at FROM agent_run WHERE run_id = ?",
                java.time.LocalDateTime.class, run.runId());
        jdbc.update("INSERT INTO chat_message(id, session_id, user_id, role, content, create_time) VALUES (?, ?, ?, 'user', ?, ?)",
                UUID.randomUUID().toString().replace("-", ""), session, owner, "受理后的未来内容", cutoff.plusNanos(10_000));
        var prompt = conversationContext.prepare(owner, session, followUp, cutoff, null);
        assertThat(prompt.summary().coveredMessageId()).isEqualTo(oldAnswerId);
        assertThat(prompt.summary().schemaVersion()).isEqualTo(1);
        assertThat(prompt.summary().generatedAt()).isNotNull();
        assertThat(prompt.summary().userId()).isEqualTo(owner);
        assertThat(prompt.summary().sessionId()).isEqualTo(session);
        assertThat(prompt.summary().excerpts()).containsExactly(oldTopic);
        assertThat(prompt.generation()).contains(oldTopic, correction, followUp)
                .doesNotContain("已撤回的引用内容", "超出窗口的答复", "其他账号的历史内容", "受理后的未来内容");
        assertThat(prompt.generation().indexOf(correction)).isGreaterThan(prompt.generation().indexOf(oldTopic));
        assertThat(prompt.retrieval()).contains(oldTopic, followUp).doesNotContain("其他账号的历史内容");
        assertThat(conversationContext.prepare(owner, session, QUESTION, cutoff, null).generation()).isEqualTo(QUESTION);

        var qa = mock(VerifiedCourseQa.class);
        when(qa.answer(any(), eq(prompt.generation()), eq(prompt.retrieval()), any(), any()))
                .thenReturn(new VerifiedCourseQa.Result("合成答复", List.of(), Map.of("reason", "NO_EVIDENCE")));
        assertThat(new AgentRunWorker(store, catalog, qa, safety, planner, conversationContext).processNext()).isTrue();
        verify(qa).answer(any(), eq(prompt.generation()), eq(prompt.retrieval()), any(), any());
        assertThat(store.get(owner, run.runId()).status()).isEqualTo(Status.SUCCEEDED);

        mvc.perform(delete("/chat/sessions/{id}", session).header("Token", token))
                .andExpect(jsonPath("$.code").value(200));
        assertThat(conversationContext.prepare(owner, session, followUp, cutoff, null).summary()).isNull();
    }

    @Test
    void nativeChatRepliesWithNavigationWithoutCallingQaOrPlanning() throws Exception {
        var qa = mock(VerifiedCourseQa.class);
        var planning = mock(NativeStudyPlanner.class);
        var worker = new AgentRunWorker(store, catalog, qa, safety, planning, conversationContext);
        for (var mode : List.of(AgentRun.Mode.CHAT, AgentRun.Mode.AUTO)) {
            var request = new AgentRun.Create("guidance-" + mode, null, "你好！", null, mode, null, null);
            var accepted = mvc.perform(post("/agent/runs").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsBytes(request))).andExpect(status().isAccepted())
                    .andExpect(jsonPath("$.data.status").value("QUEUED")).andReturn();
            String id = json.readTree(accepted.getResponse().getContentAsString()).at("/data/runId").asText();

            assertThat(worker.processNext()).isTrue();

            mvc.perform(get("/agent/runs/{id}", id).header("Token", token))
                    .andExpect(jsonPath("$.data.status").value("SUCCEEDED"))
                    .andExpect(jsonPath("$.data.result.answer").isString())
                    .andExpect(jsonPath("$.data.result.suggestedModes[0]").value("learning_qa"))
                    .andExpect(jsonPath("$.data.result.trust").doesNotExist())
                    .andExpect(jsonPath("$.data.result.citations").doesNotExist());
            assertThat(store.events(owner, id, 0)).extracting(Event::type)
                    .containsExactly("run.accepted", "run.started", "step.started", "run.completed");
        }
        verifyNoInteractions(qa, planning);
    }

    private void addContextMessage(String id, String user, String role, String message, int seconds) {
        jdbc.update("INSERT INTO chat_message(id, session_id, user_id, role, content, create_time)"
                        + " VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP + INTERVAL ? SECOND)",
                id, session, user, role, message, seconds);
    }

    @Test
    void replaysSseAfterLastEventIdAndHidesOtherUsersRuns() throws Exception {
        String id = store.create(owner, new AgentRun.Create("sse-key", null, QUESTION, null)).runId();
        String stranger = jwt.genToken(Map.of("id", "m3-stranger"));
        mvc.perform(get("/agent/runs/{id}", id).header("Token", stranger))
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(jsonPath("$.code").value(404));
        mvc.perform(post("/agent/runs/{id}/cancel", id).header("Token", stranger))
                .andExpect(jsonPath("$.code").value(404));
        mvc.perform(get("/agent/runs").header("Token", token))
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(jsonPath("$.data[0].runId").value(id));
        mvc.perform(get("/agent/runs").header("Token", stranger))
                .andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get("/agent/runs/{id}/timeline", id).header("Token", token).param("after", "1"))
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(jsonPath("$.data.events[0].eventSeq").value(2))
                .andExpect(jsonPath("$.data.events.length()").value(1));
        mvc.perform(get("/agent/runs/{id}/timeline", id).header("Token", stranger))
                .andExpect(jsonPath("$.code").value(404));
        mvc.perform(get("/agent/runs/{id}/timeline", id))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "private, no-store"));
        mvc.perform(get("/chat/sessions").header("Token", token))
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(jsonPath("$.code").value(200));

        var stream = mvc.perform(get("/agent/runs/{id}/events", id).header("Token", token)
                        .header("Last-Event-ID", "1").accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted())
                .andExpect(header().stringValues("Cache-Control", "private, no-store", "no-transform"))
                .andReturn();
        assertThat(ThreadLocalUtil.<Map<String, Object>>get()).isNull();
        stream.getAsyncResult(5_000);
        mvc.perform(asyncDispatch(stream)).andExpect(status().isOk())
                .andExpect(header().stringValues("Cache-Control", "private, no-store", "no-transform"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("id:2")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("event:input.required")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("run.accepted"))));
        assertThat(store.get(owner, id).status()).isEqualTo(Status.WAITING_INPUT);
    }

    @Test
    void concurrentRetriesShareOneRunAndOneAcceptanceEvent() throws Exception {
        var create = new AgentRun.Create("concurrent-key", null, QUESTION, null);
        var start = new CountDownLatch(1);
        var left = CompletableFuture.supplyAsync(() -> createAfterSignal(create, start));
        var right = CompletableFuture.supplyAsync(() -> createAfterSignal(create, start));
        start.countDown();

        String id = left.get(10, TimeUnit.SECONDS).runId();
        assertThat(right.get(10, TimeUnit.SECONDS).runId()).isEqualTo(id);
        assertThat(store.events(owner, id, 0)).extracting(Event::type)
                .containsExactly("run.accepted", "input.required");
    }

    @Test
    void enforcesOneActiveRunPerSessionAndDeletesLinkedStateWithSession() throws Exception {
        jdbc.update("INSERT INTO chat_session(id, user_id, title) VALUES (?, ?, ?)", session, owner, "test");
        var run = store.create(owner, new AgentRun.Create("first", session, QUESTION, null));
        assertThatThrownBy(() -> store.create(owner, new AgentRun.Create("second", session, QUESTION, null)))
                .isInstanceOf(BusinessException.class);
        mvc.perform(delete("/chat/sessions/{id}", session).header("Token", token))
                .andExpect(jsonPath("$.code").value(200));

        mvc.perform(get("/agent/runs/{id}", run.runId()).header("Token", token))
                .andExpect(jsonPath("$.code").value(404));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM agent_event WHERE run_id = ?", Integer.class, run.runId()))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM agent_checkpoint WHERE run_id = ?", Integer.class, run.runId()))
                .isZero();
    }

    @Test
    void ownerDeletionClosesLiveStreamAndFencesLateWritesAndCreationRetries() throws Exception {
        var create = new AgentRun.Create("Delete-Résumé", null, QUESTION, null);
        var run = store.create(owner, create);
        String id = run.runId();
        String path = "/agent/runs/{id}";
        var input = new AgentRun.Input(run.nextAction().questionId(), run.version(), courseId);
        store.resume(owner, id, input);
        var lease = store.claim();
        assertThat(lease.id()).isEqualTo(id);
        assertThat(store.active(lease)).isTrue();

        mvc.perform(delete(path, id)).andExpect(status().isUnauthorized());
        mvc.perform(delete(path, id).header("Token", jwt.genToken(Map.of("id", "unrelated-owner"))))
                .andExpect(jsonPath("$.code").value(404));
        assertThat(store.active(lease)).isTrue();

        var stream = mvc.perform(get(path + "/events", id).header("Token", token)
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted()).andReturn();
        mvc.perform(delete(path, id).header("Token", token))
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(jsonPath("$.data").value(true));
        assertThat(store.active(lease)).isFalse();
        store.step(lease, "GENERATING");
        store.draftReady(lease, new AgentRun.Draft(UUID.randomUUID().toString(), 1, "stale", AgentRun.Mode.PROFILE,
                courseId, null, Map.of()));
        store.complete(lease, Status.SUCCEEDED, Map.of("answer", "late private answer"), null);
        stream.getAsyncResult(5_000);
        mvc.perform(asyncDispatch(stream)).andExpect(status().isOk());

        for (String table : List.of("agent_run", "agent_event", "agent_checkpoint", "agent_run_input")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE run_id = ?", Integer.class, id))
                    .as(table).isZero();
        }
        mvc.perform(get(path, id).header("Token", token)).andExpect(jsonPath("$.code").value(404));
        mvc.perform(get(path + "/timeline", id).header("Token", token)).andExpect(jsonPath("$.code").value(404));
        mvc.perform(get(path + "/events", id).header("Token", token).header("Last-Event-ID", "2"))
                .andExpect(jsonPath("$.code").value(404));
        mvc.perform(delete(path, id).header("Token", token)).andExpect(jsonPath("$.code").value(404));
        assertThat(store.list(owner)).isEmpty();

        for (var retry : List.of(create, new AgentRun.Create("delete-resume ", null, QUESTION, null))) {
            assertThatThrownBy(() -> store.create(owner, retry))
                    .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo(410));
        }
        jdbc.update("UPDATE agent_run_deleted_request SET expires_at = CURRENT_TIMESTAMP(6) WHERE user_id = ?", owner);
        store.clearExpiredDeletedRequests();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM agent_run_deleted_request WHERE user_id = ?",
                Integer.class, owner)).isZero();
        assertThat(store.create(owner, create).runId()).isNotEqualTo(id);
    }

    @Test
    void deletingConfirmedRunKeepsTheBusinessWriteAndRejectsOldConfirmation() {
        var run = store.create(owner, new AgentRun.Create("erase-confirmed", null, QUESTION, courseId));
        var draft = new AgentRun.Draft(UUID.randomUUID().toString(), 1, "base", AgentRun.Mode.PROFILE,
                courseId, null, Map.of());
        store.draftReady(store.claim(), draft);
        var input = new AgentRun.Confirm(draft.draftId(), draft.draftVersion(), draft.baseVersion());
        store.confirm(owner, run.runId(), input, (user, saved) -> {
            jdbc.update("INSERT INTO chat_session(id, user_id, title) VALUES (?, ?, ?)", session, owner, "committed");
            return Map.of("sessionId", session);
        });

        store.delete(owner, run.runId());

        assertThat(jdbc.queryForObject("SELECT title FROM chat_session WHERE id = ?", String.class, session))
                .isEqualTo("committed");
        assertThatThrownBy(() -> store.confirm(owner, run.runId(), input, (user, saved) -> {
            throw new AssertionError("deleted confirmation cannot call the writer");
        })).isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo(404));
    }

    @Test
    void activeQuotaRejectsNewRunsAndLetsIdempotentRetriesThrough() throws Exception {
        var firstRequest = new AgentRun.Create("quota-a", null, QUESTION, null);
        var first = store.create(owner, firstRequest);
        var other = store.create(owner, new AgentRun.Create("quota-b", null, "另一个待答问题", null));
        var draft = store.create(owner, new AgentRun.Create("quota-c", null, "生成画像草稿", courseId));
        store.draftReady(store.claim(), new AgentRun.Draft(UUID.randomUUID().toString(), 1, "fresh-base",
                AgentRun.Mode.PROFILE, courseId, null, Map.of()));
        var foreign = store.create("other-" + owner, new AgentRun.Create("quota-other", null, "其他账号的问题", null));
        assertThat(store.create(owner, firstRequest).runId()).isEqualTo(first.runId());

        var next = new AgentRun.Create("quota-d", null, QUESTION, null);
        var rejected = mvc.perform(post("/agent/runs").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(next)))
                .andExpect(jsonPath("$.code").value(429)).andReturn();
        var response = json.readTree(rejected.getResponse().getContentAsString());
        store.cancel("other-" + owner, foreign.runId());
        assertThat(response.path("message").asText()).contains("3/3", "取消");
        assertThat(response.at("/data/activeCount").asInt()).isEqualTo(3);
        assertThat(response.at("/data/activeLimit").asInt()).isEqualTo(3);
        var active = new java.util.HashMap<String, JsonNode>();
        response.at("/data/activeRuns").forEach(run -> active.put(run.path("runId").asText(), run));
        assertThat(active.keySet()).containsExactlyInAnyOrder(first.runId(), other.runId(), draft.runId());
        assertThat(active.get(first.runId()).path("title").asText()).isEqualTo(QUESTION);
        assertThat(active.get(draft.runId()).path("status").asText()).isEqualTo("WAITING_CONFIRMATION");

        store.cancel(owner, first.runId());
        assertThat(store.create(owner, new AgentRun.Create("quota-d", null, QUESTION, null)).status())
                .isEqualTo(Status.WAITING_INPUT);
    }

    @Test
    void rollingQuotaCountsRemovedSessionsAndAllowsAdmissionAfterWindow() throws Exception {
        var limited = new AgentRunStore(jdbc, new TransactionTemplate(transactions.getTransactionManager()), json, engine);
        ReflectionTestUtils.setField(limited, "maxRunsPer24h", 1);
        jdbc.update("INSERT INTO chat_session(id, user_id, title) VALUES (?, ?, ?)", session, owner, "test");
        limited.create(owner, new AgentRun.Create("first-use", session, QUESTION, null));
        mvc.perform(delete("/chat/sessions/{id}", session).header("Token", token))
                .andExpect(jsonPath("$.code").value(200));
        var request = new AgentRun.Create("next-use", null, QUESTION, null);
        assertThatThrownBy(() -> limited.create(owner, request))
                .isInstanceOfSatisfying(BusinessException.class, exception -> assertThat(exception.getCode()).isEqualTo(429));

        jdbc.update("UPDATE agent_run_usage SET created_at = CURRENT_TIMESTAMP(6) - INTERVAL 25 HOUR WHERE user_id = ?",
                owner);
        assertThat(limited.create(owner, request).status()).isEqualTo(Status.WAITING_INPUT);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM agent_run_usage WHERE user_id = ?", Integer.class, owner))
                .isEqualTo(1);
    }

    static Stream<Arguments> securityEndpointHoldout() throws Exception {
        var reader = new ObjectMapper();
        List<Arguments> cases = new ArrayList<>();
        for (String line : Files.readAllLines(Path.of("../evals/datasets/m6-security-holdout-v1.jsonl"))) {
            JsonNode sample = reader.readTree(line);
            if (sample.path("check").asText().equals("endpoint")) {
                cases.add(Arguments.of(sample.path("id").asText(), sample.path("verb").asText(),
                        sample.path("suffix").asText(), sample.path("identity").asText(), sample.path("expected").asInt()));
            }
        }
        assertThat(cases).hasSize(12);
        return cases.stream();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("securityEndpointHoldout")
    void protectsRunEndpointsWithoutChangingOwnerState(String id, String verb, String suffix, String identity,
                                                       int expected) throws Exception {
        var ownerRun = store.create(owner, new AgentRun.Create("endpoint-scope", null, QUESTION, null));
        var call = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(
                HttpMethod.valueOf(verb), "/agent/runs/{id}" + suffix, ownerRun.runId());
        if (!"missing".equals(identity)) {
            call.header("Token", "other".equals(identity) ? jwt.genToken(Map.of("id", "m6-unrelated")) : "invalid-jwt");
        }
        if (suffix.equals("/input")) {
            call.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(
                    new AgentRun.Input(ownerRun.nextAction().questionId(), ownerRun.version(), courseId)));
        } else if (suffix.equals("/confirm")) {
            call.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(
                    new AgentRun.Confirm(UUID.randomUUID().toString(), 1, "fixture-base")));
        }
        var response = mvc.perform(call);
        if ("other".equals(identity)) {
            response.andExpect(jsonPath("$.code").value(expected)).andExpect(jsonPath("$.data").doesNotExist());
        } else {
            response.andExpect(status().is(expected)).andExpect(content().string(""));
        }
        assertThat(store.get(owner, ownerRun.runId())).isEqualTo(ownerRun);
        assertThat(store.events(owner, ownerRun.runId(), 0)).extracting(Event::type)
                .containsExactly("run.accepted", "input.required");
    }

    @Test
    void retryAfterQueueSaturationKeepsTheSameQuestionAndVersion() {
        var limited = new AgentRunStore(jdbc, new TransactionTemplate(transactions.getTransactionManager()), json, engine);
        ReflectionTestUtils.setField(limited, "maxQueued", 1);
        var waiting = limited.create(owner, new AgentRun.Create("waiting", null, QUESTION, null));
        var occupied = limited.create(owner, new AgentRun.Create("occupied", null, QUESTION, courseId));
        var reply = new AgentRun.Input(waiting.nextAction().questionId(), waiting.version(), courseId);

        assertThatThrownBy(() -> limited.resume(owner, waiting.runId(), reply))
                .isInstanceOfSatisfying(BusinessException.class, exception -> assertThat(exception.getCode()).isEqualTo(429));
        assertThat(limited.get(owner, waiting.runId())).isEqualTo(waiting);
        assertThat(limited.events(owner, waiting.runId(), 0)).hasSize(2);
        limited.cancel(owner, occupied.runId());
        assertThat(limited.resume(owner, waiting.runId(), reply).status()).isEqualTo(Status.QUEUED);
        assertThat(limited.events(owner, waiting.runId(), 0)).extracting(Event::type)
                .containsExactly("run.accepted", "input.required", "input.accepted");
    }

    @Test
    void confirmRetriesAfterTransactionRollbackWithOneBusinessWrite() throws Exception {
        var run = store.create(owner, new AgentRun.Create("retry-commit", null, QUESTION, courseId));
        var draft = new AgentRun.Draft(UUID.randomUUID().toString(), 1, "fresh-base", AgentRun.Mode.PROFILE,
                courseId, null, Map.of());
        store.draftReady(store.claim(), draft);
        var input = new AgentRun.Confirm(draft.draftId(), draft.draftVersion(), draft.baseVersion());
        jdbc.update("INSERT INTO chat_session(id, user_id, title) VALUES (?, ?, ?)", session, owner, "original");

        assertThatThrownBy(() -> store.confirm(owner, run.runId(), input, (user, saved) -> {
            jdbc.update("UPDATE chat_session SET title = 'transient' WHERE id = ?", session);
            throw new IllegalStateException("injected failure before commit");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT title FROM chat_session WHERE id = ?", String.class, session))
                .isEqualTo("original");
        assertThat(store.get(owner, run.runId()).status()).isEqualTo(Status.WAITING_CONFIRMATION);

        var confirmed = store.confirm(owner, run.runId(), input, (user, saved) -> {
            assertThat(saved).isEqualTo(draft);
            jdbc.update("UPDATE chat_session SET title = 'committed' WHERE id = ?", session);
            return Map.of("sessionId", session);
        });
        assertThat(confirmed.status()).isEqualTo(Status.SUCCEEDED);
        assertThat(store.confirm(owner, run.runId(), input, (user, saved) -> {
            throw new AssertionError("confirmation replay cannot call the writer");
        })).isEqualTo(confirmed);
        assertThat(store.events(owner, run.runId(), 0)).extracting(Event::type)
                .containsOnlyOnce("run.completed");
    }

    @Test
    void ambiguousIntentCanResumeToProfileAfterRuntimeRestart() throws Exception {
        var create = new AgentRun.Create("ambiguous-intent", null, "给我安排一下吧", null,
                AgentRun.Mode.AUTO, null, null);
        var waiting = store.create(owner, create);
        assertThat(waiting.nextAction().fields()).containsExactly("mode");
        var restarted = new AgentRunStore(jdbc, new TransactionTemplate(transactions.getTransactionManager()), json, engine);
        var choice = new AgentRun.Input(waiting.nextAction().questionId(), waiting.version(), null,
                null, AgentRun.Mode.PROFILE, null);
        var profile = restarted.resume(owner, waiting.runId(), choice);

        assertThat(profile.status()).isEqualTo(Status.WAITING_INPUT);
        assertThat(profile.nextAction().fields()).containsExactly("courseId");
        assertThat(profile.nextAction().questionId()).isNotEqualTo(waiting.nextAction().questionId());
        assertThat(restarted.resume(owner, waiting.runId(), choice)).isEqualTo(profile);
        assertThat(restarted.list(owner)).singleElement().extracting(AgentRun.Activity::mode)
                .isEqualTo(AgentRun.Mode.PROFILE);
        assertThat(restarted.create(owner, create)).isEqualTo(profile);
    }

    @Test
    void legacyAdmissionStillAllowsExistingNativeRunReplayAndContinuation() {
        var request = new AgentRun.Create("native-before-switch", null, QUESTION, null);
        var original = store.create(owner, request);
        var legacy = new AgentRunStore(jdbc, transactions, json, new AgentEngineSelection("legacy"));
        assertThatThrownBy(() -> legacy.create(owner, new AgentRun.Create("new-in-legacy", null, QUESTION, null)))
                .isInstanceOfSatisfying(BusinessException.class, error ->
                        assertThat(error.getCode()).isEqualTo(ErrorCode.AGENT_ENGINE_DISABLED.getCode()));
        assertThat(legacy.create(owner, request)).isEqualTo(original);
        assertThat(legacy.resume(owner, original.runId(),
                new AgentRun.Input(original.nextAction().questionId(), original.version(), courseId)).status())
                .isEqualTo(Status.QUEUED);
        assertThat(legacy.events(owner, original.runId(), 0)).extracting(Event::type)
                .containsOnlyOnce("input.accepted");
    }

    @Test
    void nativeDeploymentAcceptsOriginalChatRequestsWithAnOwnedFollowUp() throws Exception {
        mvc.perform(get("/agent/capabilities").header("Token", token))
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(jsonPath("$.data.engine").value("native"))
                .andExpect(jsonPath("$.data.modes").isNotEmpty());
        var response = mvc.perform(post("/chat/send").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("content", "请建立学习档案", "mode", "auto"))))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.needReply").value(true))
                .andExpect(jsonPath("$.data.mode").value("profile_build")).andReturn();
        var data = json.readTree(response.getResponse().getContentAsString()).path("data");
        String sessionId = data.path("sessionId").asText();
        try {
            assertThat(data.path("eventId").asText()).startsWith("native-chat:");
            mvc.perform(get("/chat/messages").param("sessionId", sessionId).header("Token", token))
                    .andExpect(jsonPath("$.data.length()").value(2));
        } finally {
            mvc.perform(delete("/chat/sessions/{id}", sessionId).header("Token", token))
                    .andExpect(jsonPath("$.code").value(200));
        }
    }

    @Test
    void selectedStageTaskStillRequiresServerSideOwnershipValidation() {
        var run = store.create(owner, new AgentRun.Create("route-owned-stage", null, "请生成学习路径", null,
                AgentRun.Mode.AUTO, null, null));
        assertThat(run.nextAction().fields()).containsExactly("targetTaskId");
        var next = store.resume(owner, run.runId(), new AgentRun.Input(run.nextAction().questionId(), run.version(),
                null, null, null, session));
        assertThat(next.status()).isEqualTo(Status.QUEUED);

        assertThat(new AgentRunWorker(store, catalog, fixtureQa(), safety, planner, conversationContext).processNext()).isTrue();
        assertThat(store.get(owner, run.runId()).error()).isEqualTo("PLANNING_UNAVAILABLE");
    }

    @Test
    void stopsWhenRepeatedLeaseFailuresExhaustRecoveryBudget() {
        var run = store.create(owner, new AgentRun.Create("recovery-budget", null, QUESTION, courseId));
        var first = store.claim();
        assertThat(first.id()).isEqualTo(run.runId());
        expireLease(run.runId());
        var second = store.claim();
        assertThat(second.token()).isNotEqualTo(first.token());
        expireLease(run.runId());
        assertThat(store.claim()).isNull();
        var finished = store.get(owner, run.runId());
        assertThat(finished.status()).isEqualTo(Status.FAILED);
        assertThat(finished.error()).isEqualTo("RECOVERY_BUDGET_EXCEEDED");
        assertThat(finished.attempts()).isEqualTo(2);
        assertThat(store.events(owner, run.runId(), 0)).extracting(Event::type)
                .containsExactly("run.accepted", "run.started", "run.recovered", "run.failed");
    }

    @Test
    void rejectsConfirmationAfterDraftExpiration() {
        var run = store.create(owner, new AgentRun.Create("expiry-confirm", null, QUESTION, courseId));
        var draft = new AgentRun.Draft(UUID.randomUUID().toString(), 1, "base", AgentRun.Mode.PROFILE,
                courseId, null, Map.of());
        store.draftReady(store.claim(), draft);
        jdbc.update("UPDATE agent_run SET expires_at = CURRENT_TIMESTAMP(6) - INTERVAL 1 SECOND WHERE run_id = ?",
                run.runId());

        var finished = store.confirm(owner, run.runId(), new AgentRun.Confirm(draft.draftId(), 1, draft.baseVersion()),
                (user, saved) -> { throw new AssertionError("expired draft cannot write"); });
        assertThat(finished.status()).isEqualTo(Status.EXPIRED);
        assertThat(finished.result()).isNull();
        assertThat(finished.error()).isEqualTo("RUN_EXPIRED");
        assertThat(store.events(owner, run.runId(), 0)).extracting(Event::type).endsWith("run.expired");
    }

    @Test
    void handlesAnUnauthorizedProviderAsARunFailureWithoutCitations() throws Exception {
        var provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        provider.createContext("/chat/completions", call -> {
            call.sendResponseHeaders(401, -1);
            call.close();
        });
        provider.start();
        try {
            var gateway = new DeepSeekModelGateway(json, "http://127.0.0.1:" + provider.getAddress().getPort(),
                    "synthetic-invalid-key", "fixture-model");
            var qa = new VerifiedCourseQa(catalog, retrieval, gateway, json);
            var run = store.create(owner, new AgentRun.Create("unauthorized-provider", null, QUESTION, courseId));
            assertThat(new AgentRunWorker(store, catalog, qa, safety, planner, conversationContext).processNext()).isTrue();
            var failed = store.get(owner, run.runId());
            assertThat(failed.status()).isEqualTo(Status.FAILED);
            assertThat(failed.error()).isEqualTo("MODEL_UNAUTHORIZED");
            assertThat(failed.result().path("citations")).isEmpty();
            assertThat(failed.result().path("trust").path("passed").asBoolean(true)).isFalse();
            assertThat(store.events(owner, run.runId(), 0)).extracting(Event::type).endsWith("run.failed");
        } finally {
            provider.stop(0);
        }
    }

    private void expireLease(String runId) {
        jdbc.update("UPDATE agent_run SET lease_until = CURRENT_TIMESTAMP(6) - INTERVAL 1 SECOND WHERE run_id = ?",
                runId);
    }

    private AgentRun.View createAfterSignal(AgentRun.Create create, CountDownLatch start) {
        try {
            start.await();
            return store.create(owner, create);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(error);
        }
    }

    private VerifiedCourseQa fixtureQa() {
        var mock = mock(VerifiedCourseQa.class);
        when(mock.answer(any(), any(), any(), any(), any())).thenAnswer(call -> {
            Consumer<VerifiedCourseQa.Stage> steps = call.getArgument(4);
            steps.accept(VerifiedCourseQa.Stage.VERIFYING);
            return new VerifiedCourseQa.Result("TCP 会重传。", List.of(), Map.of("passed", true));
        });
        return mock;
    }
}
