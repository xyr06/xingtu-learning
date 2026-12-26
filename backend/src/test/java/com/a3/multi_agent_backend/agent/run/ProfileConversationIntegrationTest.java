package com.a3.multi_agent_backend.agent.run;

import com.a3.multi_agent_backend.agent.planning.NativeStudyPlanner;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.model.dto.ChatSendDTO;
import com.a3.multi_agent_backend.service.DailyPlanProtection;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

@ActiveProfiles("demo")
// Reproduce the legacy rule-based deployment. Model-specific tests supply their own clients.
@org.junit.jupiter.api.Tag("legacy")
@SpringBootTest(properties = {"agent.conversation.model-enabled=false","app.env-imports=optional:file:./.env.profile-test-unused[.properties]",
        "agent.runtime.worker-enabled=false"})
class ProfileConversationIntegrationTest {
    @Autowired NativeChatAgent chat;
    @Autowired AgentRunStore store;
    @Autowired NativeStudyPlanner planner;
    @Autowired PublicCourseCatalog catalog;
    @Autowired JdbcTemplate jdbc;
    String owner;
    String session;

    @BeforeEach void setup() {
        owner = UUID.randomUUID().toString().replace("-", "");
        session = UUID.randomUUID().toString().replace("-", "");
        jdbc.update("INSERT INTO `user` (id,mobile,password) VALUES (?,?,?)", owner, owner.substring(0,18), "test-only");
        jdbc.update("INSERT INTO chat_session(id,user_id,title) VALUES (?,?,?)", session, owner, "profile regression");
        ThreadLocalUtil.set(Map.of("id", owner));
    }

    @AfterEach void clearClaims() { ThreadLocalUtil.remove(); }

    NativeChatAgent.Turn reply(String text, NativeChatAgent.Turn previous) {
        return reply(text,previous,null);
    }
    NativeChatAgent.Turn reply(String text, NativeChatAgent.Turn previous,AgentRun.Planning typed) {
        var request = new ChatSendDTO();
        request.setPlanningInput(typed);
        request.setMode("profile_build");
        request.setSessionId(session);
        request.setContent(text);
        if (previous != null) request.setEventId((String) previous.payload().get("eventId"));
        return chat.reply(owner, session, UUID.randomUUID().toString().replace("-", ""), request, text,
                () -> true, stage -> {}, run -> {});
    }

    AgentRun.View active() { return store.get(owner, store.chatActiveRun(owner, session)); }

    @Test void explicitCourseCorrectionReplacesOldCourseAndDropsItsMaterialState() {
        var link = new AgentRun.MaterialLink("old-course-notes", 1, "微观讲义", "a".repeat(64));
        var planning = new AgentRun.Planning(null, null, null, null, null, null, null, null)
                .withCourseName("微观经济学")
                .withDiscovery(new AgentRun.Discovery(java.util.List.of(), Map.of("examScope", "微观第一章", "materials", "微观讲义"),
                        false, new AgentRun.ProfileDialogue(null, null, null, null, java.util.List.of(), java.util.List.of(link))));
        var run = store.createChat(owner, new AgentRun.Create("chat:course-correction", session, "我要学微观经济学",
                null, AgentRun.Mode.PROFILE, null, planning), false, null);
        var previous = new NativeChatAgent.Turn(Map.of("eventId", "native-chat:" + run.nextAction().questionId()), null, null);
        try {
            reply("不好意思打错了，不是微观，是宏观经济学。目标是期末考到80分，零基础，每天1小时，周末不学。", previous);
            var state = store.chatState(owner, session, run.runId()).planning();
            assertThat(state.courseName()).isEqualTo("宏观经济学");
            assertThat(state.goal()).isEqualTo("期末考到80分");
            assertThat(state.discovery()).isNull();
        } finally {
            store.cancel(owner, run.runId());
        }
    }

    @Test void completeFreeTextUsesTheExistingChatEntryPointWithoutReaskingKnownFields() throws Exception {
        Object originalCoordinator = org.springframework.test.util.ReflectionTestUtils.getField(chat, "profileDialogue");
        Object originalConversation = org.springframework.test.util.ReflectionTestUtils.getField(chat, "conversation");
        Object originalModelFlag = org.springframework.test.util.ReflectionTestUtils.getField(chat, "modelConversation");
        var conversation = org.mockito.Mockito.mock(StarConversationAgent.class);
        org.mockito.Mockito.when(conversation.question(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString())).thenCallRealMethod();
        var models = org.mockito.Mockito.mock(com.a3.multi_agent_backend.agent.AgentModelClients.class);
        var json = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        org.mockito.Mockito.when(models.decision(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(json.readTree("{\"action\":\"ask\",\"field\":\"courseId\",\"question\":\"是法语吗？\"}"));
        var materials = (com.a3.multi_agent_backend.agent.planning.ProfileMaterials)
                org.springframework.test.util.ReflectionTestUtils.getField(planner, "profileMaterials");
        var history = (com.a3.multi_agent_backend.agent.planning.ProfilePlanningDetails)
                org.springframework.test.util.ReflectionTestUtils.getField(planner, "profileDetails");
        org.springframework.test.util.ReflectionTestUtils.setField(chat, "profileDialogue",
                new ProfileDialogueCoordinator(models, materials, json, history));
        org.springframework.test.util.ReflectionTestUtils.setField(chat, "conversation", conversation);
        org.springframework.test.util.ReflectionTestUtils.setField(chat, "modelConversation", true);
        try {
            var start = DailyPlanProtection.today().plusDays(2);
            var end = start.plusDays(13);
            String input = "我想做个学习画像：学法语，目标是三个月内能日常对话，完全零基础，学习周期"
                    + start + "到" + end + "，每天45分钟，周末也学";
            var request = new ChatSendDTO();
            request.setMode("auto");
            request.setSessionId(session);
            request.setContent(input);
            var turn = chat.reply(owner, session, UUID.randomUUID().toString(), request, input,
                    () -> true, stage -> {}, run -> {});
            assertThat(turn.payload().get("question").toString()).contains("课件").doesNotContain("是法语吗");
            assertThat(chat.pendingContext(owner, session)).containsEntry("profileTopic", "materials");
            var planning = store.chatState(owner, session, active().runId()).planning();
            assertThat(planning.courseName()).isEqualTo("法语");
            assertThat(planning.goal()).isEqualTo("三个月内能日常对话");
            assertThat(planning.foundation()).isEqualTo("零基础");
            assertThat(planning.startDate()).isEqualTo(start);
            assertThat(planning.deadline()).isEqualTo(end);
            assertThat(planning.dailyMinutes()).isEqualTo(45);
            assertThat(planning.weekendMinutes()).isEqualTo(45);
            org.mockito.Mockito.verify(conversation, org.mockito.Mockito.never())
                    .initialProfile(org.mockito.ArgumentMatchers.anyString());
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(chat, "conversation", originalConversation);
            org.springframework.test.util.ReflectionTestUtils.setField(chat, "profileDialogue", originalCoordinator);
            org.springframework.test.util.ReflectionTestUtils.setField(chat, "modelConversation", originalModelFlag);
        }
    }

    @Test void pastExamQuestionKeepsTheOtherFactsForAReplacementPeriod() {
        var initial = reply("构建画像：学地理，目标是通过期末，零基础，2020-06-15考试，每天45分钟", null);
        assertThat(initial.payload().get("question").toString()).contains("这个日期已经过去", "学习周期");
        var state = store.chatState(owner, session, active().runId()).planning();
        assertThat(state.goal()).isEqualTo("通过期末");
        assertThat(state.dailyMinutes()).isEqualTo(45);
        assertThat(state.examDate()).isNull();
        var start = DailyPlanProtection.today().plusDays(1);
        reply("学习周期" + start + "到" + start.plusDays(7), initial);
        assertThat(active().status()).isEqualTo(AgentRun.Status.QUEUED);
        store.cancel(owner, active().runId());
    }

    @Test void customSubjectIsNotConsumedAsGoalOrFoundationAndCanBeConfirmedPrivately() {
        int publicCourses = catalog.list().size();
        var first = reply("构建学习画像", null);
        assertThat(active().nextAction().fields()).containsExactly("courseId");
        var goal = reply("计量经济学", first);
        assertThat(goal.payload().get("question")).isEqualTo("你的学习目标是什么？");
        var state = store.chatState(owner, session, active().runId());
        assertThat(state.courseId()).isNull();
        assertThat(state.planning().courseName()).isEqualTo("计量经济学");
        assertThat(state.planning().goal()).isNull();
        assertThat(state.planning().foundation()).isNull();

        var repeat = reply("计量经济学", goal);
        assertThat(repeat.payload().get("eventId")).isEqualTo(goal.payload().get("eventId"));
        assertThat(repeat.payload().get("question").toString()).contains("已经记录", "学习目标");
        var foundation = reply("通过期末考试", repeat);
        assertThat(foundation.payload().get("question").toString()).contains("基础");
        var deadline = reply("零基础", foundation);
        assertThat(deadline.payload().get("question").toString()).contains("开始和结束日期");
        var start=DailyPlanProtection.today().plusDays(1);
        var end=DailyPlanProtection.today().plusDays(14);
        var minutes = reply("学习周期："+start+" 至 "+end, deadline,
                new AgentRun.Planning(null,null,end,null,start,null,null,null));
        assertThat(minutes.payload().get("question").toString()).contains("学习时间");
        var completed=reply("每天30分钟", minutes,new AgentRun.Planning(null,null,null,30,null,null,null,null));
        assertThat(active().status()).isEqualTo(AgentRun.Status.QUEUED);
        var collected=store.chatState(owner,session,active().runId()).planning();
        assertThat(collected.learningHistory()).isNull();
        assertThat(collected.availableSlots()).isNull();
        assertThat(collected.preferences()).isNull();
        var run = active();
        assertThat(run.status()).isEqualTo(AgentRun.Status.QUEUED);
        var lease = store.claim();
        assertThat(lease.id()).isEqualTo(run.runId());
        var draft = planner.prepare(owner, lease.input().mode(), lease.input().courseId(), null, lease.input().planning());
        assertThat(draft.courseId()).isNull();
        assertThat(draft.preview()).containsEntry("courseName", "计量经济学")
                .containsEntry("learningGoal", "通过期末考试").containsEntry("foundationLevel", "零基础")
                .containsEntry("courseSource", "USER_REPORTED");
        store.draftReady(lease, draft);
        var confirmed = store.confirm(owner, run.runId(), new AgentRun.Confirm(draft.draftId(), 1, draft.baseVersion()), planner::confirm);
        assertThat(confirmed.status()).isEqualTo(AgentRun.Status.SUCCEEDED);
        String profile = confirmed.result().at("/committed/profileId").asText();
        String task = confirmed.result().at("/committed/taskId").asText();
        assertThat(jdbc.queryForObject("SELECT course_name FROM learning_profile WHERE profile_id=? AND user_id=?", String.class, profile, owner))
                .isEqualTo("计量经济学");
        assertThat(jdbc.queryForObject("SELECT course_id FROM agent_profile_plan_settings WHERE profile_id=?", Long.class, profile)).isNull();
        assertThat(catalog.list()).hasSize(publicCourses);
        assertThatThrownBy(() -> planner.prepare(owner, AgentRun.Mode.LEARNING_PATH, null, task, null))
                .isInstanceOf(BusinessException.class).hasMessageContaining("还没有课程知识点");
        var mock=org.mockito.Mockito.mock(StarConversationAgent.class);
        org.mockito.Mockito.when(mock.learningOutline(org.mockito.ArgumentMatchers.anyMap(),org.mockito.ArgumentMatchers.anyList(),org.mockito.ArgumentMatchers.anyList()))
                .thenReturn(new StarConversationAgent.LearningOutline("先补回归模型基础，再练习假设检验",java.util.List.of(
                        new StarConversationAgent.TopicAdvice("计量经济学基础","起点较弱","解释变量与误差项"),
                        new StarConversationAgent.TopicAdvice("回归模型","为考试打好基础","手推一个简单回归案例"),
                        new StarConversationAgent.TopicAdvice("假设检验","目标是通过考试","说明检验假设与结论"))));
        Object learningContext=org.springframework.test.util.ReflectionTestUtils.getField(planner,"learningContext");
        Object original=org.springframework.test.util.ReflectionTestUtils.getField(learningContext,"conversation");
        org.springframework.test.util.ReflectionTestUtils.setField(learningContext,"conversation",mock);
        org.springframework.test.util.ReflectionTestUtils.setField(planner,"modelConversation",true);
        try {
            assertThatThrownBy(()->planner.ensureCustomCourseOutline("another-user",task)).isInstanceOf(BusinessException.class);
            org.mockito.Mockito.verifyNoInteractions(mock);
            planner.ensureCustomCourseOutline(owner,task);
            planner.ensureCustomCourseOutline(owner,task);
            org.mockito.Mockito.verify(mock,org.mockito.Mockito.times(1)).learningOutline(org.mockito.ArgumentMatchers.anyMap(),org.mockito.ArgumentMatchers.anyList(),org.mockito.ArgumentMatchers.anyList());
            var path=planner.prepare(owner,AgentRun.Mode.LEARNING_PATH,null,task,
                    new AgentRun.Planning(null,null,null,null,null,null,null,null));
            assertThat(path.preview()).containsEntry("knowledgeSource","MODEL_SUGGESTED");
            assertThat(path.courseId()).isNull();
            var pathRun=store.create(owner,new AgentRun.Create("custom-path",null,"生成学习路径",null,
                    AgentRun.Mode.LEARNING_PATH,task,new AgentRun.Planning(null,null,null,null,null,null,null,null)));
            store.draftReady(store.claim(),path);
            var saved=store.confirm(owner,pathRun.runId(),new AgentRun.Confirm(path.draftId(),1,path.baseVersion()),planner::confirm);
            assertThat(saved.status()).isEqualTo(AgentRun.Status.SUCCEEDED);
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(learningContext,"conversation",original);
            org.springframework.test.util.ReflectionTestUtils.setField(planner,"modelConversation",false);
        }
    }

    @Test void coreCompletionRequestsAdaptiveDetailAndSkipCanFinish() throws Exception {
        var mock=org.mockito.Mockito.mock(StarConversationAgent.class);
        var discovery=new AgentRun.Discovery(java.util.List.of(new AgentRun.DiscoveryQuestion("examScope","准备哪种考试，范围是什么？")),Map.of());
        org.mockito.Mockito.when(mock.reviewProfile(org.mockito.ArgumentMatchers.any())).thenReturn(discovery);
        org.mockito.Mockito.when(mock.question(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString())).thenCallRealMethod();
        org.mockito.Mockito.when(mock.interpretDetail(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any())).thenCallRealMethod();
        var decisions=org.mockito.Mockito.mock(com.a3.multi_agent_backend.agent.AgentModelClients.class);
        var objectMapper=new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        org.mockito.Mockito.when(decisions.decision(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any()))
                .thenReturn(objectMapper.readTree("{\"action\":\"ask\",\"field\":\"examScope\",\"question\":\"准备哪种考试，范围是什么？\"}"),
                        objectMapper.readTree("{\"action\":\"finish\",\"summary\":\"目标是应试，先补基础，按每天45分钟安排。\"}"));
        var selected=org.springframework.test.util.ReflectionTestUtils.getField(chat,"profileDialogue");
        var materialTools=org.springframework.test.util.ReflectionTestUtils.getField(planner,"profileMaterials");
        var profileDetails=org.springframework.test.util.ReflectionTestUtils.getField(planner,"profileDetails");
        org.springframework.test.util.ReflectionTestUtils.setField(chat,"profileDialogue",new ProfileDialogueCoordinator(decisions,
                (com.a3.multi_agent_backend.agent.planning.ProfileMaterials)materialTools,objectMapper,
                (com.a3.multi_agent_backend.agent.planning.ProfilePlanningDetails)profileDetails));
        Object original=org.springframework.test.util.ReflectionTestUtils.getField(chat,"conversation");
        org.springframework.test.util.ReflectionTestUtils.setField(chat,"conversation",mock);
        org.springframework.test.util.ReflectionTestUtils.setField(chat,"modelConversation",true);
        try {
            var initial=new AgentRun.Planning("应付考试","基础一般",DailyPlanProtection.today().plusDays(14),null,null,null,null,null)
                    .withCourseName("计量经济学")
                    .withDiscovery(new AgentRun.Discovery(java.util.List.of(), Map.of("materials", "暂未关联资料"), false));
            var run=store.createChat(owner,new AgentRun.Create("chat:adaptive-test",session,"构建学习画像",null,AgentRun.Mode.PROFILE,null,initial),false,null);
            var previous=new NativeChatAgent.Turn(Map.of("eventId","native-chat:"+run.nextAction().questionId()),null,null);
            var detail=reply("每天45分钟",previous,new AgentRun.Planning(null,null,null,45,null,null,null,null));
            assertThat(active().status()).isEqualTo(AgentRun.Status.WAITING_INPUT);
            assertThat(active().nextAction().fields()).containsExactly("profileDetail");
            assertThat(detail.payload().get("question").toString()).contains("范围", "跳过这题");
            assertThat(chat.pendingContext(owner,session)).containsEntry("field","profileDetail");
            reply("跳过这题",detail);
            assertThat(active().status()).isEqualTo(AgentRun.Status.QUEUED);
            var lease=store.claim();
            var draft=planner.prepare(owner,lease.input().mode(),lease.input().courseId(),null,lease.input().planning());
            assertThat(draft.preview().get("discoveryDetails"))
                    .isEqualTo(Map.of("examScope", "暂未提供", "materials", "暂未关联资料"));
            store.draftReady(lease,draft);
            var confirmed=store.confirm(owner,run.runId(),new AgentRun.Confirm(draft.draftId(),1,draft.baseVersion()),planner::confirm);
            String profile=confirmed.result().at("/committed/profileId").asText();
            assertThat(jdbc.queryForObject("SELECT JSON_UNQUOTE(JSON_EXTRACT(slots_json,'$.discoveryDetails.examScope')) FROM agent_profile_plan_settings WHERE profile_id=?",String.class,profile)).isEqualTo("暂未提供");
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(chat,"conversation",original);
            org.springframework.test.util.ReflectionTestUtils.setField(chat,"profileDialogue",selected);
            org.springframework.test.util.ReflectionTestUtils.setField(chat,"modelConversation",false);
        }
    }

    @Test void knownCourseAndInvalidCourseRepliesDoNotFillOtherFields() {
        var first = reply("构建学习画像", null);
        var invalid = reply("每天30分钟", first);
        assertThat(invalid.payload().get("eventId")).isEqualTo(first.payload().get("eventId"));
        assertThat(active().nextAction().fields()).containsExactly("courseId");
        var goal = reply("计算机网络", invalid);
        assertThat(goal.payload().get("question")).isEqualTo("你的学习目标是什么？");
        var state = store.chatState(owner, session, active().runId());
        assertThat(state.courseId()).isNotNull();
        assertThat(state.planning().goal()).isNull();
        assertThat(state.planning().foundation()).isNull();
    }

    @Test void modelCollectionDoesNotRetainFragmentsFromLegacyRegex() {
        var mock=org.mockito.Mockito.mock(StarConversationAgent.class);
        var coordinator=org.mockito.Mockito.mock(ProfileDialogueCoordinator.class);
        var extracted=new AgentRun.Planning("准备期末","学过一点",null,null,null,null,java.util.List.of("分录"),null).withCourseName("会计学");
        org.mockito.Mockito.when(mock.initialProfile(org.mockito.ArgumentMatchers.anyString())).thenReturn(extracted);
        org.mockito.Mockito.when(mock.question(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString())).thenCallRealMethod();
        org.mockito.Mockito.when(coordinator.advance(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.isNull()))
                .thenAnswer(call->call.getArgument(1));
        Object priorConversation=org.springframework.test.util.ReflectionTestUtils.getField(chat,"conversation");
        Object priorCoordinator=org.springframework.test.util.ReflectionTestUtils.getField(chat,"profileDialogue");
        org.springframework.test.util.ReflectionTestUtils.setField(chat,"conversation",mock);
        org.springframework.test.util.ReflectionTestUtils.setField(chat,"profileDialogue",coordinator);
        org.springframework.test.util.ReflectionTestUtils.setField(chat,"modelConversation",true);
        try {
            reply("我想准备会计学期末，之前学过一点，分录经常写错",null);
            var planning=store.chatState(owner,session,active().runId()).planning();
            assertThat(planning.foundation()).isEqualTo("学过一点");
            assertThat(planning.learningHistory()).isNull();
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(chat,"conversation",priorConversation);
            org.springframework.test.util.ReflectionTestUtils.setField(chat,"profileDialogue",priorCoordinator);
            org.springframework.test.util.ReflectionTestUtils.setField(chat,"modelConversation",false);
        }
    }

    @Test void revisingDraftCanReopenAnAdaptiveQuestionBeforeGeneratingAnotherDraft() {
        var planning=new AgentRun.Planning("准备期末","基础一般",DailyPlanProtection.today().plusDays(14),45,null,null,null,null).withCourseName("会计学");
        var run=store.createChat(owner,new AgentRun.Create("chat:revise-discovery",session,"建画像",null,AgentRun.Mode.PROFILE,null,planning),false,null);
        var draft=planner.prepare(owner,AgentRun.Mode.PROFILE,null,null,planning);
        store.draftReady(store.claim(),draft);
        var discovery=new AgentRun.Discovery(java.util.List.of(new AgentRun.DiscoveryQuestion("examScope","考试覆盖哪些内容？")),Map.of(),false,
                new AgentRun.ProfileDialogue("examScope","考试覆盖哪些内容？","决定资料的学习范围",null,java.util.List.of(),java.util.List.of()));
        var revised=store.reviseChatProfile(owner,session,run.runId(),new AgentRun.Confirm(draft.draftId(),1,draft.baseVersion()),
                planning.withDiscovery(discovery),"revision-message");
        assertThat(revised.status()).isEqualTo(AgentRun.Status.WAITING_INPUT);
        assertThat(revised.nextAction().fields()).containsExactly("profileDetail");
        assertThat(revised.result()).isNull();
    }

    @Test void legacyPollutedCheckpointRecoversWithoutLosingValidTime() {
        var planning = new AgentRun.Planning("计量经济学", "计量经济学", null, 45, null, null, null, null);
        var run = store.createChat(owner, new AgentRun.Create("chat:legacy-profile", session, "构建学习画像", null,
                AgentRun.Mode.PROFILE, null, planning), false, null);
        var question = new NativeChatAgent.Turn(Map.of("eventId", "native-chat:" + run.nextAction().questionId()), null, null);
        var goal = reply("计量经济学", question);
        assertThat(goal.payload().get("question")).isEqualTo("你的学习目标是什么？");
        var restored = store.chatState(owner, session, run.runId()).planning();
        assertThat(restored.goal()).isNull();
        assertThat(restored.foundation()).isNull();
        assertThat(restored.dailyMinutes()).isEqualTo(45);
    }

    @Test void mentioningPrerequisiteCourseInFoundationDoesNotOverwriteCourseOrGoal() throws Exception {
        assertThat(NativeChatAgent.profileStatements("学过概率论，但是没有学过这门课", "foundation")).isNull();
        assertThat(NativeChatAgent.profileStatements("学过概率论，但是没有学过这门课", null)).isNull();

        Object originalCoordinator = org.springframework.test.util.ReflectionTestUtils.getField(chat, "profileDialogue");
        Object originalConversation = org.springframework.test.util.ReflectionTestUtils.getField(chat, "conversation");
        Object originalModelFlag = org.springframework.test.util.ReflectionTestUtils.getField(chat, "modelConversation");
        var conversation = org.mockito.Mockito.mock(StarConversationAgent.class);
        org.mockito.Mockito.when(conversation.interpret(
                org.mockito.ArgumentMatchers.eq("学过概率论，但是没有学过这门课"),
                org.mockito.ArgumentMatchers.eq("foundation"),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(new StarConversationAgent.Collection(
                        new AgentRun.Planning(null, "学过概率论，未学过计量经济学", null, null, null, null, null, null, null, "学过概率论", null, "概率论"),
                        null));
        org.mockito.Mockito.when(conversation.question(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString())).thenCallRealMethod();
        var models = org.mockito.Mockito.mock(com.a3.multi_agent_backend.agent.AgentModelClients.class);
        var json = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        org.mockito.Mockito.when(models.decision(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(json.readTree("{\"action\":\"ask\",\"field\":\"deadline\",\"question\":\"请选择学习周期。\"}"));
        var materials = (com.a3.multi_agent_backend.agent.planning.ProfileMaterials)
                org.springframework.test.util.ReflectionTestUtils.getField(planner, "profileMaterials");
        var history = (com.a3.multi_agent_backend.agent.planning.ProfilePlanningDetails)
                org.springframework.test.util.ReflectionTestUtils.getField(planner, "profileDetails");
        org.springframework.test.util.ReflectionTestUtils.setField(chat, "profileDialogue",
                new ProfileDialogueCoordinator(models, materials, json, history));
        org.springframework.test.util.ReflectionTestUtils.setField(chat, "conversation", conversation);
        org.springframework.test.util.ReflectionTestUtils.setField(chat, "modelConversation", true);

        var planning = new AgentRun.Planning("应付期末考试", null, null, null, null, null, null, null)
                .withCourseName("计量经济学");
        var run = store.createChat(owner, new AgentRun.Create("chat:prereq-foundation", session, "计量经济学",
                null, AgentRun.Mode.PROFILE, null, planning), false, null);
        var previous = new NativeChatAgent.Turn(Map.of("eventId", "native-chat:" + run.nextAction().questionId()), null, null);
        try {
            var next = reply("学过概率论，但是没有学过这门课", previous);
            var state = store.chatState(owner, session, run.runId());
            assertThat(state.courseId()).isNull();
            assertThat(state.planning().courseName()).isEqualTo("计量经济学");
            assertThat(state.planning().goal()).isEqualTo("应付期末考试");
            assertThat(state.planning().foundation()).isEqualTo("学过概率论，未学过计量经济学");
            assertThat(next.payload().get("question").toString()).contains("学习周期");
            assertThat(active().nextAction().fields()).containsExactly("deadline");
        } finally {
            store.cancel(owner, run.runId());
            org.springframework.test.util.ReflectionTestUtils.setField(chat, "conversation", originalConversation);
            org.springframework.test.util.ReflectionTestUtils.setField(chat, "profileDialogue", originalCoordinator);
            org.springframework.test.util.ReflectionTestUtils.setField(chat, "modelConversation", originalModelFlag);
        }
    }
}
