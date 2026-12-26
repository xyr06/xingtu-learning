package com.a3.multi_agent_backend.agent.run;

import com.a3.multi_agent_backend.agent.planning.NativeStudyPlanner;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog;
import com.a3.multi_agent_backend.agent.verification.VerifiedCourseQa;
import com.a3.multi_agent_backend.service.ContentSafetyService;
import com.a3.multi_agent_backend.service.DailyPlanProtection;
import com.a3.multi_agent_backend.service.impl.ChatConversationContext;
import com.a3.multi_agent_backend.utils.JwtUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.DayOfWeek;
import java.time.temporal.TemporalAdjusters;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@ActiveProfiles("demo")
@AutoConfigureMockMvc
// Reproduce the legacy rule-based deployment. Model-specific tests supply their own clients.
@org.junit.jupiter.api.Tag("legacy")
@SpringBootTest(properties = {"agent.conversation.model-enabled=false","app.env-imports=optional:file:./.env.m4-unused[.properties]",
        "agent.runtime.worker-enabled=false"})
class NativePlanningIntegrationTest {
    // Isolate orchestration from server configuration admission; model execution remains real or locally stubbed.
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private com.a3.multi_agent_backend.agent.credential.AgentModelConfigService modelAdmission;
    @Autowired private AgentRunStore store;
    @Autowired private PublicCourseCatalog catalog;
    @Autowired private VerifiedCourseQa qa;
    @Autowired private ContentSafetyService safety;
    @Autowired private ChatConversationContext conversationContext;
    @Autowired private NativeStudyPlanner planner;
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JwtUtil jwt;
    @Autowired private ObjectMapper json;
    private AgentRunWorker worker;
    private String user;
    private String token;
    private long course;
    private LocalDate start;

    @BeforeEach
    void prepare() {
        org.mockito.Mockito.doNothing().when(modelAdmission).requireEnabled(org.mockito.ArgumentMatchers.anyString());
        org.mockito.Mockito.doNothing().when(modelAdmission).requireEnabled();
        user = UUID.randomUUID().toString().replace("-", "");
        token = jwt.genToken(Map.of("id", user));
        jdbc.update("INSERT INTO `user` (id, mobile, password) VALUES (?, ?, ?)",
                user, user.substring(0, 18), "isolated-test");
        course = catalog.list().stream().filter(c -> c.courseName().equals("计算机网络")).findFirst().orElseThrow().id();
        start = DailyPlanProtection.today().plusDays(1);
        worker = new AgentRunWorker(store, catalog, qa, safety, planner, conversationContext);
    }

    @Test
    void firstChatTurnBindsReadyMaterialAndRejectsAnotherOwnersMaterial() throws Exception {
        String material = UUID.randomUUID().toString().replace("-", "");
        String foreign = UUID.randomUUID().toString().replace("-", "");
        for (var entry : Map.of(material, user, foreign, "foreign-" + user.substring(0, 12)).entrySet()) {
            jdbc.update("""
                    INSERT INTO agent_material(id,user_id,file_name,file_ext,byte_size,checksum,title,version,status,course_name)
                    VALUES (?,?,'transport.pdf','pdf',100,?,'传输层课件',1,'READY','计算机网络')
                    """, entry.getKey(), entry.getValue(), "a".repeat(64));
        }
        String excerpt = "传输层使用 TCP 进行可靠传输，使用确认与重传处理丢包。";
        jdbc.update("""
                INSERT INTO agent_material_segment(material_id,user_id,version,seq,locator,text,char_count,content_hash)
                VALUES(?,?,1,1,'第 1 页',?,?,?)
                """, material, user, excerpt, excerpt.length(),
                com.a3.multi_agent_backend.agent.retrieval.Bm25CourseRetrieval.sha256(excerpt));
        var opening = new java.util.LinkedHashMap<String, Object>(Map.of("mode", "profile_build",
                "content", "构建画像：学计算机网络，目标是理解 TCP，只学传输层，已会 IP 子网划分，从 "
                        + start + " 开始，" + start.plusDays(14) + " 考试，工作日每天90分钟，周末每天120分钟",
                "profileMaterialIds", List.of(material)));
        var turn = chatTurn(opening);
        opening.put("profileMaterialIds", List.of(foreign));
        var rejected = postJson("/chat/send", opening, token);
        org.assertj.core.api.SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(turn.at("/assistantMessage/artifact/payload/linkedMaterials/0/materialId").asText())
                    .isEqualTo(material);
            softly.assertThat(rejected.path("code").asInt()).isNotEqualTo(200);
            softly.assertThat(turn.at("/assistantMessage/artifact/payload/startDate").asText()).isEqualTo(start.toString());
            softly.assertThat(turn.at("/assistantMessage/artifact/payload/dailyMinutes").asInt()).isEqualTo(90);
            softly.assertThat(turn.at("/assistantMessage/artifact/payload/weekendMinutes").asInt()).isEqualTo(120);
            softly.assertThat(turn.at("/assistantMessage/artifact/payload/weekdaysOnly").asBoolean(true)).isFalse();
        });
        String task = importChatArtifact(turn).path("taskId").asText();
        String session = turn.path("sessionId").asText();
        var path = chatTurn(Map.of("sessionId", session, "mode", "path_build", "startOperation", true,
                "targetTaskId", task, "content", "生成学习路径"));
        assertThat(path.at("/assistantMessage/artifact/payload/learningPath/milestones/1/detail/materialResources/0/materialId")
                .asText()).isEqualTo(material);
        importChatArtifact(path);
        var days = chatTurn(Map.of("sessionId", session, "mode", "daily_plan_build", "startOperation", true,
                "targetTaskId", task, "content", "生成每日计划"));
        assertThat(days.at("/assistantMessage/artifact/payload/dailyPlans/0/dayDetail/blocks/0/resources")
                .findValuesAsText("materialId")).contains(material);
    }

    @Test
    void weekdayOnlyExamBudgetSurvivesConfirmationAndProducesTwelveDays() throws Exception {
        LocalDate first = start.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.MONDAY));
        LocalDate last = first.plusDays(15);
        var profile = process(create(Map.of("mode", "profile", "courseId", course,
                "planning", Map.of("goal", "通过期末", "foundation", "零基础", "dailyMinutes", 120,
                        "weekendMinutes", 0, "examDate", last.plusDays(1).toString(),
                        "startDate", first.toString(), "deadline", last.toString()))));
        assertThat(profile.at("/result/draft/preview/totalBudgetMinutes").asInt()).isEqualTo(1440);
        assertThat(count("SELECT COUNT(*) FROM learning_profile WHERE user_id = ?", user)).isZero();
        var committed = approved(profile).at("/result/committed");
        assertThat(approved(profile).at("/result/committed/profileId").asText()).isEqualTo(committed.path("profileId").asText());
        var task = committed.path("taskId").asText();
        var path = process(create(Map.of("mode", "learning_path", "targetTaskId", task)));
        assertThat(path.at("/result/draft/preview/learningDays").asInt()).isEqualTo(12);
        assertThat(path.at("/result/draft/preview/totalBudgetMinutes").asInt()).isEqualTo(1440);
        approved(path);
        var daily = process(create(Map.of("mode", "daily_plan", "targetTaskId", task)));
        var days = daily.at("/result/draft/preview/dailyPlans");
        assertThat(days).hasSize(12);
        for (var day : days) {
            var date = LocalDate.parse(day.path("date").asText());
            assertThat(date).isBetween(first, last);
            assertThat(date.getDayOfWeek().getValue()).isLessThanOrEqualTo(5);
            assertDayMinutes(day, 120);
        }
        approved(daily);
        var adjusted = process(create(Map.of("mode", "feedback_adjustment", "targetTaskId", task,
                "planning", Map.of("dailyMinutes", 90))));
        assertThat(adjusted.at("/result/draft/preview/dailyPlans")).hasSize(12);
    }

    @Test
    void initialPathAndAllDaysAgreeWithScheduleAndMaterialAvailability() throws Exception {
        var profile = approved(process(create(Map.of("mode", "profile", "courseId", course, "planning",
                Map.of("goal", "解释网络协议的基本工作过程", "foundation", "零基础",
                        "dailyMinutes", 45, "weekendMinutes", 35, "startDate", start.toString(),
                        "deadline", start.plusDays(13).toString()))))).at("/result/committed");
        String task = profile.path("taskId").asText();
        approved(process(create(Map.of("mode", "learning_path", "targetTaskId", task))));
        var daily = process(create(Map.of("mode", "daily_plan", "targetTaskId", task)));
        var draftDays = daily.at("/result/draft/preview/dailyPlans");
        approved(daily);
        var saved = ok(json.readTree(mvc.perform(get("/path/current").header("Token", token)
                        .param("profileId", profile.path("profileId").asText()))
                .andReturn().getResponse().getContentAsString()));
        var persistedDays = saved.path("dailyPlans");
        assertThat(draftDays).hasSize(14);
        assertThat(persistedDays).hasSize(14);
        org.assertj.core.api.SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(saved.at("/milestones/0/title").asText()).isNotEqualTo("续学起点");
            softly.assertThat(saved.at("/milestones/0/segmentType").asText()).isNotEqualTo("replanned");
            for (var schedule : List.of(draftDays, persistedDays)) {
                for (var day : schedule) {
                    var date = LocalDate.parse(day.path("date").asText());
                    int budget = date.getDayOfWeek().getValue() >= 6 ? 35 : 45;
                    var tasks = day.path("tasks");
                    var blocks = day.at("/dayDetail/blocks");
                    int taskMinutes = 0;
                    int blockMinutes = 0;
                    for (var block : blocks) {
                        int index = block.path("taskIndex").asInt();
                        int minutes = block.path("estimatedMinutes").asInt();
                        softly.assertThat(block.path("startMinute").asInt()).as("%s offset", date).isEqualTo(blockMinutes);
                        if (index >= 0) {
                            softly.assertThat(tasks.get(index).path("estimatedMinutes").asInt())
                                    .as("%s task %s", date, index).isEqualTo(minutes);
                        }
                        blockMinutes += minutes;
                    }
                    for (var item : tasks) {
                        int minutes = item.path("estimatedMinutes").asInt();
                        taskMinutes += minutes;
                        var stated = java.util.regex.Pattern.compile("(\\d+)\\s*分钟").matcher(item.path("description").asText());
                        while (stated.find()) softly.assertThat(Integer.parseInt(stated.group(1))).isEqualTo(minutes);
                        softly.assertThat(item.path("title").asText()).as("%s title without material", date)
                                .isNotEqualTo("阅读课程资料");
                    }
                    softly.assertThat(taskMinutes).as("%s tasks total", date).isEqualTo(budget);
                    softly.assertThat(blockMinutes).as("%s blocks total", date).isEqualTo(taskMinutes);
                }
            }
        });
    }

    @Test
    void revisesDraftDeadlineWithoutLosingProfileFieldsAndRejectsStaleEdits() throws Exception {
        var initial = chatTurn(Map.of("content", "我想复习计算机网络，基础一般，每天40分钟，两周后学完。资源偏好是图解。"));
        String firstId = initial.at("/assistantMessage/artifact/artifactId").asText();
        assertThat(firstId).isNotBlank();
        String session = initial.path("sessionId").asText();
        var additional = replyTo(initial, "可用时段是晚上八点后。学习经历是自学到入门，资源偏好是图解。");
        assertThat(additional.at("/assistantMessage/artifact/payload/learningGoal").asText()).isEqualTo("复习计算机网络");
        assertThat(additional.at("/assistantMessage/artifact/payload/foundationLevel").asText()).isEqualTo("基础一般");
        var relative = replyTo(additional, "截止日期改为三周后。");
        var fields = relative.at("/assistantMessage/artifact/payload");
        assertThat(fields.path("deadline").asText()).isEqualTo(start.plusDays(20).toString());
        assertThat(fields.path("dailyMinutes").asInt()).isEqualTo(40);
        assertThat(fields.path("learningGoal").asText()).isEqualTo("复习计算机网络");
        assertThat(fields.path("resourcePreference").toString()).isEqualTo("[\"图解\"]");
        assertThat(fields.path("availableSlots").asText()).isEqualTo("晚上八点后");
        assertThat(fields.path("learningHistory").asText()).isEqualTo("自学到入门");
        assertThat(confirmChatCode(firstId)).isNotEqualTo(200);
        String editId = relative.at("/assistantMessage/artifact/artifactId").asText();
        assertThat(replyTo(relative, "截止日期改为2026-02-30。").at("/assistantMessage/content").asText()).contains("原草稿");
        assertThat(replyTo(relative, "截止日期不要改成四周后。").at("/assistantMessage/content").asText()).contains("已保留");
        String absolute = start.plusDays(23).toString();
        var edit = Map.<String, Object>of("sessionId", session, "mode", "profile_update", "sourceArtifactId", editId,
                "content", "截止日期改为" + absolute + "。");
        var latest = chatTurn(edit);
        assertThat(latest.at("/assistantMessage/artifact/payload/deadline").asText()).isEqualTo(absolute);
        assertThat(postJson("/chat/send", edit, token).path("code").asInt()).isNotEqualTo(200);
        assertThat(confirmChatCode(editId)).isNotEqualTo(200);
        assertThat(count("SELECT COUNT(*) FROM learning_profile WHERE user_id=?", user)).isZero();
        var result = importChatArtifact(latest);
        assertThat(jdbc.queryForObject("SELECT deadline FROM agent_profile_plan_settings WHERE profile_id=?", LocalDate.class,
                result.path("profileId").asText())).isEqualTo(LocalDate.parse(absolute));
        int runs = count("SELECT COUNT(*) FROM agent_run WHERE session_id=?", session);
        int cards = count("SELECT COUNT(*) FROM chat_artifact WHERE session_id=?", session);
        var denial = replyTo(latest, "别帮我生成学习路径");
        assertThat(denial.at("/assistantMessage/content").asText()).contains("已保留");
        assertThat(count("SELECT COUNT(*) FROM agent_run WHERE session_id=?", session)).isEqualTo(runs);
        assertThat(count("SELECT COUNT(*) FROM chat_artifact WHERE session_id=?", session)).isEqualTo(cards);
    }

    @Test
    void completesPlanningAndConfirmationThroughTheOriginalChatEndpoints() throws Exception {
        var first = chatTurn(Map.of("content", "我想复习计算机网络，基础一般，每天45分钟", "courseKnowledgeId", course));
        String sessionId = first.path("sessionId").asText();
        assertThat(first.path("needReply").asBoolean()).isTrue();
        var profile = chatTurn(Map.of("sessionId", sessionId, "content", start.plusDays(13).toString(),
                "eventId", first.path("eventId").asText(), "mode", "profile_build"));
        assertThat(profile.at("/assistantMessage/artifact/type").asText()).isEqualTo("profile");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stage_task WHERE user_id = ?", Integer.class, user)).isZero();
        var importedProfile = importChatArtifact(profile);
        String taskId = importedProfile.path("taskId").asText();
        assertThat(taskId).isNotBlank();

        var path = chatTurn(Map.of("sessionId", sessionId, "content", "构建学习路径", "mode", "path_build",
                "startOperation", true, "targetTaskId", taskId, "pathStartDate", start.toString(),
                "pathEndDate", start.plusDays(5).toString()));
        assertThat(path.at("/assistantMessage/artifact/type").asText()).isEqualTo("path");
        assertThat(path.at("/assistantMessage/artifact/payload/learningPath/endDate").asText()).isEqualTo(start.plusDays(5).toString());
        var savedPath = importChatArtifact(path);
        assertReusedReceipt(path, savedPath);

        var daily = chatTurn(Map.of("sessionId", sessionId, "content", "生成每日计划"));
        assertThat(daily.at("/assistantMessage/artifact/type").asText()).isEqualTo("daily_plan");
        assertThat(daily.at("/assistantMessage/artifact/payload/dailyPlans").size()).isEqualTo(6);
        var savedDaily = importChatArtifact(daily);
        assertReusedReceipt(daily, savedDaily);

        assertThat(planner.prepare(user, AgentRun.Mode.PROFILE_UPDATE, null, taskId,
                new AgentRun.Planning(null, null, null, 40, null, null, null, null)).preview())
                .containsEntry("dailyMinutes", 40);
        var update = chatTurn(Map.of("sessionId", sessionId, "startOperation", true, "content", "更新画像",
                "mode", "profile_update", "targetTaskId", taskId));
        assertThat(update.path("needReply").asBoolean()).isTrue();
        var revised = chatTurn(Map.of("sessionId", sessionId, "eventId", update.path("eventId").asText(),
                "content", "每天改为40分钟"));
        assertThat(revised.at("/assistantMessage/artifact/payload/dailyMinutes").asInt()).isEqualTo(40);
        String profileId = importedProfile.path("profileId").asText();
        assertThat(jdbc.queryForObject("SELECT daily_minutes FROM agent_profile_plan_settings WHERE profile_id = ?",
                Integer.class, profileId)).isEqualTo(45);
        importChatArtifact(revised);
        assertThat(jdbc.queryForObject("SELECT daily_minutes FROM agent_profile_plan_settings WHERE profile_id = ?",
                Integer.class, profileId)).isEqualTo(40);
    }

    @Test
    void pausesTheOriginalCorrectionAndCancelsItsOldDraftWithoutBusinessWrites() throws Exception {
        var clarify = chatTurn(Map.of("content", "帮我看看"));
        var draft = replyTo(clarify, "我要构建学习画像，复习计算机网络，基础零基础，传输层薄弱，两周后学完，每天 60 分钟。");
        String id = draft.at("/assistantMessage/artifact/artifactId").asText();
        assertThat(id).isNotBlank();
        String run = draft.at("/assistantMessage/artifact/payload/_nativeChatRun/runId").asText();

        var pause = replyTo(draft, "改一下：有基础但一般，每天四十分钟。先别生成。");
        assertThat(pause.at("/assistantMessage/content").asText()).contains("已暂停");
        assertThat(pause.path("artifact").isNull()).isTrue();
        assertThat(store.get(user, run).nextAction().fields()).containsExactly("continue");
        var paused = store.chatState(user, draft.path("sessionId").asText(), run);
        assertThat(paused.planning().goal()).isEqualTo("复习计算机网络");
        assertThat(paused.planning().foundation()).isEqualTo("基础一般");
        assertThat(paused.planning().dailyMinutes()).isEqualTo(40);
        assertThat(paused.planning().weakPoints()).containsExactly("传输层");
        var events = store.events(user, run, 0);
        assertThat(events.get(events.size() - 1).payload().path("sourceMessageId").asText())
                .isEqualTo(pause.at("/userMessage/id").asText());
        assertThat(postJson("/chat/artifacts/" + id + "/import", Map.of(), token).path("code").asInt()).isNotEqualTo(200);

        var ambiguous = replyTo(pause, "取消另一个任务");
        assertThat(ambiguous.at("/assistantMessage/content").asText()).contains("哪项待办");
        assertThat(store.chatState(user, draft.path("sessionId").asText(), run).paused()).isTrue();
        var cancelled = replyTo(ambiguous, "算了");
        assertThat(cancelled.at("/assistantMessage/content").asText()).contains("已取消");
        assertThat(store.get(user, run).status()).isEqualTo(AgentRun.Status.CANCELLED);
        assertThat(replyTo(cancelled, "我想复习计算机网络").path("needReply").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stage_task WHERE user_id = ?", Integer.class, user)).isZero();
    }

    @Test
    void aPausedSlotQuestionSurvivesHistoryReloadAndRequiresAnExplicitContinuation() throws Exception {
        var first = chatTurn(Map.of("content", "我想复习计算机网络，基础一般，每天 48 min。"));
        assertThat(first.at("/assistantMessage/content").asText()).contains("开始和结束日期").doesNotContain("多少分钟");
        var pause = replyTo(first, "改成每天四十分钟。暂缓生成。");
        String session = first.path("sessionId").asText();
        var history = json.readTree(mvc.perform(get("/chat/messages").param("sessionId", session).header("Token", token))
                .andReturn().getResponse().getContentAsByteArray()).path("data");
        assertThat(history.get(history.size() - 1).path("eventId").asText()).isEqualTo(pause.path("eventId").asText());
        var guard = replyTo(pause, "我刚刚有点忙");
        assertThat(guard.at("/assistantMessage/content").asText()).contains("已暂停");
        var unclear = replyTo(guard, "取消我昨天说的那个");
        assertThat(unclear.at("/assistantMessage/content").asText()).contains("哪项待办");
        var question = replyTo(unclear, "继续");
        assertThat(question.at("/assistantMessage/content").asText()).contains("开始和结束日期").doesNotContain("多少分钟");
        var draft = replyTo(question, "两周后学完。");
        assertThat(draft.at("/assistantMessage/artifact/payload/dailyMinutes").asInt()).isEqualTo(40);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stage_task WHERE user_id = ?", Integer.class, user)).isZero();
    }

    @Test
    void pausesAndResumesAReadyDraftThenOnlyTheReplacementCanBeConfirmed() throws Exception {
        var first = chatTurn(Map.of("content", "我想复习计算机网络，基础一般，两周后学完，每天 40 min。"));
        var paused = replyTo(first, "请暂停生成");
        assertThat(paused.at("/assistantMessage/content").asText()).contains("已暂停");
        var draft = replyTo(paused, "继续生成");
        String previous = first.at("/assistantMessage/artifact/artifactId").asText();
        String replacement = draft.at("/assistantMessage/artifact/artifactId").asText();
        assertThat(replacement).isNotBlank().isNotEqualTo(previous);
        assertThat(draft.at("/assistantMessage/artifact/payload/dailyMinutes").asInt()).isEqualTo(40);
        assertThat(postJson("/chat/artifacts/" + previous + "/import", Map.of(), token).path("code").asInt()).isNotEqualTo(200);
        var impostor = jwt.genToken(Map.of("id", UUID.randomUUID().toString().replace("-", "")));
        assertThat(postJson("/chat/artifacts/" + replacement + "/import", Map.of(), impostor).path("code").asInt()).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stage_task WHERE user_id = ?", Integer.class, user)).isZero();
        var a = CompletableFuture.supplyAsync(() -> confirmChatCode(replacement));
        var b = CompletableFuture.supplyAsync(() -> confirmChatCode(replacement));
        assertThat(List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS))).containsExactly(200, 200);
        var saved = ok(postJson("/chat/artifacts/" + replacement + "/import", Map.of(), token));
        assertThat(saved.path("profileId").asText()).isNotBlank();
        assertThat(saved.path("artifactStatus").asText()).isEqualTo("imported");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stage_task WHERE user_id = ?", Integer.class, user)).isEqualTo(1);
    }

    @Test
    void explicitGoalAndEnglishMinutesAgreeAcrossOneTurnMultipleTurnsAndCorrection() throws Exception {
        var single = chatTurn(Map.of("content", "我要构建学习画像，复习计算机网络，基础一般，传输层薄弱，两周后学完，每天 40 min。"));
        var first = chatTurn(Map.of("content", "我要构建学习画像，复习计算机网络，传输层薄弱。"));
        assertThat(first.at("/assistantMessage/content").asText()).doesNotContain("学习目标");
        var due = replyTo(first, "基础一般，两周后学完。");
        var multiple = replyTo(due, "每天 40 min。");

        var wrong = chatTurn(Map.of("content", "我想复习计算机网络，传输层薄弱，每天 60 min。"));
        var corrected = replyTo(wrong, "改成每天 40 min。");
        assertThat(corrected.at("/assistantMessage/content").asText()).doesNotContain("多少分钟");
        var finalTurn = replyTo(corrected, "基础一般，两周后学完。");
        for (var candidate : List.of(single, multiple, finalTurn)) {
            JsonNode payload = candidate.at("/assistantMessage/artifact/payload");
            assertThat(payload.path("learningGoal").asText()).isEqualTo("复习计算机网络");
            assertThat(payload.path("foundationLevel").asText()).isEqualTo("基础一般");
            assertThat(payload.path("dailyMinutes").asInt()).isEqualTo(40);
            assertThat(payload.path("deadline").asText()).isEqualTo(DailyPlanProtection.today().plusWeeks(2).toString());
        }
    }

    @Test
    void naturalFeedbackPreservesConfirmedWeekendAndContinuesAfterPickingATask() throws Exception {
        start = DailyPlanProtection.today().with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        var setup = scheduleForChat(6);
        String task = setup.get("taskId");
        String path = setup.get("pathId");
        ok(postJson("/path/daily-feedback", Map.of("dailyPlanId", planId(path, start),
                "completionRate", 100, "actualMinutes", 40, "completedTaskIndexes", List.of(0, 1)), token));
        jdbc.update("UPDATE daily_plan SET status = 'doing' WHERE daily_plan_id = ?", planId(path, start.plusDays(1)));
        ok(postJson("/path/daily-feedback", Map.of("dailyPlanId", planId(path, start.plusDays(2)),
                "completionRate", 75, "actualMinutes", 15, "completedTaskIndexes", List.of(0)), token));
        jdbc.update("UPDATE daily_plan SET update_time = '2001-01-01 00:00:00' WHERE path_id = ?", path);
        var initial = dailySnapshot(path);
        var feedback = chatTurn(Map.of("content", "后面的工作日改成 25 分钟，周末照旧，已完成的别动。"));
        var payload = feedback.at("/assistantMessage/artifact/payload");
        assertThat(payload.path("startDate").asText()).isEqualTo(start.toString());
        assertThat(payload.path("endDate").asText()).isEqualTo(start.plusDays(6).toString());
        assertThat(dailySnapshot(path)).isEqualTo(initial);
        importChatArtifact(feedback);
        var adjusted = dailySnapshot(path);
        for (int index : List.of(0, 1, 2, 5, 6)) {
            assertThat(adjusted.get(index)).isEqualTo(initial.get(index));
        }
        for (int index : List.of(3, 4)) {
            assertThat(adjusted.get(index).get("estimated_minutes")).isEqualTo(25);
        }

        var selected = chatTurn(Map.of("content", "更新每日计划", "startOperation", true,
                "mode", "daily_plan_update", "targetTaskId", task));
        assertThat(selected.path("needReply").asBoolean()).isTrue();
        var continued = replyTo(selected, "已完成的别动，后续每天改成 25 分钟。");
        assertThat(continued.at("/assistantMessage/artifact/targetTaskId").asText()).isEqualTo(task);
        assertThat(dailySnapshot(path)).isEqualTo(adjusted);
    }

    @Test
    void missingConfirmedWeekendAsksOnlyForWeekendMinutesAndKeepsWeekdayCorrection() throws Exception {
        start = DailyPlanProtection.today().with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        var setup = scheduleForChat(3);
        String path = setup.get("pathId");
        var pending = chatTurn(Map.of("content", "后续工作日改成 25 分钟，周末照旧。"));
        assertThat(pending.path("needReply").asBoolean()).isTrue();
        assertThat(pending.at("/assistantMessage/content").asText()).contains("只补充周末").doesNotContain("选择", "工作日");
        var ready = replyTo(pending, "周末每天 45 min。");
        assertThat(ready.at("/assistantMessage/artifact/payload/dailyPlans/0/estimatedMinutes").asInt()).isEqualTo(25);
        assertThat(dailySnapshot(path).get(0).get("estimated_minutes")).isEqualTo(60);
    }

    @Test
    void lastConfirmedWorkdayAndWeekendLimitsFlowThroughTheOriginalChat() throws Exception {
        LocalDate firstDate = DailyPlanProtection.today();
        LocalDate lastDate = firstDate.plusDays(13);
        var initial = chatTurn(Map.of("content", "我想复习计算机网络，传输层比较弱。"));
        var missing = replyTo(initial, "我的基础一般，想在两周后学完。");
        var profile = replyTo(missing, "每天能学 40 分钟。改一下，工作日最多 30 分钟，周末可以 60 分钟。");
        String session = profile.path("sessionId").asText();
        String profileArtifact = profile.at("/assistantMessage/artifact/artifactId").asText();
        var preview = profile.at("/assistantMessage/artifact/payload");
        assertThat(preview.path("dailyMinutes").asInt()).isEqualTo(30);
        assertThat(preview.path("weekendMinutes").asInt()).isEqualTo(60);
        assertThat(preview.path("availableTime").asText()).contains("工作日每天 30", "周末每天 60");
        var run = profile.at("/assistantMessage/artifact/payload/_nativeChatRun/runId").asText();
        assertThat(store.events(user, run, 0)).anyMatch(event -> "input.accepted".equals(event.type())
                && event.payload().path("sourceMessageId").asText().equals(profile.at("/userMessage/id").asText()));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stage_task WHERE user_id = ?", Integer.class, user)).isZero();
        var saved = importChatArtifact(profile);
        String task = saved.path("taskId").asText();
        var limits = jdbc.queryForMap("SELECT daily_minutes, weekend_minutes FROM agent_profile_plan_settings WHERE profile_id = ?",
                saved.path("profileId").asText());
        assertThat(limits).containsEntry("daily_minutes", 30).containsEntry("weekend_minutes", 60);

        var pathDraft = chatTurn(Map.of("sessionId", session, "content", "构建学习路径", "mode", "path_build", "startOperation", true,
                "targetTaskId", task, "pathStartDate", firstDate.toString(), "pathEndDate", lastDate.toString()));
        String path = importChatArtifact(pathDraft).path("pathId").asText();
        String pathArtifact = pathDraft.at("/assistantMessage/artifact/artifactId").asText();
        for (String readOnly : List.of("每日计划先别重新生成，我只想看看原计划。", "我想查看已有的每日计划。",
                "我只想看以前的每日计划。", "现有的每日计划怎么看？", "每日计划暂时不要重新安排。", "先别生成每日计划")) {
            var reply = chatTurn(Map.of("sessionId", session, "content", readOnly));
            assertThat(reply.at("/assistantMessage/content").asText()).containsAnyOf("查看", "待办");
            assertThat(reply.path("assistantMessage").hasNonNull("artifact")).isFalse();
        }
        var previousClient = ok(postJson("/chat/artifacts/" + pathArtifact + "/daily-plan",
                Map.of("userText", "每日计划先别重新生成，我只想看看原计划。"), token));
        assertThat(previousClient.path("content").asText()).contains("查看");
        assertThat(previousClient.hasNonNull("artifact")).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_artifact WHERE session_id = ? AND artifact_type = 'daily_plan'",
                Integer.class, session)).isZero();
        assertThat(dailySnapshot(path)).isEmpty();
        var daily = replyTo(pathDraft, "生成每日计划");
        var payload = daily.at("/assistantMessage/artifact/payload");
        assertThat(payload.path("startDate").asText()).isEqualTo(firstDate.toString());
        assertThat(payload.path("endDate").asText()).isEqualTo(lastDate.toString());
        assertThat(dailySnapshot(path)).isEmpty();
        var items = payload.path("dailyPlans");
        assertThat(items.size()).isEqualTo(14);
        for (int i = 0; i < items.size(); i++) {
            var day = items.get(i);
            LocalDate date = firstDate.plusDays(i);
            assertThat(day.path("date").asText()).isEqualTo(date.toString());
            int cap = weekend(date) ? 60 : 30;
            assertThat(day.path("estimatedMinutes").asInt()).isEqualTo(cap);
            assertThat(day.path("tasks").get(0).path("estimatedMinutes").asInt()
                    + day.path("tasks").get(1).path("estimatedMinutes").asInt()).isEqualTo(cap);
        }
        importChatArtifact(daily);
        var confirmed = dailySnapshot(path);
        for (int i = 0; i < confirmed.size(); i++) {
            assertThat(confirmed.get(i).get("estimated_minutes")).isEqualTo(items.get(i).path("estimatedMinutes").asInt());
        }
        long protectedIndex = java.util.stream.IntStream.range(0, items.size()).filter(index -> !weekend(firstDate.plusDays(index)))
                .findFirst().orElseThrow();
        ok(postJson("/path/daily-feedback", Map.of("dailyPlanId", confirmed.get((int) protectedIndex).get("daily_plan_id"),
                "completionRate", 100, "actualMinutes", 30, "completedTaskIndexes", List.of(0, 1)), token));
        jdbc.update("UPDATE daily_plan SET update_time = '2001-01-01 00:00:00' WHERE path_id = ?", path);
        var beforeAdjustment = dailySnapshot(path);
        var adjustment = chatTurn(Map.of("sessionId", session, "content", "后面的工作日改成 25 分钟，周末照旧，已完成的别动。"));
        assertThat(dailySnapshot(path)).isEqualTo(beforeAdjustment);
        importChatArtifact(adjustment);
        var updated = dailySnapshot(path);
        for (int i = 0; i < updated.size(); i++) {
            if (i == protectedIndex || weekend(firstDate.plusDays(i))) {
                assertThat(updated.get(i)).isEqualTo(beforeAdjustment.get(i));
            } else {
                assertThat(updated.get(i).get("estimated_minutes")).isEqualTo(25);
            }
        }
        var repeated = ok(postJson("/chat/artifacts/" + profileArtifact + "/import", Map.of(), token));
        assertThat(repeated.path("profileId").asText()).isEqualTo(saved.path("profileId").asText());
        assertThat(repeated.path("taskId").asText()).isEqualTo(task);
    }

    @Test
    void anAsideKeepsTheProfileQuestionAndNaturalResourcePreferencesCanBeRevised() throws Exception {
        var asking = chatTurn(Map.of("content", "我想复习计算机网络，基础一般，每天40分钟。"));
        String session = asking.path("sessionId").asText();
        String event = asking.path("eventId").asText();
        var aside = replyTo(asking, "先插一个问题，TCP 三次握手为什么需要三次？");
        assertThat(aside.at("/pendingContext/eventId").asText()).isEqualTo(event);
        assertThat(aside.path("needReply").asBoolean()).isFalse();
        assertThat(aside.at("/assistantMessage/content").asText()).doesNotContain("开启新对话");
        assertThat(aside.path("assistantMessage").hasNonNull("artifact")).isFalse();
        assertThat((String) jdbc.queryForObject("""
                SELECT status FROM agent_run WHERE session_id = ? AND client_request_id NOT LIKE 'chat:aside:%'
                """, String.class, session))
                .isEqualTo("WAITING_INPUT");

        var first = replyTo(aside, "回到刚才的画像，两周后学完。资源偏好是短视频和教材。");
        var firstPayload = first.at("/assistantMessage/artifact/payload");
        assertThat(firstPayload.path("dailyMinutes").asInt()).isEqualTo(40);
        assertThat(firstPayload.path("resourcePreference").toString()).isEqualTo("[\"短视频\",\"教材\"]");
        assertThat(first.at("/assistantMessage/content").asText()).contains("资源偏好：短视频、教材");
        var corrected = replyTo(first, "把资源偏好改成短视频和图解。");
        assertThat(corrected.at("/assistantMessage/artifact/payload/resourcePreference").toString())
                .isEqualTo("[\"短视频\",\"图解\"]");
        assertThat(confirmChatCode(first.at("/assistantMessage/artifact/artifactId").asText())).isNotEqualTo(200);
        var saved = importChatArtifact(corrected);
        String profile = saved.path("profileId").asText();
        String task = saved.path("taskId").asText();
        assertThat(json.readTree(jdbc.queryForObject("SELECT resource_preference FROM learning_profile WHERE profile_id = ?",
                String.class, profile)).toString()).isEqualTo("[\"短视频\",\"图解\"]");

        var updating = chatTurn(Map.of("sessionId", session, "content", "更新画像", "mode", "profile_update",
                "targetTaskId", task, "startOperation", true));
        var excluded = replyTo(updating, "不要视频。");
        assertThat(excluded.at("/assistantMessage/artifact/payload/resourcePreference").toString()).isEqualTo("[\"图解\"]");
        var cleared = replyTo(excluded, "资源偏好不限。");
        assertThat(cleared.at("/assistantMessage/artifact/payload/resourcePreference").toString()).isEqualTo("[]");
        assertThat(cleared.at("/assistantMessage/content").asText()).contains("资源偏好：不限");
        importChatArtifact(cleared);
        assertThat(jdbc.queryForObject("SELECT resource_preference FROM learning_profile WHERE profile_id = ?",
                String.class, profile)).isEqualTo("[]");
    }

    @Test
    void resourcePreferenceLimitsKeepThePendingQuestionAndAcceptTheExactBoundary() throws Exception {
        var asking = chatTurn(Map.of("content", "我想复习计算机网络，基础一般，每天40分钟。"));
        var nine = String.join("、", java.util.stream.IntStream.rangeClosed(1, 9).mapToObj(i -> "自选资料" + i).toList());
        var tooMany = replyTo(asking, "资源偏好是" + nine + "。");
        assertThat(tooMany.at("/assistantMessage/content").asText()).contains("最多填写 8 项");
        assertThat(tooMany.path("eventId")).isEqualTo(asking.path("eventId"));
        var tooLong = replyTo(tooMany, "资源偏好是" + "甲".repeat(71) + "。");
        assertThat(tooLong.at("/assistantMessage/content").asText()).contains("最多 70 字");
        assertThat(tooLong.path("eventId")).isEqualTo(asking.path("eventId"));
        String maximum = String.join("、", "甲".repeat(70), "短视频", "教材", "音频", "图解", "示例", "讲义", "题库");
        var accepted = replyTo(tooLong, "两周后学完。资源偏好是" + maximum + "。");
        var preferences = accepted.at("/assistantMessage/artifact/payload/resourcePreference");
        assertThat(preferences.size()).isEqualTo(8);
        assertThat(preferences.get(0).asText()).hasSize(70);
    }

    @Test
    void correctingAVisibleDraftWithoutTheEditButtonRevokesItsPreviousConfirmation() throws Exception {
        var previous = chatTurn(Map.of("content", "我想复习计算机网络，基础一般，两周后学完，每天40分钟。"));
        var latest = replyTo(previous, "改一下，工作日最多 30 分钟，周末可以 60 分钟。");
        var payload = latest.at("/assistantMessage/artifact/payload");
        assertThat(payload.path("dailyMinutes").asInt()).isEqualTo(30);
        assertThat(payload.path("weekendMinutes").asInt()).isEqualTo(60);
        assertThat(confirmChatCode(previous.at("/assistantMessage/artifact/artifactId").asText())).isNotEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stage_task WHERE user_id = ?", Integer.class, user)).isZero();
    }

    private static boolean weekend(LocalDate day) {
        return day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY;
    }

    @Test
    void multiDayTopicsAdvanceActionsAndCompletionCriteria() throws Exception {
        var profile = approved(finish(create(Map.of("mode", "profile", "courseId", course, "planning",
                Map.of("goal", "复习计算机网络", "foundation", "基础一般", "dailyMinutes", 60,
                        "deadline", start.plusDays(34).toString())))));
        String task = profile.at("/result/committed/taskId").asText();
        approved(finish(create(Map.of("mode", "learning_path", "targetTaskId", task))));
        var days = finish(create(Map.of("mode", "daily_plan", "targetTaskId", task))).at("/result/draft/preview/dailyPlans");
        var actions = new java.util.HashSet<String>();
        var checks = new java.util.HashSet<String>();
        var descriptions = new java.util.HashSet<String>();
        int repeatedTopics = 0;
        for (int i = 0; i < days.size(); i++) {
            var day = days.get(i);
            for (var block : day.at("/dayDetail/blocks")) {
                actions.add(block.path("action").asText());
                checks.add(block.at("/completionCriteria/0").asText());
            }
            day.path("tasks").forEach(item -> descriptions.add(item.path("description").asText()));
            if (i > 0 && day.path("milestoneKey").equals(days.get(i - 1).path("milestoneKey"))) {
                repeatedTopics++;
                assertThat(day.path("expectedOutcome")).isNotEqualTo(days.get(i - 1).path("expectedOutcome"));
            }
        }
        assertThat(repeatedTopics).isPositive();
        assertThat(actions).hasSizeGreaterThan(days.size());
        assertThat(checks).hasSizeGreaterThan(days.size());
        assertThat(descriptions).hasSizeGreaterThan(days.size());
    }

    @Test
    void spokenFeedbackRequestPreviewsAndConfirmsTwentyMinuteReviewWithoutChangingHistory() throws Exception {
        var schedule = scheduleForChat(5);
        String source = planId(schedule.get("pathId"), start);
        ok(postJson("/path/daily-feedback", Map.of("dailyPlanId", source, "completionRate", 60,
                "completedTaskIndexes", List.of(0), "difficulty", "hard", "feedback", "偏难，等式还需复练"), token));
        var first = chatTurn(Map.of("mode", "daily_plan_update", "startOperation", true,
                "targetTaskId", schedule.get("taskId"), "content", "根据第1天偏难、仅完成60%的反馈预览后续调整"));
        assertThat(first.at("/pendingContext/field").asText()).isEqualTo("feedbackChange");
        var second = replyTo(first, "把第1天未完成项安排到第3天前20分钟复练，其余安排顺延。");
        var preview = second.at("/assistantMessage/artifact/payload");
        assertThat(preview.path("changes")).anySatisfy(change -> {
            assertThat(change.path("targetDate").asText()).isEqualTo(start.plusDays(2).toString());
            assertThat(change.path("movedMinutes").asInt()).isEqualTo(20);
        });
        importChatArtifact(second);
        assertThat(count("SELECT COUNT(*) FROM daily_plan_feedback WHERE daily_plan_id=? AND completion_rate=60", source)).isEqualTo(1);
        assertThat(dailySnapshot(schedule.get("pathId")).toString()).contains("20", "复练");
    }

    @Test
    void standaloneTcpPracticeSupportsHintGradingAndFollowUpWithoutAStageTask() throws Exception {
        var start = chatTurn(Map.of("content", "我下周考计网。TCP 的例题跟着老师能看懂，自己一做就不会，今天只有半小时。"));
        assertThat(start.at("/assistantMessage/content").asText()).contains("卡在哪");
        String session = start.path("sessionId").asText();
        var difficulty = chatTurn(Map.of("sessionId", session, "content", "我知道会重传，但题里序号和确认号一起出现，我不知道第一步写什么。"));
        assertThat(difficulty.at("/assistantMessage/content").asText()).contains("10 分钟", "开始练");
        var exercise = chatTurn(Map.of("sessionId", session, "content", "开始练，请给我出一道 TCP 序号与确认的 10 分钟短练题。"));
        assertThat(exercise.at("/assistantMessage/content").asText()).contains("1000", "100 字节").doesNotContain("1100");
        var hint = chatTurn(Map.of("sessionId", session, "content", "卡在这儿了，我取了 1000，但不知道加 99 还是 100。"));
        assertThat(hint.at("/assistantMessage/content").asText()).contains("最后", "下一个").doesNotContain("1100");
        var result = chatTurn(Map.of("sessionId", session, "content", "我算出来是 1099，对吗？"));
        assertThat(result.at("/assistantMessage/content").asText()).contains("1099", "1100", "0 分");
        var followup = chatTurn(Map.of("sessionId", session, "content", "明白了，正确答案是 1100。请问可以把这道题存错题或存笔记，并安排下次 10 分钟复练吗？"));
        assertThat(followup.at("/assistantMessage/content").asText()).contains("存错题", "存笔记", "安排复练");
        var correct = chatTurn(Map.of("sessionId", session, "content", "我算出来是 1100。"));
        assertThat(correct.at("/assistantMessage/content").asText()).contains("答对了", "10/10 分");
        for (String action : List.of("存错题", "存笔记", "存笔记", "安排复练")) {
            assertThat(chatTurn(Map.of("sessionId", session, "content", action))
                    .at("/assistantMessage/content").asText()).contains("已");
        }
        assertThat(count("SELECT COUNT(*) FROM study_note WHERE user_id=? AND daily_plan_id IS NULL", user)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM mistake_record WHERE user_id=? AND daily_plan_id IS NULL", user)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM chat_tcp_practice WHERE session_id=? AND review_date IS NOT NULL", session)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM stage_task WHERE user_id=?", user)).isZero();
    }

    private Map<String, String> scheduleForChat(int endOffset) throws Exception {
        var profile = approved(finish(create(Map.of("mode", "profile", "courseId", course, "planning",
                Map.of("goal", "复习计算机网络", "foundation", "基础一般", "dailyMinutes", 60,
                        "deadline", start.plusDays(endOffset).toString())))));
        String task = profile.at("/result/committed/taskId").asText();
        return Map.of("taskId", task, "pathId", readyDailySchedule(task));
    }

    private List<Map<String, Object>> dailySnapshot(String path) {
        return jdbc.queryForList("""
                SELECT d.daily_plan_id, d.plan_date, d.status, d.estimated_minutes, d.tasks, d.update_time,
                       f.feedback_id, f.completion_rate, f.completed_task_indexes
                FROM daily_plan d LEFT JOIN daily_plan_feedback f ON f.daily_plan_id = d.daily_plan_id
                WHERE d.path_id = ? ORDER BY d.plan_date
                """, path);
    }

    private int confirmChatCode(String artifactId) {
        try {
            return postJson("/chat/artifacts/" + artifactId + "/import", Map.of(), token).path("code").asInt();
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private JsonNode replyTo(JsonNode previous, String text) throws Exception {
        var body = new java.util.LinkedHashMap<String, Object>();
        body.put("sessionId", previous.path("sessionId").asText());
        body.put("content", text);
        if (previous.path("needReply").asBoolean()) body.put("eventId", previous.path("eventId").asText());
        else if (previous.at("/pendingContext/eventId").isTextual()) body.put("eventId", previous.at("/pendingContext/eventId").asText());
        return chatTurn(body);
    }

    private JsonNode importChatArtifact(JsonNode turn) throws Exception {
        return ok(postJson("/chat/artifacts/" + turn.at("/assistantMessage/artifact/artifactId").asText() + "/import",
                Map.of(), token));
    }

    private void assertReusedReceipt(JsonNode turn, JsonNode original) throws Exception {
        var replay = (com.fasterxml.jackson.databind.node.ObjectNode) importChatArtifact(turn);
        assertThat(replay.remove("reused").asBoolean()).isTrue();
        assertThat(replay).isEqualTo(original);
    }

    private JsonNode chatTurn(Map<String, Object> body) throws Exception {
        var request = CompletableFuture.supplyAsync(() -> {
            try {
                return ok(postJson("/chat/send", body, token));
            } catch (Exception invalid) {
                throw new java.util.concurrent.CompletionException(invalid);
            }
        });
        long timeout = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!request.isDone() && System.nanoTime() < timeout) {
            worker.processNext();
            Thread.sleep(30);
        }
        var response=request.get(1, TimeUnit.SECONDS);
        String field=response.at("/pendingContext/field").asText();
        if (List.of("weakPoints","availableSlots","preferences","learningHistory").contains(field)) {
            return replyTo(response,"暂不确定");
        }
        return response;
    }

    @Test
    void completesNativeProfilePathDailyPlanAndFeedbackWithNoWorkflow() throws Exception {
        var initial = create(Map.of("mode", "profile", "courseId", course));
        assertThat(initial.path("status").asText()).isEqualTo("WAITING_INPUT");
        assertThat(initial.at("/nextAction/fields").toString()).isEqualTo("[\"goal\"]");
        var firstInput = input(initial, Map.of("goal", "复习计算机网络", "foundation", "基础一般"));
        var second = ok(postJson("/agent/runs/" + runId(initial) + "/input", firstInput, token));
        assertThat(second.at("/nextAction/fields").toString()).isEqualTo("[\"deadline\"]");
        var ready = ok(postJson("/agent/runs/" + runId(initial) + "/input", input(second,
                Map.of("deadline", start.plusDays(3).toString(), "dailyMinutes", 60, "weakPoints", List.of("运输层"))), token));
        assertThat(ready.path("status").asText()).isEqualTo("QUEUED");
        assertThat(ok(postJson("/agent/runs/" + runId(initial) + "/input", firstInput, token))
                .path("status").asText()).isEqualTo("QUEUED");

        var profileDraft = finish(ready);
        assertThat(count("SELECT COUNT(*) FROM learning_profile WHERE user_id = ?", user)).isZero();
        var profile = approved(profileDraft);
        assertThat(approved(profileDraft)).isEqualTo(profile);
        assertThat(count("SELECT COUNT(*) FROM learning_profile WHERE user_id = ?", user)).isEqualTo(1);
        String task = profile.at("/result/committed/taskId").asText();
        assertThat(task).isNotBlank();
        assertThat(count("SELECT COUNT(*) FROM agent_profile_plan_settings WHERE profile_id = ?",
                profile.at("/result/committed/profileId").asText())).isEqualTo(1);

        var path = finish(create(Map.of("mode", "learning_path", "targetTaskId", task,
                "planning", Map.of("startDate", start.toString()))));
        assertThat(path.at("/result/draft/preview/learningPath/endDate").asText()).isEqualTo(start.plusDays(3).toString());
        assertThat(count("SELECT COUNT(*) FROM learning_path WHERE user_id = ?", user)).isZero();
        String pathId = approved(path).at("/result/committed/pathId").asText();

        var daily = finish(create(Map.of("mode", "daily_plan", "targetTaskId", task)));
        var items = daily.at("/result/draft/preview/dailyPlans");
        assertThat(items).hasSize(4);
        for (int day = 0; day < 4; day++) {
            assertThat(items.get(day).path("date").asText()).isEqualTo(start.plusDays(day).toString());
            assertThat(items.get(day).path("estimatedMinutes").asInt()).isEqualTo(60);
            assertThat(items.get(day).at("/tasks/0/estimatedMinutes").asInt()
                    + items.get(day).at("/tasks/1/estimatedMinutes").asInt()).isEqualTo(60);
        }
        assertThat(count("SELECT COUNT(*) FROM daily_plan WHERE path_id = ?", pathId)).isZero();
        approved(daily);
        String completed = planId(pathId, start);
        String protectedDetails = jdbc.queryForObject("SELECT details_json FROM daily_plan WHERE daily_plan_id=?",
                String.class, completed);
        assertThat(protectedDetails).contains("completionCriteria", "VALIDATED");
        ok(postJson("/path/daily-feedback", Map.of("dailyPlanId", completed, "completionRate", 100), token));

        var adjustment = finish(create(Map.of("mode", "feedback_adjustment", "targetTaskId", task,
                "planning", Map.of("dailyMinutes", 30))));
        assertThat(adjustment.at("/result/draft/preview/changes/0/kind").asText()).isEqualTo("KEEP");
        assertThat(adjustment.at("/result/draft/preview/changes/1/kind").asText()).isEqualTo("SHRINK");
        approved(adjustment);
        assertThat(planId(pathId, start)).isEqualTo(completed);
        assertThat(jdbc.queryForObject("SELECT details_json FROM daily_plan WHERE daily_plan_id=?", String.class, completed))
                .isEqualTo(protectedDetails);
        assertThat(count("SELECT COUNT(*) FROM daily_plan WHERE path_id = ? AND estimated_minutes = 30", pathId))
                .isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM daily_plan WHERE daily_plan_id = ? AND estimated_minutes = 60 AND status = 'done'",
                completed)).isEqualTo(1);
    }

    @Test
    void validatesNinetyDayTimeBlocksAndPublicResourceOwnership() throws Exception {
        var profile = finish(create(Map.of("mode", "profile", "courseId", course, "planning", Map.of(
                "goal", "独立排查网络错误", "foundation", "零基础", "dailyMinutes", 25, "weekendMinutes", 55,
                "deadline", start.plusDays(89).toString(), "weakPoints", List.of("传输层"), "preferences", List.of("图解"),
                "availableSlots", "晚间", "learningHistory", "学过 IP 地址"))));
        assertThat(profile.at("/result/draft/preview/fieldProvenance/availableSlots").asText()).isEqualTo("USER_REPORTED");
        assertThat(profile.at("/result/draft/preview/fieldProvenance/recordedLearning").asText()).isEqualTo("UNKNOWN");
        String task = approved(profile).at("/result/committed/taskId").asText();
        var path = finish(create(Map.of("mode", "learning_path", "targetTaskId", task,
                "planning", Map.of("startDate", start.toString()))));
        var milestones = path.at("/result/draft/preview/learningPath/milestones");
        JsonNode resource = null;
        for (JsonNode milestone : milestones) {
            if (milestone.at("/detail/resources/0/resourceId").isIntegralNumber()) {
                resource = milestone.at("/detail/resources/0");
                break;
            }
        }
        assertThat(resource).isNotNull();
        String endpoint = "/path/resource?courseId=" + course + "&resourceId=";
        var readable = mvc.perform(get(endpoint + resource.path("resourceId").asLong()).header("Token", token))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(json.readTree(readable).at("/data/summary").asText()).isNotBlank();
        var missing = mvc.perform(get(endpoint + Long.MAX_VALUE).header("Token", token))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(json.readTree(missing).path("code").asInt()).isEqualTo(404);
        approved(path);
        var daily = finish(create(Map.of("mode", "daily_plan", "targetTaskId", task)));
        var days = daily.at("/result/draft/preview/dailyPlans");
        assertThat(days).hasSize(90);
        for (JsonNode day : days) {
            var date = LocalDate.parse(day.path("date").asText());
            int cap = date.getDayOfWeek().getValue() >= 6 ? 55 : 25;
            var detail = day.path("dayDetail");
            assertThat(detail.path("budgetMinutes").asInt()).isEqualTo(cap);
            int cursor = 0;
            for (JsonNode block : detail.path("blocks")) {
                assertThat(block.path("startMinute").asInt()).isEqualTo(cursor);
                cursor += block.path("estimatedMinutes").asInt();
            }
            assertThat(cursor).isEqualTo(cap);
        }
        assertThat(approved(daily)).isEqualTo(approved(daily));
    }

    @Test
    void examMessageAsksOnlyForMissingCourseAndFoundation() throws Exception {
        var waiting = ok(postJson("/agent/runs", Map.of("mode", "auto", "clientRequestId", UUID.randomUUID().toString(),
                "message", "14 天后考计算机网络，每天能学 60 分钟，传输层比较弱"), token));
        assertThat(waiting.at("/nextAction/fields").toString()).isEqualTo("[\"courseId\"]");
        var reply = new java.util.HashMap<>(input(waiting, Map.of("foundation", "掌握分层术语")));
        reply.put("courseId", course);
        var draft = finish(ok(postJson("/agent/runs/" + runId(waiting) + "/input", reply, token)));
        assertThat(draft.at("/result/draft/preview/learningGoal").asText()).isEqualTo("备考计算机网络");
        assertThat(draft.at("/result/draft/preview/dailyMinutes").asInt()).isEqualTo(60);
        assertThat(draft.at("/result/draft/preview/weakPoints/0").asText()).isEqualTo("传输层");
        assertThat(count("SELECT COUNT(*) FROM learning_profile WHERE user_id = ?", user)).isZero();
    }

    @Test
    void onlyOneOfTwoConcurrentDraftsAgainstSameBaseCanCommit() throws Exception {
        String task = readyProfile().at("/result/committed/taskId").asText();
        Map<String, Object> request = Map.of("mode", "learning_path", "targetTaskId", task);
        var one = finish(create(request));
        var two = finish(create(request));
        var first = CompletableFuture.supplyAsync(() -> concurrentConfirm(one));
        var second = CompletableFuture.supplyAsync(() -> concurrentConfirm(two));

        assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(200, 409);
        assertThat(count("SELECT COUNT(*) FROM learning_path WHERE user_id = ?", user)).isEqualTo(1);
    }

    @Test
    void rejectsTamperingCrossOwnerAndFeedbackChangedAfterDraft() throws Exception {
        String task = readyProfile().at("/result/committed/taskId").asText();
        var path = finish(create(Map.of("mode", "learning_path", "targetTaskId", task,
                "planning", Map.of("startDate", start.toString()))));
        String stranger = jwt.genToken(Map.of("id", "m4-other-user"));
        assertThat(postJson("/agent/runs/" + runId(path) + "/confirm", confirmation(path), stranger)
                .path("code").asInt()).isEqualTo(404);
        var tampered = new java.util.HashMap<>(confirmation(path));
        tampered.put("baseVersion", "forged");
        assertThat(postJson("/agent/runs/" + runId(path) + "/confirm", tampered, token).path("code").asInt())
                .isEqualTo(409);
        String pathId = approved(path).at("/result/committed/pathId").asText();
        approved(finish(create(Map.of("mode", "daily_plan", "targetTaskId", task))));
        var adjustment = finish(create(Map.of("mode", "feedback_adjustment", "targetTaskId", task,
                "planning", Map.of("dailyMinutes", 30))));
        ok(postJson("/path/daily-feedback", Map.of("dailyPlanId", planId(pathId, start), "completionRate", 100), token));

        assertThat(postJson("/agent/runs/" + runId(adjustment) + "/confirm", confirmation(adjustment), token)
                .path("code").asInt()).isEqualTo(409);
        assertThat(count("SELECT COUNT(*) FROM daily_plan WHERE path_id = ? AND estimated_minutes = 30", pathId)).isZero();
    }

    static Stream<PlanningCase> planningHoldout() throws Exception {
        ObjectMapper reader = new ObjectMapper();
        var cases = Files.readAllLines(Path.of("../evals/datasets/m6-planning-holdout-v1.jsonl"),
                StandardCharsets.UTF_8);
        assertThat(cases).hasSize(20);
        var decoded = new java.util.ArrayList<PlanningCase>();
        for (String line : cases) {
            decoded.add(reader.readValue(line, PlanningCase.class));
        }
        return decoded.stream();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource
    void planningHoldout(PlanningCase sample) throws Exception {
        LocalDate today = DailyPlanProtection.today();
        LocalDate first = today.plusDays(sample.startOffset());
        LocalDate last = today.plusDays(sample.deadlineOffset());
        var profile = process(create(Map.of("mode", "profile", "courseId", course,
                "planning", Map.of("goal", "按课程范围复习", "foundation", "会读基础资料", "dailyMinutes", sample.minutes(),
                        "deadline", last.toString()))));
        assertThat(count("SELECT COUNT(*) FROM learning_profile WHERE user_id = ?", user)).isZero();
        if (sample.check().equals("profile")) {
            assertState(profile, sample);
            if (sample.expected().equals("WAITING_CONFIRMATION")) {
                assertThat(profile.at("/result/draft/preview/dailyMinutes").asInt()).isEqualTo(sample.minutes());
                assertThat(profile.at("/result/draft/preview/deadline").asText()).isEqualTo(last.toString());
            }
            return;
        }
        var task = approved(profile).at("/result/committed/taskId").asText();
        var path = process(create(Map.of("mode", "learning_path", "targetTaskId", task,
                "planning", Map.of("startDate", first.toString()))));
        assertThat(count("SELECT COUNT(*) FROM learning_path WHERE user_id = ?", user)).isZero();
        if (sample.check().equals("path")) {
            assertState(path, sample);
            if (sample.expected().equals("WAITING_CONFIRMATION")) {
                var pathData = path.at("/result/draft/preview/learningPath");
                assertThat(pathData.path("startDate").asText()).isEqualTo(first.toString());
                assertThat(pathData.path("endDate").asText()).isEqualTo(last.toString());
                List<LocalDate> dates = new java.util.ArrayList<>();
                pathData.path("milestones").forEach(node -> dates.add(LocalDate.parse(node.path("planDate").asText())));
                assertThat(dates).isNotEmpty().isSorted().allMatch(date -> !date.isBefore(first) && !date.isAfter(last));
            }
            return;
        }
        var pathId = approved(path).at("/result/committed/pathId").asText();
        var daily = finish(create(Map.of("mode", "daily_plan", "targetTaskId", task)));
        var plans = daily.at("/result/draft/preview/dailyPlans");
        assertThat(count("SELECT COUNT(*) FROM daily_plan WHERE path_id = ?", pathId)).isZero();
        assertThat(plans).hasSize(Math.toIntExact(java.time.temporal.ChronoUnit.DAYS.between(first, last) + 1));
        for (int index = 0; index < plans.size(); index++) {
            var day = plans.get(index);
            assertThat(day.path("date").asText()).isEqualTo(first.plusDays(index).toString());
            assertDayMinutes(day, sample.minutes());
        }
        if (sample.check().equals("daily")) {
            assertState(daily, sample);
            return;
        }
        approved(daily);
        if (sample.completion() != null) {
            ok(postJson("/path/daily-feedback", Map.of("dailyPlanId", planId(pathId, first),
                    "completionRate", sample.completion()), token));
        }
        var caps = new java.util.LinkedHashMap<String, Integer>();
        if (sample.cap() != null) caps.put("dailyMinutes", sample.cap());
        if (sample.weekend() != null) caps.put("weekendMinutes", sample.weekend());
        var adjusted = process(create(Map.of("mode", "feedback_adjustment", "targetTaskId", task, "planning", caps)));
        assertState(adjusted, sample);
        if (sample.expected().equals("WAITING_CONFIRMATION")) {
            var changes = adjusted.at("/result/draft/preview/changes");
            assertThat(changes).hasSize(plans.size());
            int defaultCap = sample.cap() == null ? sample.minutes() * 3 / 4 : sample.cap();
            for (int index = 0; index < changes.size(); index++) {
                LocalDate date = first.plusDays(index);
                int cap = sample.weekend() != null && date.getDayOfWeek().getValue() >= 6 ? sample.weekend() : defaultCap;
                boolean preserve = index == 0 && sample.completion() != null && sample.completion() > 0;
                assertThat(changes.get(index).path("date").asText()).isEqualTo(date.toString());
                assertThat(changes.get(index).path("kind").asText()).isEqualTo(preserve ? "KEEP" : "SHRINK");
                assertDayMinutes(adjusted.at("/result/draft/preview/dailyPlans").get(index), preserve ? sample.minutes() : cap);
            }
        }
        assertThat(jdbc.queryForObject("SELECT MIN(estimated_minutes) FROM daily_plan WHERE path_id = ?",
                Integer.class, pathId)).isEqualTo(sample.minutes());
    }

    private static void assertDayMinutes(JsonNode day, int expected) {
        assertThat(day.path("estimatedMinutes").asInt()).isEqualTo(expected);
        var durations = new java.util.ArrayList<Integer>();
        day.path("tasks").forEach(task -> durations.add(task.path("estimatedMinutes").asInt()));
        assertThat(durations).isNotEmpty().allMatch(minutes -> minutes > 0);
        assertThat(durations.stream().mapToInt(Integer::intValue).sum()).isEqualTo(expected);
    }

    private static void assertState(JsonNode run, PlanningCase sample) {
        assertThat(run.path("status").asText()).as(sample.rubric()).isEqualTo(sample.expected());
    }

    @Test
    void movesReviewAndAddsDaysOnlyWhenExtensionDraftIsConfirmed() throws Exception {
        String task = readyProfile().at("/result/committed/taskId").asText();
        String path = readyDailySchedule(task);
        LocalDate oldEnd = start.plusDays(3);
        LocalDate newEnd = oldEnd.plusDays(2);
        String protectedPlan = planId(path, start);
        ok(postJson("/path/daily-feedback", Map.of("dailyPlanId", protectedPlan, "completionRate", 100), token));

        var adjustment = finish(create(Map.of("mode", "feedback_adjustment", "targetTaskId", task,
                "planning", Map.of("deadline", newEnd.toString(), "reviewMove", Map.of(
                        "from", start.plusDays(1).toString(), "to", newEnd.toString())))));
        var preview = adjustment.at("/result/draft/preview");
        assertThat(preview.path("endDate").asText()).isEqualTo(newEnd.toString());
        assertThat(preview.path("previousEndDate").asText()).isEqualTo(oldEnd.toString());
        assertThat(preview.path("dailyPlans")).hasSize(6);
        assertThat(preview.path("changes")).anySatisfy(change -> {
            assertThat(change.path("kind").asText()).isEqualTo("MOVE");
            assertThat(change.path("movedMinutes").asInt()).isEqualTo(30);
            assertThat(change.path("targetDate").asText()).isEqualTo(newEnd.toString());
        });
        assertThat(preview.path("changes").valueStream().filter(change -> "ADD".equals(change.path("kind").asText())).count())
                .isEqualTo(2);
        assertDayMinutes(preview.at("/dailyPlans/1"), 30);
        assertDayMinutes(preview.at("/dailyPlans/4"), 20);
        assertDayMinutes(preview.at("/dailyPlans/5"), 30);
        assertThat(count("SELECT COUNT(*) FROM daily_plan WHERE path_id = ?", path)).isEqualTo(4);

        var receipt = approved(adjustment);
        assertThat(approved(adjustment)).isEqualTo(receipt);
        assertThat(count("SELECT COUNT(*) FROM daily_plan WHERE path_id = ?", path)).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT end_date FROM learning_path WHERE path_id = ?", LocalDate.class, path))
                .isEqualTo(newEnd);
        assertThat(jdbc.queryForObject("SELECT path_end_date FROM stage_task WHERE task_id = ?", LocalDate.class, task))
                .isEqualTo(newEnd);
        assertThat(jdbc.queryForObject("SELECT plan_date FROM learning_path_milestone WHERE path_id = ? AND type = 'finish'",
                LocalDate.class, path)).isEqualTo(newEnd);
        assertThat(count("SELECT COUNT(*) FROM daily_plan_feedback WHERE daily_plan_id = ? AND completion_rate = 100", protectedPlan))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT tasks FROM daily_plan WHERE daily_plan_id = ?", String.class, planId(path, newEnd)))
                .contains("独立复述与自检");
    }

    @Test
    void reservesMinutesForAnInPeriodMoveAndRejectsLaterChangesToItsDestination() throws Exception {
        String task = readyProfile().at("/result/committed/taskId").asText();
        String path = readyDailySchedule(task);
        LocalDate destination = start.plusDays(1);
        var adjustment = finish(create(Map.of("mode", "feedback_adjustment", "targetTaskId", task,
                "planning", Map.of("reviewMove", Map.of("from", start.toString(), "to", destination.toString())))));
        var preview = adjustment.at("/result/draft/preview");
        assertDayMinutes(preview.at("/dailyPlans/0"), 30);
        assertDayMinutes(preview.at("/dailyPlans/1"), 60);
        assertThat(preview.at("/dailyPlans/1/tasks")).hasSize(3);
        assertThat(preview.path("changes")).anySatisfy(change -> {
            assertThat(change.path("kind").asText()).isEqualTo("SHRINK");
            assertThat(change.path("date").asText()).isEqualTo(destination.toString());
            assertThat(change.path("afterMinutes").asInt()).isEqualTo(30);
        });

        ok(postJson("/path/daily-feedback", Map.of("dailyPlanId", planId(path, destination), "completionRate", 25), token));
        assertThat(postJson("/agent/runs/" + runId(adjustment) + "/confirm", confirmation(adjustment), token)
                .path("code").asInt()).isEqualTo(409);
        assertThat(postJson("/agent/runs/" + runId(adjustment) + "/cancel", Map.of(), token).path("code").asInt())
                .isEqualTo(200);
        var refused = process(create(Map.of("mode", "feedback_adjustment", "targetTaskId", task,
                "planning", Map.of("reviewMove", Map.of("from", start.toString(), "to", destination.toString())))));
        assertThat(refused.path("status").asText()).isEqualTo("FAILED");
        assertThat(refused.at("/result/message").asText()).contains("已记录进度");
        assertThat(count("SELECT COUNT(*) FROM daily_plan WHERE path_id = ? AND estimated_minutes = 60", path)).isEqualTo(4);
    }

    @Test
    void reportsAnInfeasibleReviewDateAndLeavesTheCurrentScheduleInPlace() throws Exception {
        String task = readyProfile().at("/result/committed/taskId").asText();
        String path = readyDailySchedule(task);
        var outside = process(create(Map.of("mode", "feedback_adjustment", "targetTaskId", task,
                "planning", Map.of("reviewMove", Map.of("from", start.toString(), "to", start.plusDays(4).toString())))));
        assertThat(outside.path("status").asText()).isEqualTo("FAILED");
        assertThat(outside.at("/result/message").asText()).contains("新的结束日期");
        var tooLong = process(create(Map.of("mode", "feedback_adjustment", "targetTaskId", task,
                "planning", Map.of("deadline", start.plusDays(90).toString()))));
        assertThat(tooLong.path("status").asText()).isEqualTo("FAILED");
        assertThat(tooLong.at("/result/message").asText()).contains("90 天");
        assertThat(count("SELECT COUNT(*) FROM daily_plan WHERE path_id = ?", path)).isEqualTo(4);
    }

    private String readyDailySchedule(String task) throws Exception {
        String path = approved(finish(create(Map.of("mode", "learning_path", "targetTaskId", task,
                "planning", Map.of("startDate", start.toString()))))).at("/result/committed/pathId").asText();
        approved(finish(create(Map.of("mode", "daily_plan", "targetTaskId", task))));
        return path;
    }

    private record PlanningCase(String id, String check, int minutes, int startOffset, int deadlineOffset,
                                Integer cap, Integer weekend, Integer completion, String expected, String rubric) {
        @Override public String toString() {
            return id;
        }
    }

    private JsonNode readyProfile() throws Exception {
        return approved(finish(create(Map.of("mode", "profile", "courseId", course, "planning",
                Map.of("goal", "复习课程", "foundation", "基础一般", "dailyMinutes", 60,
                        "deadline", start.plusDays(3).toString())))));
    }

    private JsonNode finish(JsonNode queued) {
        var run = process(queued);
        assertThat(run.path("status").asText()).as("run %s", run).isEqualTo("WAITING_CONFIRMATION");
        return run;
    }

    private JsonNode process(JsonNode queued) {
        assertThat(worker.processNext()).isTrue();
        return json.valueToTree(store.get(user, runId(queued)));
    }

    private JsonNode create(Map<String, Object> data) throws Exception {
        var body = new java.util.LinkedHashMap<>(data);
        body.put("clientRequestId", UUID.randomUUID().toString());
        body.put("message", "请生成学习安排");
        return ok(postJson("/agent/runs", body, token));
    }

    private JsonNode approved(JsonNode run) throws Exception {
        return ok(postJson("/agent/runs/" + runId(run) + "/confirm", confirmation(run), token));
    }

    private int concurrentConfirm(JsonNode run) {
        try {
            return postJson("/agent/runs/" + runId(run) + "/confirm", confirmation(run), token).path("code").asInt();
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private JsonNode postJson(String path, Map<String, Object> body, String auth) throws Exception {
        return json.readTree(mvc.perform(post(path).header("Token", auth).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(body))).andReturn().getResponse().getContentAsByteArray());
    }

    private static JsonNode ok(JsonNode response) {
        assertThat(response.path("code").asInt()).as("response %s", response).isEqualTo(200);
        return response.path("data");
    }

    private static Map<String, Object> input(JsonNode run, Map<String, Object> fields) {
        return Map.of("questionId", run.at("/nextAction/questionId").asText(),
                "expectedVersion", run.path("version").asLong(), "planning", fields);
    }

    private static Map<String, Object> confirmation(JsonNode run) {
        JsonNode draft = run.at("/result/draft");
        return Map.of("draftId", draft.path("draftId").asText(), "draftVersion", draft.path("draftVersion").asLong(),
                "baseVersion", draft.path("baseVersion").asText());
    }

    private static String runId(JsonNode run) {
        return run.path("runId").asText();
    }

    private String planId(String path, LocalDate date) {
        return jdbc.queryForObject("SELECT daily_plan_id FROM daily_plan WHERE path_id = ? AND plan_date = ?",
                String.class, path, date);
    }

    private int count(String sql, Object argument) {
        return jdbc.queryForObject(sql, Integer.class, argument);
    }
}
