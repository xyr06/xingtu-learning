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
@SpringBootTest(properties = {"app.env-imports=optional:file:./.env.profile-test-unused[.properties]",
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
        org.mockito.Mockito.when(mock.outline("计量经济学","通过期末考试"))
                .thenReturn(java.util.List.of("计量经济学基础","回归模型","假设检验"));
        Object original=org.springframework.test.util.ReflectionTestUtils.getField(planner,"conversation");
        org.springframework.test.util.ReflectionTestUtils.setField(planner,"conversation",mock);
        org.springframework.test.util.ReflectionTestUtils.setField(planner,"modelConversation",true);
        try {
            planner.ensureCustomCourseOutline("another-user",task);
            org.mockito.Mockito.verifyNoInteractions(mock);
            planner.ensureCustomCourseOutline(owner,task);
            planner.ensureCustomCourseOutline(owner,task);
            org.mockito.Mockito.verify(mock,org.mockito.Mockito.times(1)).outline("计量经济学","通过期末考试");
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
            org.springframework.test.util.ReflectionTestUtils.setField(planner,"conversation",original);
            org.springframework.test.util.ReflectionTestUtils.setField(planner,"modelConversation",false);
        }
    }

    @Test void coreCompletionRequestsAdaptiveDetailAndSkipCanFinish() {
        var mock=org.mockito.Mockito.mock(StarConversationAgent.class);
        var discovery=new AgentRun.Discovery(java.util.List.of(new AgentRun.DiscoveryQuestion("examScope","准备哪种考试，范围是什么？")),Map.of());
        org.mockito.Mockito.when(mock.reviewProfile(org.mockito.ArgumentMatchers.any())).thenReturn(discovery);
        org.mockito.Mockito.when(mock.question(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString())).thenCallRealMethod();
        org.mockito.Mockito.when(mock.answerDetail(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any())).thenCallRealMethod();
        Object original=org.springframework.test.util.ReflectionTestUtils.getField(chat,"conversation");
        org.springframework.test.util.ReflectionTestUtils.setField(chat,"conversation",mock);
        org.springframework.test.util.ReflectionTestUtils.setField(chat,"modelConversation",true);
        try {
            var initial=new AgentRun.Planning("应付考试","基础一般",DailyPlanProtection.today().plusDays(14),null,null,null,null,null)
                    .withCourseName("计量经济学");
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
            assertThat(draft.preview().get("discoveryDetails")).isEqualTo(Map.of("examScope","暂未提供"));
            store.draftReady(lease,draft);
            var confirmed=store.confirm(owner,run.runId(),new AgentRun.Confirm(draft.draftId(),1,draft.baseVersion()),planner::confirm);
            String profile=confirmed.result().at("/committed/profileId").asText();
            assertThat(jdbc.queryForObject("SELECT JSON_UNQUOTE(JSON_EXTRACT(slots_json,'$.discoveryDetails.examScope')) FROM agent_profile_plan_settings WHERE profile_id=?",String.class,profile)).isEqualTo("暂未提供");
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(chat,"conversation",original);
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
}
