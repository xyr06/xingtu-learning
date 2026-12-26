package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.mapper.DailyPlanFeedbackMapper;
import com.a3.multi_agent_backend.mapper.DailyPlanMapper;
import com.a3.multi_agent_backend.mapper.LearningProfileMapper;
import com.a3.multi_agent_backend.mapper.LearningProfileVersionMapper;
import com.a3.multi_agent_backend.mapper.LearningPathMapper;
import com.a3.multi_agent_backend.mapper.StageTaskMapper;
import com.a3.multi_agent_backend.mapper.UserMapper;
import com.a3.multi_agent_backend.model.dto.BuildProfileDTO;
import com.a3.multi_agent_backend.model.entity.DailyPlan;
import com.a3.multi_agent_backend.model.entity.DailyPlanFeedback;
import com.a3.multi_agent_backend.model.entity.LearningProfile;
import com.a3.multi_agent_backend.model.entity.LearningProfileVersion;
import com.a3.multi_agent_backend.model.entity.LearningPath;
import com.a3.multi_agent_backend.model.entity.StageTask;
import com.a3.multi_agent_backend.model.entity.User;
import com.a3.multi_agent_backend.model.vo.ProfileAgentCallResultVO;
import com.a3.multi_agent_backend.model.vo.ProfileAgentResultVO;
import com.a3.multi_agent_backend.service.agent.ProfileAgentClient;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static java.util.Map.entry;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LearningProfileServiceImplTest {

    @Mock
    private ProfileAgentClient profileAgentClient;
    @Mock
    private UserMapper userMapper;
    @Mock
    private StageTaskMapper stageTaskMapper;
    @Mock
    private LearningProfileMapper learningProfileMapper;
    @Mock
    private LearningProfileVersionMapper learningProfileVersionMapper;
    @Mock
    private DailyPlanMapper dailyPlanMapper;
    @Mock
    private DailyPlanFeedbackMapper dailyPlanFeedbackMapper;
    @Mock
    private LearningPathMapper learningPathMapper;

    private LearningProfileServiceImpl service;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), "test"),
                LearningProfile.class
        );
        service = new LearningProfileServiceImpl();
        ReflectionTestUtils.setField(service, "profileAgentClient", profileAgentClient);
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        ReflectionTestUtils.setField(service, "stageTaskMapper", stageTaskMapper);
        ReflectionTestUtils.setField(service, "learningProfileVersionMapper", learningProfileVersionMapper);
        ReflectionTestUtils.setField(service, "dailyPlanMapper", dailyPlanMapper);
        ReflectionTestUtils.setField(service, "dailyPlanFeedbackMapper", dailyPlanFeedbackMapper);
        ReflectionTestUtils.setField(service, "learningPathMapper", learningPathMapper);
        ReflectionTestUtils.setField(service, "baseMapper", learningProfileMapper);
        ThreadLocalUtil.set(Map.of("id", "user-1"));
    }

    @AfterEach
    void tearDown() {
        ThreadLocalUtil.remove();
    }

    @Test
    void importingInitialDraftCreatesFirstConfirmedVersion() {
        when(learningProfileVersionMapper.selectList(any())).thenReturn(List.of());

        service.importProfileDraft(profilePayload("数据结构", "掌握树与图"), "build", null);

        ArgumentCaptor<LearningProfileVersion> versionCaptor =
                ArgumentCaptor.forClass(LearningProfileVersion.class);
        verify(learningProfileVersionMapper).insert(versionCaptor.capture());
        assertEquals(1, versionCaptor.getValue().getVersion());
        assertEquals("build", versionCaptor.getValue().getSource());
        assertEquals("数据结构学习画像", versionCaptor.getValue().getTitle());
    }

    @Test
    void createsIndependentTasksForMultipleCourses() {
        when(learningProfileVersionMapper.selectList(any())).thenReturn(List.of());
        service.importProfileDraft(profilePayload("数据结构","掌握树与图"),"build",null);
        service.importProfileDraft(profilePayload("计算机网络","掌握网络协议"),"build",null);
        verify(stageTaskMapper,org.mockito.Mockito.times(2)).insert(any(StageTask.class));
        verify(stageTaskMapper,never()).delete(any());
    }

    @Test
    void importingUpdateKeepsOldVersionAndCreatesNewConfirmedVersion() throws Exception {
        StageTask task = new StageTask();
        task.setTaskId("task-1");
        task.setProfileId("profile-1");
        task.setUserId("user-1");
        task.setTitle("数据结构");
        task.setCourseName("数据结构");
        task.setStatus("active");
        when(stageTaskMapper.selectOne(any())).thenReturn(task);

        LearningProfile current = new LearningProfile();
        current.setProfileId("profile-1");
        current.setUserId("user-1");
        current.setCourseName("数据结构");
        current.setMajor("软件工程");
        current.setGrade("本科二年级");
        current.setLearningGoal("掌握线性表");
        current.setCreateTime(LocalDateTime.now().minusDays(1));
        when(learningProfileMapper.selectById("profile-1")).thenReturn(current);
        when(learningProfileVersionMapper.selectCount(any())).thenReturn(1L);

        LearningProfileVersion oldVersion = new LearningProfileVersion();
        oldVersion.setVersion(1);
        when(learningProfileVersionMapper.selectList(any())).thenReturn(List.of(oldVersion));

        Map<String, Object> updatePayload = new LinkedHashMap<>(
                profilePayload("数据结构", "掌握树与图")
        );
        updatePayload.put("_changeEvent", Map.of(
                "requestText", "请帮我重点加强图论算法和练习",
                "requestedAt", "2026-07-15T10:30:00"
        ));
        Map<String, Object> response = service.importProfileDraft(
                updatePayload, "update", "task-1"
        );

        ArgumentCaptor<LearningProfileVersion> versionCaptor =
                ArgumentCaptor.forClass(LearningProfileVersion.class);
        verify(learningProfileVersionMapper).insert(versionCaptor.capture());
        assertEquals(2, versionCaptor.getValue().getVersion());
        assertEquals("update", versionCaptor.getValue().getSource());
        assertEquals("profile-1", versionCaptor.getValue().getProfileId());
        assertEquals("task-1", versionCaptor.getValue().getTaskId());
        assertEquals("profile-1", response.get("profileId"));
        Map<String, Object> savedSnapshot = new ObjectMapper().readValue(
                versionCaptor.getValue().getSnapshotJson(),
                new TypeReference<Map<String, Object>>() {}
        );
        Map<?, ?> savedChangeEvent = (Map<?, ?>) savedSnapshot.get("_changeEvent");
        assertEquals("请帮我重点加强图论算法和练习", savedChangeEvent.get("requestText"));
        assertEquals("2026-07-15T10:30:00", savedChangeEvent.get("requestedAt"));
        assertNull(savedChangeEvent.get("planningAction"));
        assertEquals("掌握树与图", current.getLearningGoal());
        assertEquals("软件工程", current.getMajor());
        assertEquals("本科二年级", current.getGrade());
        verify(learningProfileMapper).updateById(current);
        verify(learningProfileMapper, never()).insert(any(LearningProfile.class));
        verify(stageTaskMapper, never()).insert(any(StageTask.class));
    }

    @Test
    void profileVersionHistoryReturnsOriginalRequestAndLinkedPlanningAction() {
        StageTask task = new StageTask();
        task.setTaskId("task-1");
        task.setProfileId("profile-1");
        task.setUserId("user-1");
        when(stageTaskMapper.selectOne(any())).thenReturn(task);

        LearningProfileVersion version = new LearningProfileVersion();
        version.setVersionId("version-2");
        version.setTaskId("task-1");
        version.setProfileId("profile-1");
        version.setUserId("user-1");
        version.setVersion(2);
        version.setSource("update");
        version.setSnapshotJson("""
                {
                  "courseName": "计算机网络",
                  "learningGoal": "补强 TCP/IP 核心概念",
                  "_changeEvent": {
                    "requestText": "我想从今天起补强 TCP/IP",
                    "requestedAt": "2026-07-15T10:30:00",
                    "planningAction": "REPLAN_PATH",
                    "planningActionLabel": "已联动重规划学习路径",
                    "changeSummary": "学习目标发生变化"
                  }
                }
                """);
        when(learningProfileVersionMapper.selectList(any())).thenReturn(List.of(version));

        List<Map<String, Object>> result = service.listProfileVersions("task-1");

        Map<String, Object> historyItem = result.get(0);
        Map<?, ?> profile = (Map<?, ?>) historyItem.get("profile");
        Map<?, ?> changeEvent = (Map<?, ?>) historyItem.get("changeEvent");
        assertFalse(profile.containsKey("_changeEvent"));
        assertEquals("我想从今天起补强 TCP/IP", changeEvent.get("requestText"));
        assertEquals("REPLAN_PATH", changeEvent.get("planningAction"));
        assertEquals("学习目标发生变化", changeEvent.get("changeSummary"));
    }

    @Test
    void recordingPlanningActionUpdatesTheExactProfileVersionEvent() throws Exception {
        LearningProfileVersion version = new LearningProfileVersion();
        version.setVersionId("version-2");
        version.setTaskId("task-1");
        version.setProfileId("profile-1");
        version.setUserId("user-1");
        version.setVersion(2);
        version.setSource("update");
        version.setSnapshotJson("""
                {
                  "courseName": "计算机网络",
                  "_changeEvent": {
                    "requestText": "从今天起调整路径",
                    "requestedAt": "2026-07-15T10:30:00",
                    "planningAction": null,
                    "planningActionLabel": "待选择联动方式"
                  }
                }
                """);
        when(learningProfileVersionMapper.selectOne(any())).thenReturn(version);

        Map<String, Object> response = service.recordPlanningAction(
                "version-2", "REPLAN_PATH", "task-1"
        );

        ArgumentCaptor<LearningProfileVersion> versionCaptor =
                ArgumentCaptor.forClass(LearningProfileVersion.class);
        verify(learningProfileVersionMapper).updateById(versionCaptor.capture());
        Map<String, Object> savedSnapshot = new ObjectMapper().readValue(
                versionCaptor.getValue().getSnapshotJson(),
                new TypeReference<Map<String, Object>>() {}
        );
        Map<?, ?> event = (Map<?, ?>) savedSnapshot.get("_changeEvent");
        assertEquals("从今天起调整路径", event.get("requestText"));
        assertEquals("REPLAN_PATH", event.get("planningAction"));
        assertEquals("version-2", response.get("versionId"));
        assertEquals(event, response.get("changeEvent"));
    }

    @Test
    void publicPlanningActionEndpointCannotClaimReplanBeforeImportSucceeds() {
        assertThrows(
                BusinessException.class,
                () -> service.recordPlanningAction("version-2", "REPLAN_PATH")
        );

        verify(learningProfileVersionMapper, never()).selectOne(any());
        verify(learningProfileVersionMapper, never()).updateById(any(LearningProfileVersion.class));
    }

    @Test
    void recordingPlanningActionRejectsVersionFromAnotherStageTask() {
        LearningProfileVersion version = new LearningProfileVersion();
        version.setVersionId("version-2");
        version.setTaskId("task-1");
        version.setProfileId("profile-1");
        version.setUserId("user-1");
        version.setVersion(2);
        version.setSource("update");
        version.setSnapshotJson("""
                {"_changeEvent":{"requestText":"调整画像"}}
                """);
        when(learningProfileVersionMapper.selectOne(any())).thenReturn(version);

        assertThrows(
                BusinessException.class,
                () -> service.recordPlanningAction(
                        "version-2", "REPLAN_PATH", "task-from-another-artifact"
                )
        );

        verify(learningProfileVersionMapper, never()).updateById(any(LearningProfileVersion.class));
    }

    @Test
    void buildingDraftWithoutImportDoesNotCreateVersion() {
        User user = new User();
        user.setId("user-1");
        when(userMapper.selectById("user-1")).thenReturn(user);

        ProfileAgentResultVO profileResult = new ProfileAgentResultVO();
        profileResult.setCourseName("数据结构");
        profileResult.setLearningGoal("掌握树与图");
        ProfileAgentCallResultVO agentResult = new ProfileAgentCallResultVO();
        agentResult.setFinished(true);
        agentResult.setProfile(profileResult);
        when(profileAgentClient.buildProfile(any())).thenReturn(agentResult);

        BuildProfileDTO request = new BuildProfileDTO();
        request.setInputText("我想学习数据结构");
        service.buildProfile(request);

        verify(learningProfileVersionMapper, never()).insert(any(LearningProfileVersion.class));
    }

    @Test
    void updatingDraftWithoutImportDoesNotCreateVersion() {
        StageTask task = new StageTask();
        task.setTaskId("task-1");
        task.setProfileId("profile-1");
        task.setUserId("user-1");
        task.setStatus("active");
        when(stageTaskMapper.selectOne(any())).thenReturn(task);

        LearningProfile current = new LearningProfile();
        current.setProfileId("profile-1");
        current.setUserId("user-1");
        current.setCourseName("数据结构");
        when(learningProfileMapper.selectById("profile-1")).thenReturn(current);

        ProfileAgentResultVO updated = new ProfileAgentResultVO();
        updated.setCourseName("数据结构");
        updated.setLearningGoal("掌握树与图");
        when(profileAgentClient.updateProfile(any(), any())).thenReturn(updated);

        service.updateProfileDraft("task-1", "增加图算法训练");

        verify(learningProfileVersionMapper, never()).insert(any(LearningProfileVersion.class));
        verify(learningProfileMapper, never()).updateById(any(LearningProfile.class));
    }

    @Test
    void updatingProfileCannotChangeItsCourse() {
        StageTask task = new StageTask();
        task.setTaskId("task-1");
        task.setProfileId("profile-1");
        task.setUserId("user-1");
        task.setStatus("active");
        when(stageTaskMapper.selectOne(any())).thenReturn(task);

        LearningProfile current = new LearningProfile();
        current.setProfileId("profile-1");
        current.setUserId("user-1");
        current.setCourseName("数据结构");
        current.setUpdateTime(LocalDateTime.now());
        when(learningProfileMapper.selectById("profile-1")).thenReturn(current);

        ProfileAgentResultVO updated = new ProfileAgentResultVO();
        updated.setCourseName("计算机网络");
        updated.setLearningGoal("掌握图算法");
        when(profileAgentClient.updateProfile(any(), any())).thenReturn(updated);

        Map<String, Object> draft = service.updateProfileDraft("task-1", "把学科改成计算机网络");
        assertEquals("数据结构", draft.get("courseName"));

        Map<String, Object> tampered = profilePayload("计算机网络", "掌握网络协议");
        assertThrows(
                BusinessException.class,
                () -> service.importProfileDraft(tampered, "update", "task-1")
        );
        verify(learningProfileMapper, never()).updateById(any(LearningProfile.class));
    }

    @Test
    void profileHistoryIncludesTaskIdsForSwipeDeletion() {
        LearningProfile current = new LearningProfile();
        current.setProfileId("profile-1");
        current.setUserId("user-1");
        current.setCourseName("数据结构");
        current.setIsCurrent(1);
        current.setCreateTime(LocalDateTime.now());

        LearningProfile history = new LearningProfile();
        history.setProfileId("profile-2");
        history.setUserId("user-1");
        history.setCourseName("计算机网络");
        history.setIsCurrent(0);
        history.setCreateTime(LocalDateTime.now().minusDays(1));
        when(learningProfileMapper.selectList(any())).thenReturn(List.of(current, history));

        StageTask currentTask = new StageTask();
        currentTask.setTaskId("task-1");
        currentTask.setProfileId("profile-1");
        currentTask.setStatus("active");
        StageTask historyTask = new StageTask();
        historyTask.setTaskId("task-2");
        historyTask.setProfileId("profile-2");
        historyTask.setPathId("path-2");
        historyTask.setStatus("completed");
        when(stageTaskMapper.selectList(any()))
                .thenReturn(List.of())
                .thenReturn(List.of(currentTask, historyTask));

        LearningPath historyPath = new LearningPath();
        historyPath.setPathId("path-2");
        historyPath.setProfileId("profile-2");
        historyPath.setUserId("user-1");
        historyPath.setVersion(1);
        historyPath.setIsCurrent(1);
        when(learningPathMapper.selectList(any())).thenReturn(List.of(historyPath));

        DailyPlan firstDay = new DailyPlan();
        firstDay.setDailyPlanId("day-1");
        firstDay.setPathId("path-2");
        firstDay.setPlanDate(java.time.LocalDate.now().minusDays(1));
        firstDay.setTasks("[{\"title\":\"任务一\"},{\"title\":\"任务二\"}]");
        DailyPlan secondDay = new DailyPlan();
        secondDay.setDailyPlanId("day-2");
        secondDay.setPathId("path-2");
        secondDay.setPlanDate(java.time.LocalDate.now());
        secondDay.setTasks("[{\"title\":\"任务三\"},{\"title\":\"任务四\"},{\"title\":\"任务五\"}]");
        when(dailyPlanMapper.selectList(any())).thenReturn(List.of(firstDay, secondDay));

        DailyPlanFeedback firstFeedback = new DailyPlanFeedback();
        firstFeedback.setDailyPlanId("day-1");
        firstFeedback.setUserId("user-1");
        firstFeedback.setCompletedTaskIndexes("[0,1]");
        DailyPlanFeedback secondFeedback = new DailyPlanFeedback();
        secondFeedback.setDailyPlanId("day-2");
        secondFeedback.setUserId("user-1");
        secondFeedback.setCompletedTaskIndexes("[0]");
        when(dailyPlanFeedbackMapper.selectList(any()))
                .thenReturn(List.of(firstFeedback, secondFeedback));

        Map<String, Object> result = service.listProfileHistory();

        Map<?, ?> currentCard = (Map<?, ?>) result.get("currentProfile");
        List<?> historyCards = (List<?>) result.get("historyProfiles");
        assertEquals("task-1", currentCard.get("taskId"));
        Map<?, ?> historyCard = (Map<?, ?>) historyCards.get(0);
        assertEquals("task-2", historyCard.get("taskId"));
        assertEquals(3, historyCard.get("completedTaskCount"));
        assertEquals(5, historyCard.get("totalTaskCount"));
        assertEquals(60, historyCard.get("taskCompletionRate"));
    }

    private Map<String, Object> profilePayload(String courseName, String learningGoal) {
        return Map.ofEntries(
                entry("courseName", courseName),
                entry("major", "软件工程"),
                entry("grade", "本科二年级"),
                entry("learningGoal", learningGoal),
                entry("foundationLevel", "一般"),
                entry("learningHistory", "已学习基础章节"),
                entry("weakPoints", List.of("递归")),
                entry("cognitiveStyle", "实践型"),
                entry("errorPreference", List.of("边界条件")),
                entry("resourcePreference", List.of("代码案例")),
                entry("availableTime", "每天 2 小时")
        );
    }
}
