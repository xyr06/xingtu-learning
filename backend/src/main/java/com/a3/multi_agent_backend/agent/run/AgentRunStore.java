package com.a3.multi_agent_backend.agent.run;

import com.a3.multi_agent_backend.agent.AgentEngineSelection;
import com.a3.multi_agent_backend.agent.retrieval.Bm25CourseRetrieval;
import com.a3.multi_agent_backend.agent.run.AgentRun.Mode;
import com.a3.multi_agent_backend.agent.run.AgentRun.Planning;
import com.a3.multi_agent_backend.agent.run.AgentRun.Status;
import com.a3.multi_agent_backend.agent.verification.QaAnswer;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiFunction;

@Repository
public class AgentRunStore {
    private static final int MAX_ATTEMPTS = 2;
    private static final int HISTORY_BATCH_SIZE = 100;
    private static final String INPUT_PROMPT = "请选择要用于答疑的课程资料。";
    private static final Planning EMPTY_PLANNING = new Planning(null, null, null, null, null, null, null, null);
    // Match the case, accent and space rules of agent_run.uk_agent_request without retaining the request ID.
    private static final String REQUEST_KEY = """
            UNHEX(SHA2(WEIGHT_STRING(CAST(%s AS CHAR CHARACTER SET utf8mb4) COLLATE utf8mb4_unicode_ci AS CHAR(64)), 256))
            """;
    private static final String COLUMNS = """
            run_id, session_id, user_id, request_hash, status, version, event_seq, question_id,
            expires_at, attempts, lease_token, result_json, error_code, history_cleared_at, created_at
            """;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final TransactionTemplate confirmationTx;
    private final AgentEngineSelection engine;
    @Value("${agent.runtime.max-active-per-user:3}")
    private int maxActivePerUser = 3;
    @Value("${agent.runtime.max-queued:64}")
    private int maxQueued = 64;
    @Value("${agent.runtime.max-runs-per-24h:120}")
    private int maxRunsPer24h = 120;
    private final ObjectMapper json;
    private final RowMapper<Row> mapper = (rs, ignored) -> new Row(
            rs.getString("run_id"), rs.getString("session_id"), rs.getString("user_id"), rs.getString("request_hash"),
            Status.valueOf(rs.getString("status")), rs.getLong("version"), rs.getLong("event_seq"),
            rs.getString("question_id"), rs.getTimestamp("expires_at").toInstant(), rs.getInt("attempts"),
            rs.getString("lease_token"), rs.getString("result_json"), rs.getString("error_code"),
            rs.getTimestamp("history_cleared_at") != null, rs.getObject("created_at", LocalDateTime.class));

    public AgentRunStore(JdbcTemplate jdbc, TransactionTemplate tx, ObjectMapper json, AgentEngineSelection engine) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.engine = engine;
        this.confirmationTx = new TransactionTemplate(tx.getTransactionManager());
        this.confirmationTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.json = json;
    }

    AgentRun.View create(String user, AgentRun.Create request) {
        return createChat(user, request, false,
                (request.mode() == null || request.mode() == Mode.LEARNING_QA) && request.courseId() == null ? "courseId" : null);
    }

    AgentRun.View createChat(String user, AgentRun.Create request, boolean paused, String chatField) {
        String requestHash = Bm25CourseRetrieval.sha256(write(request));
        return confirmationTx.execute(status -> {
            lockAdmission();
            Row previous = byClientRequestForUpdate(user, request.clientRequestId());
            if (previous != null) {
                return idempotentView(previous, requestHash);
            }
            if (Boolean.TRUE.equals(jdbc.queryForObject(("""
                    SELECT EXISTS (SELECT 1 FROM agent_run_deleted_request
                        WHERE user_id = ? AND request_key = %s AND expires_at > CURRENT_TIMESTAMP(6))
                    """).formatted(REQUEST_KEY.formatted("?")), Boolean.class, user, request.clientRequestId()))) {
                throw new BusinessException(410, "此请求对应的任务已删除，再次提交可开始新任务");
            }
            if (!engine.nativeEngine()) {
                throw new BusinessException(ErrorCode.AGENT_ENGINE_DISABLED.getCode(),
                        "当前部署使用旧版星图，可继续查看和处理已有的原生运行。");
            }
            if (request.sessionId() != null) {
                if (jdbc.queryForList("SELECT id FROM chat_session WHERE id = ? AND user_id = ? FOR UPDATE",
                        String.class, request.sessionId(), user).isEmpty()) {
                    throw notFound();
                }
                var active = jdbc.queryForList("""
                        SELECT run_id FROM agent_run WHERE user_id = ? AND session_id = ?
                            AND status IN ('QUEUED','RUNNING','WAITING_INPUT','WAITING_CONFIRMATION')
                            AND (? = FALSE OR status IN ('QUEUED','RUNNING') OR client_request_id LIKE 'chat:aside:%')
                        FOR UPDATE
                        """, String.class, user, request.sessionId(), request.mode() == Mode.LEARNING_QA
                        && request.courseId() != null && request.clientRequestId().startsWith("chat:aside:"));
                if (!active.isEmpty()) {
                    Row replay = byClientRequestForUpdate(user, request.clientRequestId());
                    if (replay != null) {
                        return idempotentView(replay, requestHash);
                    }
                    throw conflict("该会话中已有活动任务");
                }
            }
            String id = UUID.randomUUID().toString();
            Mode mode = request.mode() == Mode.AUTO ? AgentIntentRouter.resolve(request.message()) : request.mode();
            Planning planning = mode == Mode.PROFILE ? ProfileMessage.fill(request.message(), request.planning())
                    : request.planning();
            var input = new State(request.message(), request.courseId(), null, null,
                    mode, request.targetTaskId(), planning, paused, chatField);
            List<String> missing = input.missing();
            String questionId = missing.isEmpty() ? null : UUID.randomUUID().toString();
            Status initial = questionId == null ? Status.QUEUED : Status.WAITING_INPUT;
            checkUserQuota(user);
            if (initial == Status.QUEUED) {
                checkQueue();
            }
            jdbc.update("""
                    INSERT INTO agent_run
                    (run_id, user_id, session_id, client_request_id, request_hash, status, question_id, expires_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP(6) + INTERVAL 24 HOUR)
                    ON DUPLICATE KEY UPDATE run_id = run_id
                    """, id, user, request.sessionId(), request.clientRequestId(), requestHash, initial.name(), questionId);
            Row created = byClientRequestForUpdate(user, request.clientRequestId());
            if (created == null) {
                throw conflict("该会话中已有正在执行或等待输入的任务");
            }
            if (!id.equals(created.id())) {
                return idempotentView(created, requestHash);
            }
            jdbc.update("""
                    INSERT INTO agent_run_usage(run_id, user_id, created_at)
                    SELECT run_id, user_id, created_at FROM agent_run WHERE run_id = ?
                    """, id);
            append(created.id(), created.seq() + 1, "run.accepted", Map.of("status", initial.name()));
            long sequence = created.seq() + 1;
            if (questionId != null) {
                requireInput(created.id(), ++sequence, created.version(), questionId, input, missing);
            }
            checkpoint(created.id(), sequence, initial.name(), input);
            return view(owned(user, id, false));
        });
    }

    AgentRun.View resume(String user, String id, AgentRun.Input input) {
        return resumeChat(user, id, input, null, null);
    }

    AgentRun.View resumeChat(String user, String id, AgentRun.Input input, String chatField, String sourceMessageId) {
        return confirmationTx.execute(status -> {
            lockAdmission();
            Row row = owned(user, id, true);
            String hash = Bm25CourseRetrieval.sha256(write(input));
            var prior = jdbc.queryForList("""
                    SELECT input_hash FROM agent_run_input WHERE run_id = ? AND question_id = ?
                    """, String.class, id, input.questionId());
            if (!prior.isEmpty()) {
                if (hash.equals(prior.get(0))) {
                    return view(row);
                }
                throw conflict("该追问已接受其他输入");
            }
            State previous = loadCheckpoint(id, row.seq());
            if (previous.paused()) throw conflict("任务已暂停，请在星图回复「继续」");
            if (Objects.equals(previous.answeredQuestion(), input.questionId())
                    && Objects.equals(previous.answeredVersion(), input.expectedVersion())
                    && Objects.equals(previous.courseId(), input.courseId()) && input.planning() == null
                    && input.mode() == null && input.targetTaskId() == null) {
                return view(row);
            }
            if (row.status() != Status.WAITING_INPUT || row.version() != input.expectedVersion()
                    || !Objects.equals(row.questionId(), input.questionId())) {
                throw conflict("追问已变化，请刷新任务状态");
            }
            boolean choosingMode = previous.mode() == Mode.AUTO && input.mode() != null && input.mode() != Mode.AUTO;
            Mode mode = choosingMode ? input.mode() : previous.mode();
            String task = previous.taskId();
            if (mode.requiresTask() && (task == null || task.isBlank()) && input.targetTaskId() != null) {
                task = input.targetTaskId().strip();
            }
            var planning = mergedPlanning(previous, input.planning());
            if (choosingMode && mode == Mode.PROFILE) {
                planning = ProfileMessage.fill(previous.message(), planning);
            }
            String pending = previous.chatField();
            if ("courseId".equals(pending) && input.courseId() != null) pending = null;
            if (("weekendMinutes".equals(pending) && planning.weekendMinutes() != null)
                    || ("feedbackChange".equals(pending) && (planning.dailyMinutes() != null
                    || planning.weekendMinutes() != null || planning.deadline() != null || planning.reviewMove() != null))) {
                pending = null;
            }
            Long nextCourse = input.courseId() == null ? previous.courseId() : input.courseId();
            if (mode == Mode.PROFILE && input.courseId() == null && input.planning() != null
                    && input.planning().courseName() != null
                    && !input.planning().courseName().equals(previous.planning().courseName())) nextCourse = null;
            State next = new State(previous.message(), nextCourse,
                    input.questionId(), input.expectedVersion(), mode, task, planning, false,
                    chatField == null ? pending : chatField);
            var missing = next.missing();
            boolean correctedPlanning = !previous.planning().equals(next.planning());
            if (!choosingMode && !correctedPlanning && next.allMissing().size() >= previous.allMissing().size()) {
                throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请补充追问所需的字段");
            }
            String nextQuestion = missing.isEmpty() ? null : UUID.randomUUID().toString();
            Status nextStatus = nextQuestion == null ? Status.QUEUED : Status.WAITING_INPUT;
            if (nextStatus == Status.QUEUED) {
                checkQueue();
            }
            int updated = jdbc.update("""
                    UPDATE agent_run SET status = ?, version = version + 1, question_id = ?
                    WHERE run_id = ? AND expires_at > CURRENT_TIMESTAMP(6)
                    """, nextStatus.name(), nextQuestion, id);
            if (updated == 0) {
                finish(row, Status.EXPIRED, null, "RUN_EXPIRED");
            } else {
                jdbc.update("""
                        INSERT INTO agent_run_input(run_id, question_id, expected_version, input_hash)
                        VALUES (?, ?, ?, ?)
                        """, id, input.questionId(), input.expectedVersion(), hash);
                long sequence = row.seq() + 1;
                append(id, sequence, "input.accepted", sourceMessageId == null ? Map.of("status", nextStatus.name())
                        : Map.of("status", nextStatus.name(), "sourceMessageId", sourceMessageId));
                if (nextQuestion != null) {
                    requireInput(id, ++sequence, row.version() + 1, nextQuestion, next, missing);
                }
                checkpoint(id, sequence, nextStatus.name(), next);
            }
            return view(owned(user, id, false));
        });
    }

    AgentRun.View cancel(String user, String id) {
        Row located = owned(user, id, false);
        if (located.sessionId() != null) return cancelChat(user, located.sessionId(), id);
        return tx.execute(status -> {
            Row row = owned(user, id, true);
            if (!row.status().terminal()) {
                finish(row, Status.CANCELLED, cancelledResult(row), null);
            }
            return view(owned(user, id, false));
        });
    }

    AgentRun.View get(String user, String id) {
        Row row = owned(user, id, false);
        try {
            return view(row);
        } catch (EmptyResultDataAccessException removedCheckpoint) {
            // The run may have been deleted after the initial read.
            owned(user, id, false);
            throw removedCheckpoint;
        }
    }

    String chatQuestionRun(String user, String session, String question) {
        return jdbc.queryForList("""
                SELECT run_id FROM agent_run WHERE user_id = ? AND session_id = ?
                    AND question_id = ? AND status = 'WAITING_INPUT' AND client_request_id LIKE 'chat:%'
                """, String.class, user, session, question).stream().findFirst().orElseThrow(AgentRunStore::notFound);
    }

    String chatActiveRun(String user, String session) {
        return jdbc.queryForList("""
                SELECT run_id FROM agent_run WHERE user_id = ? AND session_id = ?
                    AND status IN ('QUEUED','RUNNING','WAITING_INPUT','WAITING_CONFIRMATION')
                    AND client_request_id LIKE 'chat:%' AND client_request_id NOT LIKE 'chat:aside:%'
                """, String.class, user, session).stream().findFirst().orElse(null);
    }

    boolean hasRecentChatAnswer(String user, String session) {
        return jdbc.query("""
                SELECT qa_result_json FROM chat_message WHERE user_id=? AND session_id=? AND role='assistant'
                ORDER BY create_time DESC,id DESC LIMIT 1
                """, (rs, index) -> rs.getString(1) != null, user, session).contains(true);
    }

    Long recentChatCourse(String user, String session) {
        var answers = jdbc.queryForList("""
                SELECT qa_result_json FROM chat_message WHERE user_id=? AND session_id=? AND role='assistant'
                ORDER BY create_time DESC,id DESC LIMIT 1
                """, String.class, user, session);
        if (answers.isEmpty() || answers.get(0) == null) return null;
        var answer = readTree(answers.get(0));
        if (!"COURSE_MATERIAL".equals(answer.path("answerSource").asText())) return null;
        var ids = new java.util.HashSet<Long>();
        for (var citation : answer.path("citations")) {
            if (citation.path("courseId").isIntegralNumber()) ids.add(citation.path("courseId").longValue());
        }
        return ids.size() == 1 ? ids.iterator().next() : null;
    }

    State chatState(String user, String session, String id) {
        Row run = owned(user, id, false);
        if (!Objects.equals(session, run.sessionId())) throw notFound();
        return loadCheckpoint(id, run.seq());
    }

    AgentRun.View pauseChat(String user, String session, String id, Planning changes, String messageId) {
        return confirmationTx.execute(status -> {
            Row run = lockChatRun(user, session, id);
            if (run.status().terminal()) return view(run);
            State previous = loadCheckpoint(id, run.seq());
            State paused = new State(previous.message(), previous.courseId(), previous.answeredQuestion(),
                    previous.answeredVersion(), previous.mode(), previous.taskId(), mergedPlanning(previous, changes),
                    true, previous.chatField());
            return saveChatControl(run, paused, "run.paused", messageId);
        });
    }

    AgentRun.View continueChat(String user, String session, String id, String messageId) {
        return confirmationTx.execute(status -> {
            lockAdmission();
            Row run = lockChatRun(user, session, id);
            State previous = loadCheckpoint(id, run.seq());
            if (run.status().terminal() || !previous.paused()) return view(run);
            State continued = new State(previous.message(), previous.courseId(), previous.answeredQuestion(),
                    previous.answeredVersion(), previous.mode(), previous.taskId(), previous.planning(), false, previous.chatField());
            return saveChatControl(run, continued, "run.continued", messageId);
        });
    }

    AgentRun.View cancelChat(String user, String session, String id) {
        return confirmationTx.execute(status -> {
            Row run = lockChatRun(user, session, id);
            if (run.status() == Status.CANCELLED) invalidateChatDrafts(run);
            if (run.status().terminal()) return view(run);
            QaAnswer cancelled = cancelledResult(run);
            finish(run, Status.CANCELLED, cancelled, null);
            if (cancelled != null) publishAnswer(run, cancelled);
            invalidateChatDrafts(run);
            return view(owned(user, id, false));
        });
    }

    private Row lockChatRun(String user, String session, String id) {
        if (jdbc.queryForList("SELECT id FROM chat_session WHERE id = ? AND user_id = ? FOR UPDATE",
                String.class, session, user).isEmpty()) throw notFound();
        Row run = owned(user, id, true);
        if (!Objects.equals(session, run.sessionId())) throw notFound();
        return run;
    }

    private AgentRun.View saveChatControl(Row run, State state, String event, String messageId) {
        boolean waiting = !state.missing().isEmpty();
        Status next = waiting ? Status.WAITING_INPUT : Status.QUEUED;
        if (!waiting) checkQueue();
        String question = waiting ? UUID.randomUUID().toString() : null;
        int changed = jdbc.update("""
                UPDATE agent_run SET status = ?, version = version + 1, question_id = ?,
                    result_json = NULL, lease_token = NULL, lease_until = NULL, attempts = 0
                WHERE run_id = ? AND expires_at > CURRENT_TIMESTAMP(6)
                """, next.name(), question, run.id());
        if (changed == 0) {
            finish(run, Status.EXPIRED, null, "RUN_EXPIRED");
        } else {
            long sequence = run.seq() + 1;
            append(run.id(), sequence, event, Map.of("status", next.name(), "sourceMessageId", messageId));
            checkpoint(run.id(), sequence, state.paused() ? "PAUSED" : next.name(), state);
        }
        if (state.paused()) invalidateChatDrafts(run);
        return view(owned(run.userId(), run.id(), false));
    }

    private void invalidateChatDrafts(Row run) {
        if (run.status() != Status.WAITING_CONFIRMATION && run.status() != Status.CANCELLED) return;
        jdbc.update("""
                UPDATE chat_artifact SET status = 'superseded', update_time = CURRENT_TIMESTAMP
                WHERE user_id = ? AND session_id = ? AND status = 'draft'
                  AND JSON_UNQUOTE(JSON_EXTRACT(IF(JSON_VALID(payload_json), payload_json, '{}'), '$._nativeChatRun.runId')) = ?
                """, run.userId(), run.sessionId(), run.id());
    }

    AgentRun.View reviseChatProfile(String user, String session, String id, AgentRun.Confirm draft, Planning changes,
                                    String sourceMessageId) {
        return confirmationTx.execute(status -> {
            lockAdmission();
            Row row = lockChatRun(user, session, id);
            if (row.status() != Status.WAITING_CONFIRMATION) throw conflict("画像草稿已经变化");
            var previous = loadCheckpoint(id, row.seq());
            if (previous.mode() != Mode.PROFILE && previous.mode() != Mode.PROFILE_UPDATE) throw notFound();
            var saved = json.convertValue(readTree(row.result()).path("draft"), AgentRun.Draft.class);
            if (!draft.draftId().equals(saved.draftId()) || draft.draftVersion() != saved.draftVersion()
                    || !draft.baseVersion().equals(saved.baseVersion())) throw conflict("画像草稿已有新版本");
            var merged = mergedPlanning(previous, changes);
            if (merged.equals(previous.planning())) throw new BusinessException(400, "请说明要修改的目标、基础、学习时长、截止日期或资源偏好");
            Long revisedCourse=previous.courseId();
            if(changes.courseName()!=null && !Objects.equals(previous.planning().courseName(),changes.courseName()))revisedCourse=null;
            var next=new State(previous.message(),revisedCourse,previous.answeredQuestion(),previous.answeredVersion(),
                    previous.mode(),previous.taskId(),merged);
            Status nextStatus=next.missing().isEmpty()?Status.QUEUED:Status.WAITING_INPUT;
            String nextQuestion=nextStatus==Status.WAITING_INPUT?UUID.randomUUID().toString():null;
            if(nextStatus==Status.QUEUED)checkQueue();
            if (jdbc.update("""
                    UPDATE agent_run SET status = ?, question_id=?, version = version + 1, result_json = NULL, attempts = 0
                    WHERE run_id = ? AND expires_at > CURRENT_TIMESTAMP(6)
                    """, nextStatus.name(),nextQuestion,id) == 0) throw conflict("画像草稿已过期，请重新发起");
            long sequence = row.seq() + 1;
            append(id, sequence, "input.accepted", Map.of("status", nextStatus.name(), "sourceMessageId", sourceMessageId));
            checkpoint(id, sequence, nextStatus.name(),next);
            invalidateChatDrafts(row);
            return view(owned(user, id, false));
        });
    }

    private void lockAdmission() {
        jdbc.queryForObject("SELECT lock_id FROM agent_run_admission WHERE lock_id = 1 FOR UPDATE", Integer.class);
    }

    private static Planning mergedPlanning(State state, Planning changes) {
        var previous = state.planning();
        var merged = previous.merge(changes);
        // Repair legacy checkpoints that mistakenly consumed the subject as goal/foundation.
        if (state.mode() == Mode.PROFILE && state.courseId() == null && previous.courseName() == null
                && changes != null && changes.courseName() != null) {
            merged = new Planning(Objects.equals(merged.goal(), changes.courseName()) ? null : merged.goal(),
                    Objects.equals(merged.foundation(), changes.courseName()) ? null : merged.foundation(),
                    merged.deadline(), merged.dailyMinutes(), merged.startDate(), merged.weekendMinutes(),
                    merged.weakPoints(), merged.preferences(), merged.reviewMove(), merged.learningHistory(),
                    merged.availableSlots(), changes.courseName(), merged.discovery(), merged.examDate(), merged.weekdaysOnly());
        }
        if (state.mode() == Mode.PROFILE && !Boolean.TRUE.equals(previous.weekdaysOnly()) && previous.weekendMinutes() == null
                && previous.dailyMinutes() != null && merged.weekendMinutes() == null
                && !Objects.equals(previous.dailyMinutes(), merged.dailyMinutes())) {
            return merged.merge(new Planning(null, null, null, null, null, previous.dailyMinutes(), null, null));
        }
        return merged;
    }

    private void checkUserQuota(String owner) {
        jdbc.update("DELETE FROM agent_run_usage WHERE created_at <= CURRENT_TIMESTAMP(6) - INTERVAL 24 HOUR");
        var active = jdbc.query("""
                SELECT r.run_id, r.status,
                    LEFT(JSON_UNQUOTE(JSON_EXTRACT(c.state_json, '$.message')), 80) AS title
                FROM agent_run r
                LEFT JOIN agent_checkpoint c ON c.run_id = r.run_id
                    AND c.sequence = (SELECT MIN(seed.sequence) FROM agent_checkpoint seed WHERE seed.run_id = r.run_id)
                WHERE r.user_id = ?
                    AND r.status IN ('QUEUED','RUNNING','WAITING_INPUT','WAITING_CONFIRMATION')
                    AND r.expires_at > CURRENT_TIMESTAMP(6)
                ORDER BY r.created_at DESC, r.run_id
                """, (row, ignored) -> {
            String title = row.getString("title");
            return Map.of("runId", row.getString("run_id"), "status", row.getString("status"),
                    "title", title == null || title.isBlank() ? "星图任务" : title.replaceAll("\\s+", " ").strip());
        }, owner);
        if (active.size() >= maxActivePerUser) {
            throw new BusinessException(429,
                    "当前活动任务已占用 %d/%d，请完成或取消一个任务后重试".formatted(active.size(), maxActivePerUser),
                    Map.of("activeCount", active.size(), "activeLimit", maxActivePerUser, "activeRuns", active));
        }
        int recent = jdbc.queryForObject("""
                SELECT COUNT(*) FROM agent_run_usage WHERE user_id = ?
                    AND created_at > CURRENT_TIMESTAMP(6) - INTERVAL 24 HOUR
                """, Integer.class, owner);
        if (recent >= maxRunsPer24h) {
            throw new BusinessException(429, "已达到过去 24 小时的任务额度");
        }
    }

    private void checkQueue() {
        int count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM agent_run WHERE status = 'QUEUED' AND expires_at > CURRENT_TIMESTAMP(6)
                """, Integer.class);
        if (count >= maxQueued) {
            throw new BusinessException(429, "Agent 队列暂满，请稍后重试");
        }
    }

    List<AgentRun.Activity> list(String user) {
        return jdbc.query("""
                SELECT r.run_id, r.session_id, r.status, r.created_at,
                    JSON_UNQUOTE(JSON_EXTRACT(c.state_json, '$.mode')) AS mode
                FROM agent_run r JOIN agent_checkpoint c ON c.run_id = r.run_id
                    AND c.sequence = (SELECT MAX(seed.sequence) FROM agent_checkpoint seed WHERE seed.run_id = r.run_id)
                WHERE r.user_id = ? ORDER BY r.created_at DESC, r.run_id LIMIT 20
                """, (rs, ignored) -> {
            Mode mode = Mode.parse(rs.getString("mode"));
            return new AgentRun.Activity(rs.getString("run_id"), rs.getString("session_id"),
                    Status.valueOf(rs.getString("status")), mode == null ? Mode.LEARNING_QA : mode,
                    rs.getTimestamp("created_at").toInstant());
        }, user);
    }

    AgentRun.Trace trace(String user, String id, long after) {
        return tx.execute(status -> {
            Row run = owned(user, id, true);
            if (after < 0 || after > run.seq()) {
                throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "事件游标无效");
            }
            var calls = run.result() == null ? MissingNode.getInstance() : readTree(run.result()).at("/trust/modelCalls");
            Integer modelCalls = calls.isIntegralNumber() ? calls.asInt() : null;
            if (run.historyCleared()) {
                return new AgentRun.Trace(List.of(), 0, null, run.attempts(), modelCalls, true);
            }
            var times = jdbc.query("""
                    SELECT MIN(created_at) AS accepted, MAX(created_at) AS latest,
                        MIN(CASE WHEN event_type = 'step.started' THEN created_at END) AS first_step
                    FROM agent_event WHERE run_id = ?
                    """, (rs, ignored) -> new java.sql.Timestamp[]{
                    rs.getTimestamp(1), rs.getTimestamp(2), rs.getTimestamp(3)}, id).get(0);
            long elapsed = times[0] == null ? 0 : Duration.between(times[0].toInstant(), times[1].toInstant()).toMillis();
            Long first = times[2] == null ? null : Duration.between(times[0].toInstant(), times[2].toInstant()).toMillis();
            return new AgentRun.Trace(events(user, id, after), elapsed, first, run.attempts(), modelCalls, false);
        });
    }

    AgentRun.View confirm(String user, String id, AgentRun.Confirm input,
                         BiFunction<String, AgentRun.Draft, Map<String, Object>> commit) {
        return confirmationTx.execute(status -> {
            Row row = owned(user, id, true);
            JsonNode saved = row.result() == null ? MissingNode.getInstance() : readTree(row.result());
            if (row.status() == Status.SUCCEEDED && saved.has("confirmation")) {
                if (input.equals(json.convertValue(saved.path("confirmation"), AgentRun.Confirm.class))) {
                    return view(row);
                }
                throw conflict("该任务已确认其他草稿");
            }
            if (row.status() != Status.WAITING_CONFIRMATION) {
                throw conflict("任务没有待确认的草稿");
            }
            if (Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT expires_at <= CURRENT_TIMESTAMP(6) FROM agent_run WHERE run_id = ? FOR UPDATE",
                    Boolean.class, id))) {
                finish(row, Status.EXPIRED, null, "RUN_EXPIRED");
                return view(owned(user, id, false));
            }
            AgentRun.Draft draft = json.convertValue(saved.path("draft"), AgentRun.Draft.class);
            if (!input.draftId().equals(draft.draftId()) || input.draftVersion() != draft.draftVersion()
                    || !input.baseVersion().equals(draft.baseVersion())) {
                throw conflict("草稿版本不匹配，请刷新后再确认");
            }
            Map<String, Object> committed = commit.apply(user, draft);
            finish(row, Status.SUCCEEDED, Map.of("confirmation", input, "committed", committed), null);
            return view(owned(user, id, false));
        });
    }

    /** The chat deletion transaction holds the session row lock until it deletes the session. */
    public void deleteForSession(String user, String sessionId) {
        jdbc.update("DELETE FROM agent_run WHERE user_id = ? AND session_id = ?", user, sessionId);
        jdbc.update("DELETE FROM chat_tcp_practice WHERE user_id = ? AND session_id = ?", user, sessionId);
    }

    void delete(String user, String id) {
        confirmationTx.executeWithoutResult(status -> {
            lockAdmission();
            owned(user, id, true);
            jdbc.update(("""
                    INSERT INTO agent_run_deleted_request(user_id, request_key, expires_at)
                    SELECT user_id, %s, CURRENT_TIMESTAMP(6) + INTERVAL 24 HOUR
                    FROM agent_run WHERE run_id = ? AND user_id = ?
                    ON DUPLICATE KEY UPDATE expires_at = CURRENT_TIMESTAMP(6) + INTERVAL 24 HOUR
                    """).formatted(REQUEST_KEY.formatted("client_request_id")), id, user);
            jdbc.update("DELETE FROM agent_run WHERE run_id = ? AND user_id = ?", id, user);
        });
    }

    void clearExpiredDeletedRequests() {
        jdbc.update("DELETE FROM agent_run_deleted_request WHERE expires_at <= CURRENT_TIMESTAMP(6)");
    }

    int clearExpiredHistory(int retentionDays) {
        return confirmationTx.execute(status -> {
            var expired = jdbc.query("SELECT " + COLUMNS + """
                    FROM agent_run WHERE history_cleared_at IS NULL
                        AND updated_at <= CURRENT_TIMESTAMP(6) - INTERVAL ? DAY
                        AND status IN ('SUCCEEDED','FAILED','CANCELLED','EXPIRED')
                    ORDER BY updated_at, run_id LIMIT ? FOR UPDATE SKIP LOCKED
                    """, mapper, retentionDays, HISTORY_BATCH_SIZE);
            for (Row run : expired) {
                State latest = loadCheckpoint(run.id(), run.seq());
                // The task list needs the mode, and older input retries still use the last accepted cursor.
                State receipt = new State(null, latest.courseId(), latest.answeredQuestion(), latest.answeredVersion(),
                        latest.mode(), null, null);
                jdbc.update("DELETE FROM agent_checkpoint WHERE run_id = ?", run.id());
                checkpoint(run.id(), run.seq(), "HISTORY_CLEARED", receipt);
                jdbc.update("DELETE FROM agent_event WHERE run_id = ?", run.id());
                jdbc.update("""
                        UPDATE agent_run SET history_cleared_at = CURRENT_TIMESTAMP(6), updated_at = updated_at
                        WHERE run_id = ?
                        """, run.id());
            }
            return expired.size();
        });
    }

    List<AgentRun.Event> events(String user, String id, long after) {
        owned(user, id, false);
        return jdbc.query("""
                SELECT e.run_id, e.event_seq, e.created_at, e.event_type, e.payload_json
                FROM agent_event e JOIN agent_run r ON r.run_id = e.run_id
                WHERE e.run_id = ? AND r.user_id = ? AND e.event_seq > ?
                ORDER BY e.event_seq LIMIT 100
                """, (rs, ignored) -> new AgentRun.Event(rs.getString(1), rs.getLong(2),
                rs.getTimestamp(3).toInstant(), rs.getString(4), readTree(rs.getString(5))), id, user, after);
    }

    Lease claim() {
        return tx.execute(status -> {
            Row row = one("SELECT " + COLUMNS + """
                    FROM agent_run
                    WHERE status = 'QUEUED' OR (status = 'RUNNING' AND lease_until <= CURRENT_TIMESTAMP(6))
                        OR (status IN ('WAITING_INPUT','WAITING_CONFIRMATION') AND expires_at <= CURRENT_TIMESTAMP(6))
                    ORDER BY created_at, run_id LIMIT 1 FOR UPDATE SKIP LOCKED
                    """);
            if (row == null) {
                return null;
            }
            if (row.status() == Status.WAITING_INPUT || row.status() == Status.WAITING_CONFIRMATION || jdbc.queryForObject("""
                    SELECT expires_at <= CURRENT_TIMESTAMP(6) FROM agent_run WHERE run_id = ?
                    """, Boolean.class, row.id()) == Boolean.TRUE) {
                finish(row, Status.EXPIRED, null, "RUN_EXPIRED");
                return null;
            }
            if (row.attempts() >= MAX_ATTEMPTS) {
                finish(row, Status.FAILED, null, "RECOVERY_BUDGET_EXCEEDED");
                return null;
            }
            String token = UUID.randomUUID().toString();
            jdbc.update("""
                    UPDATE agent_run SET status = 'RUNNING', version = version + 1, attempts = attempts + 1,
                        lease_token = ?, lease_until = CURRENT_TIMESTAMP(6) + INTERVAL 150 SECOND
                    WHERE run_id = ?
                    """, token, row.id());
            append(row.id(), row.seq() + 1, row.status() == Status.RUNNING ? "run.recovered" : "run.started",
                    Map.of("attempt", row.attempts() + 1));
            State input = loadCheckpoint(row.id(), row.seq());
            return new Lease(row.id(), token, input, row.userId(), row.sessionId(), row.createdAt());
        });
    }

    boolean active(Lease lease) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM agent_run WHERE run_id = ? AND status = 'RUNNING' AND lease_token = ?
                    AND lease_until > CURRENT_TIMESTAMP(6) AND expires_at > CURRENT_TIMESTAMP(6)
                """, Integer.class, lease.id(), lease.token()) > 0;
    }

    void step(Lease lease, String stage) {
        tx.executeWithoutResult(status -> {
            Row row = leased(lease);
            if (row != null) {
                long sequence = row.seq() + 1;
                append(row.id(), sequence, "step.started", Map.of("stage", stage));
                checkpoint(row.id(), sequence, stage, lease.input());
            }
        });
    }

    void complete(Lease lease, Status terminal, Object result, String error) {
        tx.executeWithoutResult(status -> {
            if (result instanceof QaAnswer && lease.sessionId() != null && jdbc.queryForList(
                    "SELECT id FROM chat_session WHERE id=? AND user_id=? FOR UPDATE",
                    String.class, lease.sessionId(), lease.owner()).isEmpty()) return;
            Row row = leased(lease);
            if (row != null) {
                finish(row, terminal, result, error);
                if (result instanceof QaAnswer answer && row.sessionId() != null) publishAnswer(row, answer);
            }
        });
    }

    private QaAnswer cancelledResult(Row row) {
        return loadCheckpoint(row.id(), row.seq()).mode() == Mode.LEARNING_QA ? QaAnswer.cancelled() : null;
    }

    private void publishAnswer(Row run, QaAnswer answer) {
        // Only runs created by a chat turn have a source message. Run-only callers read their receipt instead.
        int published = jdbc.update("""
                INSERT INTO chat_message (id, session_id, user_id, role, content, qa_result_json)
                SELECT ?, m.session_id, m.user_id, 'assistant', ?, ? FROM chat_message m
                JOIN agent_run r ON r.run_id=? AND r.client_request_id IN (CONCAT('chat:', m.id), CONCAT('chat:aside:', m.id))
                WHERE m.session_id=? AND m.user_id=? AND m.role='user'
                """, run.id().replace("-", ""), answer.answer(), write(answer), run.id(), run.sessionId(), run.userId());
        if (published > 0) {
            jdbc.update("UPDATE chat_session SET update_time=CURRENT_TIMESTAMP WHERE id=? AND user_id=?", run.sessionId(), run.userId());
        }
    }

    void draftReady(Lease lease, AgentRun.Draft draft) {
        tx.executeWithoutResult(status -> {
            Row row = leased(lease);
            if (row == null) {
                return;
            }
            jdbc.update("""
                    UPDATE agent_run SET status = 'WAITING_CONFIRMATION', version = version + 1, result_json = ?,
                        lease_token = NULL, lease_until = NULL
                    WHERE run_id = ?
                    """, write(Map.of("draft", draft)), row.id());
            long sequence = row.seq() + 1;
            append(row.id(), sequence, "draft.ready", Map.of("draftId", draft.draftId(),
                    "draftVersion", draft.draftVersion(), "baseVersion", draft.baseVersion()));
            checkpoint(row.id(), sequence, "WAITING_CONFIRMATION", lease.input());
        });
    }

    private void requireInput(String id, long sequence, long version, String questionId, State state,
                              List<String> missing) {
        append(id, sequence, "input.required", Map.of("questionId", questionId, "version", version,
                "prompt", prompt(state), "fields", missing));
    }

    private void finish(Row row, Status status, Object result, String error) {
        jdbc.update("""
                UPDATE agent_run SET status = ?, version = version + 1, result_json = ?, error_code = ?,
                    question_id = NULL, lease_token = NULL, lease_until = NULL
                WHERE run_id = ?
                """, status.name(), result == null ? null : write(result), error, row.id());
        String type = switch (status) {
            case SUCCEEDED -> "run.completed";
            case FAILED -> "run.failed";
            case CANCELLED -> "run.cancelled";
            case EXPIRED -> "run.expired";
            default -> throw new IllegalArgumentException("Terminal run state required");
        };
        append(row.id(), row.seq() + 1, type,
                error == null ? Map.of("status", status.name()) : Map.of("status", status.name(), "error", error));
    }

    private void append(String id, long sequence, String type, Map<String, Object> payload) {
        jdbc.update("INSERT INTO agent_event(run_id, event_seq, event_type, payload_json) VALUES (?, ?, ?, ?)",
                id, sequence, type, write(payload));
        jdbc.update("UPDATE agent_run SET event_seq = ? WHERE run_id = ?", sequence, id);
    }

    private void checkpoint(String id, long sequence, String node, State input) {
        jdbc.update("""
                INSERT INTO agent_checkpoint(run_id, sequence, node, schema_version, state_json)
                VALUES (?, ?, ?, 1, ?)
                """, id, sequence, node, write(input));
    }

    private State loadCheckpoint(String id, long sequence) {
        String value = jdbc.queryForObject("""
                SELECT state_json FROM agent_checkpoint WHERE run_id = ? AND sequence <= ?
                ORDER BY sequence DESC LIMIT 1 FOR SHARE
                """, String.class, id, sequence);
        try {
            return json.readValue(value, State.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Invalid Agent checkpoint", exception);
        }
    }

    private Row leased(Lease lease) {
        return one("SELECT " + COLUMNS + """
                FROM agent_run WHERE run_id = ? AND status = 'RUNNING' AND lease_token = ?
                    AND lease_until > CURRENT_TIMESTAMP(6) AND expires_at > CURRENT_TIMESTAMP(6) FOR UPDATE
                """, lease.id(), lease.token());
    }

    private Row byClientRequestForUpdate(String user, String request) {
        return one("SELECT " + COLUMNS + " FROM agent_run WHERE user_id = ? AND client_request_id = ? FOR UPDATE",
                user, request);
    }

    private Row owned(String user, String id, boolean lock) {
        Row row = one("SELECT " + COLUMNS + " FROM agent_run WHERE run_id = ? AND user_id = ?"
                + (lock ? " FOR UPDATE" : ""), id, user);
        if (row == null) {
            throw notFound();
        }
        return row;
    }

    private Row one(String sql, Object... args) {
        try {
            return jdbc.queryForObject(sql, mapper, args);
        } catch (EmptyResultDataAccessException ignored) {
            return null;
        }
    }

    private AgentRun.View idempotentView(Row row, String hash) {
        if (!row.requestHash().equals(hash)) {
            throw conflict("同一个 clientRequestId 已用于其他请求");
        }
        return view(row);
    }

    private AgentRun.View view(Row row) {
        AgentRun.NextAction nextAction = null;
        if (row.questionId() != null) {
            State state = loadCheckpoint(row.id(), row.seq());
            nextAction = new AgentRun.NextAction(row.questionId(), prompt(state), state.missing());
        }
        return new AgentRun.View(row.id(), row.sessionId(), row.status(), row.version(), row.seq(),
                row.attempts(), row.expiresAt(), nextAction,
                row.result() == null ? null : readTree(row.result()), row.error(), row.historyCleared());
    }

    private static String prompt(State state) {
        if (state.paused()) return "任务已暂停，请在星图回复「继续」";
        if (state.mode() == Mode.AUTO) {
            return "请先选择这次要执行的学习任务。";
        }
        if (state.mode().requiresTask()) {
            return "请选择要使用的阶段任务。";
        }
        return state.mode() == Mode.LEARNING_QA ? INPUT_PROMPT : "请补充学习画像所需信息。";
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot encode Agent state", exception);
        }
    }

    private JsonNode readTree(String value) {
        try {
            return json.readTree(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Invalid Agent state", exception);
        }
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "任务或会话不存在");
    }

    private static BusinessException conflict(String message) {
        return new BusinessException(409, message);
    }

    record State(String message, Long courseId, String answeredQuestion, Long answeredVersion,
                 Mode mode, String taskId, Planning planning, boolean paused, String chatField) {
        State(String message, Long courseId, String answeredQuestion, Long answeredVersion,
              Mode mode, String taskId, Planning planning) {
            this(message, courseId, answeredQuestion, answeredVersion, mode, taskId, planning, false, null);
        }

        State {
            mode = mode == null ? Mode.LEARNING_QA : mode;
            planning = planning == null ? EMPTY_PLANNING : planning;
        }

        List<String> missing() {
            if (paused) return List.of("continue");
            var fields = allMissing();
            if (mode == Mode.PROFILE && chatField == null && planning.discovery() != null
                    && planning.discovery().dialogue() != null) {
                String chosen = planning.discovery().dialogue().field();
                if (List.of("examScope", "weakPoints", "materials").contains(chosen == null ? "" : chosen)
                        && planning.discovery().next() != null)
                    return List.of("profileDetail");
                if (chosen != null && fields.contains(chosen)) return List.of(chosen);
            }
            return fields.stream().limit(mode == Mode.PROFILE ? 1 : 2).toList();
        }

        List<String> allMissing() {
            var fields = new ArrayList<String>();
            if (mode == Mode.AUTO) {
                return List.of("mode");
            }
            if (mode.requiresTask() && (taskId == null || taskId.isBlank())) {
                return List.of("targetTaskId");
            }
            if (chatField != null) fields.add(chatField);
            if (courseId == null && (mode == Mode.PROFILE && (planning.courseName() == null || planning.courseName().isBlank())
                    || mode == Mode.LEARNING_QA && message.strip().matches("(?:答疑|课程答疑|课程资料答疑|学习问答)[。！!？?]*"))) {
                fields.add("courseId");
            }
            if (mode == Mode.PROFILE_UPDATE && planning.goal() == null && planning.foundation() == null
                    && planning.deadline() == null && planning.dailyMinutes() == null && planning.weekendMinutes() == null
                    && planning.learningHistory() == null && planning.availableSlots() == null
                    && planning.weakPoints() == null && planning.preferences() == null && planning.discovery() == null) {
                fields.add("profileChange");
            }
            if (mode == Mode.PATH_UPDATE && planning.startDate() == null && planning.deadline() == null) {
                fields.add("pathChange");
            }
            if (mode == Mode.PROFILE) {
                if (planning.goal() == null || planning.goal().isBlank()) {
                    fields.add("goal");
                }
                if (planning.foundation() == null || planning.foundation().isBlank()) {
                    fields.add("foundation");
                }
                if (planning.deadline() == null) {
                    fields.add("deadline");
                }
                if (planning.dailyMinutes() == null) {
                    fields.add("dailyMinutes");
                }
                if (fields.isEmpty() && planning.discovery() != null && planning.discovery().next() != null)
                    fields.add("profileDetail");
            }
            return fields;
        }
    }

    record Lease(String id, String token, State input, String owner, String sessionId, LocalDateTime createdAt) {
    }

    private record Row(String id, String sessionId, String userId, String requestHash, Status status, long version,
                       long seq, String questionId, Instant expiresAt, int attempts, String leaseToken,
                       String result, String error, boolean historyCleared, LocalDateTime createdAt) {
    }
}
