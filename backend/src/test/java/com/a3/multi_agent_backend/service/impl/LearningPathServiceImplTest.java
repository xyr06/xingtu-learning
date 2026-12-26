package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.mapper.DailyPlanFeedbackMapper;
import com.a3.multi_agent_backend.mapper.DailyPlanMapper;
import com.a3.multi_agent_backend.mapper.LearningPathMilestoneMapper;
import com.a3.multi_agent_backend.mapper.LearningPathMapper;
import com.a3.multi_agent_backend.mapper.LearningProfileMapper;
import com.a3.multi_agent_backend.mapper.StageTaskMapper;
import com.a3.multi_agent_backend.model.dto.DailyPlanFeedbackDTO;
import com.a3.multi_agent_backend.model.entity.DailyPlan;
import com.a3.multi_agent_backend.model.entity.DailyPlanFeedback;
import com.a3.multi_agent_backend.model.entity.LearningPath;
import com.a3.multi_agent_backend.model.entity.LearningPathMilestone;
import com.a3.multi_agent_backend.model.entity.LearningProfile;
import com.a3.multi_agent_backend.model.entity.StageTask;
import com.a3.multi_agent_backend.model.vo.DailyPlanAgentResultVO;
import com.a3.multi_agent_backend.model.vo.PathAgentResultVO;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class LearningPathServiceImplTest {

    @Mock
    private LearningPathMapper learningPathMapper;

    @Mock
    private LearningPathMilestoneMapper milestoneMapper;

    @Mock
    private DailyPlanMapper dailyPlanMapper;

    @Mock
    private DailyPlanFeedbackMapper feedbackMapper;

    @Mock
    private StageTaskMapper stageTaskMapper;

    @Mock
    private LearningProfileMapper learningProfileMapper;

    private LearningPathServiceImpl learningPathService;

    @BeforeEach
    void setUp() {
        learningPathService = new LearningPathServiceImpl();
        ReflectionTestUtils.setField(learningPathService, "learningPathMapper", learningPathMapper);
        ReflectionTestUtils.setField(learningPathService, "milestoneMapper", milestoneMapper);
        ReflectionTestUtils.setField(learningPathService, "dailyPlanMapper", dailyPlanMapper);
        ReflectionTestUtils.setField(learningPathService, "feedbackMapper", feedbackMapper);
        ReflectionTestUtils.setField(learningPathService, "stageTaskMapper", stageTaskMapper);
        ReflectionTestUtils.setField(learningPathService, "learningProfileMapper", learningProfileMapper);
        ThreadLocalUtil.set(Map.of("id", "user-1"));
    }

    @AfterEach
    void tearDown() {
        ThreadLocalUtil.remove();
    }

    @Test
    void returnsEmptyStructureWhenCurrentPathDoesNotExist() {
        when(learningPathMapper.selectOne(any())).thenReturn(null);

        Map<String, Object> result = learningPathService.getCurrentPath("profile-1");

        assertNull(result.get("pathId"));
        assertEquals("profile-1", result.get("profileId"));
        assertEquals("empty", result.get("status"));
        assertEquals("not_available", result.get("dailyPlanStatus"));
        assertEquals(List.of(), result.get("dailyPlans"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void addsLegacyAssessmentContractAlongsideCurrentFields() {
        Map<String, Object> input = new LinkedHashMap<>();
        List<Map<String, Object>> notes = List.of(Map.of("title", "运输层笔记", "content", "TCP 使用确认与重传"));
        List<Map<String, Object>> mistakes = List.of(Map.of("knowledgePoint", "TCP", "errorPoint", "混淆流量控制与拥塞控制"));
        input.put("studyNotes", notes);
        input.put("mistakeRecords", mistakes);

        LearningPath path = new LearningPath();
        path.setStartDate(LocalDate.of(2026, 7, 13));

        LearningProfile profile = new LearningProfile();
        profile.setLearningGoal("掌握计算机网络");
        profile.setFoundationLevel("一般");
        profile.setWeakPoints("[\"TCP\"]");

        DailyPlan dailyPlan = new DailyPlan();
        dailyPlan.setPlanDate(LocalDate.of(2026, 7, 15));
        dailyPlan.setSortOrder(2);

        DailyPlanFeedback feedback = new DailyPlanFeedback();
        feedback.setActualMinutes(45);
        feedback.setQuality("great");
        feedback.setDifficulty("hard");
        feedback.setFeedback("拥塞窗口变化仍不熟练");

        List<Map<String, Object>> tasks = List.of(
                Map.of("title", "阅读 TCP 原理"),
                Map.of("title", "完成拥塞控制练习"),
                Map.of("title", "整理错题")
        );
        Map<String, Object> dailyPlanMap = new LinkedHashMap<>();
        dailyPlanMap.put("tasks", tasks);
        dailyPlanMap.put("estimatedMinutes", 60);

        ReflectionTestUtils.invokeMethod(
                learningPathService,
                "addLegacyLearningAssessmentFields",
                input,
                path,
                profile,
                dailyPlan,
                feedback,
                dailyPlanMap,
                67,
                List.of(0, 2),
                notes,
                mistakes
        );

        assertEquals(notes, input.get("studyNotes"));
        assertEquals(mistakes, input.get("mistakeRecords"));
        assertEquals(notes, input.get("learningNotes"));
        assertEquals(mistakes, input.get("wrongQuestions"));
        assertEquals(3, input.get("dayIndex"));
        assertEquals("2026-07-15", input.get("date"));

        Map<String, Object> studentProfile = (Map<String, Object>) input.get("studentProfile");
        assertEquals("掌握计算机网络", studentProfile.get("learningGoal"));
        assertEquals(List.of("TCP"), studentProfile.get("weakPoints"));

        Map<String, Object> completion = (Map<String, Object>) input.get("dailyPlanCompletion");
        assertEquals(3, completion.get("plannedTaskCount"));
        assertEquals(2, completion.get("completedTaskCount"));
        assertEquals(67, completion.get("completionRate"));
        assertEquals(60, completion.get("plannedMinutes"));
        assertEquals(45, completion.get("actualMinutes"));
        assertEquals(List.of("阅读 TCP 原理", "整理错题"), completion.get("completedTasks"));
        assertEquals(List.of("完成拥塞控制练习"), completion.get("unfinishedTasks"));
        assertEquals(5, completion.get("selfRating"));
        assertEquals("难度：hard；学习反馈：拥塞窗口变化仍不熟练", completion.get("difficultyFeedback"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void mapsDifferentCompletionRatesIntoLegacyAssessmentContract() {
        Map<String, Object> dailyPlanMap = Map.of(
                "tasks", List.of(
                        Map.of("title", "任务一"),
                        Map.of("title", "任务二"),
                        Map.of("title", "任务三")
                ),
                "estimatedMinutes", 60
        );
        List<Integer> rates = List.of(0, 33, 100);
        List<List<Integer>> completedIndexes = List.of(List.of(), List.of(0), List.of(0, 1, 2));

        for (int index = 0; index < rates.size(); index++) {
            Map<String, Object> completion = ReflectionTestUtils.invokeMethod(
                    learningPathService,
                    "buildLegacyDailyPlanCompletion",
                    dailyPlanMap,
                    null,
                    rates.get(index),
                    completedIndexes.get(index)
            );

            assertEquals(rates.get(index), completion.get("completionRate"));
            assertEquals(completedIndexes.get(index).size(), completion.get("completedTaskCount"));
        }
    }

    @Test
    void renamesOnlyTheReplannedStartMilestoneOnTimeline() {
        LearningPathMilestone milestone = new LearningPathMilestone();
        milestone.setMilestoneId("milestone-start");
        milestone.setPathId("path-current");
        milestone.setType("start");
        milestone.setTitle("学习起点");
        milestone.setTarget("明确后续学习目标、薄弱点与阶段范围");
        milestone.setPlanDate(LocalDate.of(2026, 7, 16));

        Map<String, Object> replanned = ReflectionTestUtils.invokeMethod(
                learningPathService,
                "toTimelineMilestoneMap",
                milestone,
                "replanned"
        );
        Map<String, Object> retained = ReflectionTestUtils.invokeMethod(
                learningPathService,
                "toTimelineMilestoneMap",
                milestone,
                "retained"
        );

        assertEquals("续学起点", replanned.get("title"));
        assertEquals("学习起点", retained.get("title"));
    }

    @Test
    void acceptsPathAgentResultWithoutDailyPlans() {
        LocalDate startDate = LocalDate.of(2026, 6, 14);
        PathAgentResultVO result = validPathResult(startDate, 14);

        assertDoesNotThrow(() -> ReflectionTestUtils.invokeMethod(
                learningPathService,
                "validatePathAgentResult",
                result,
                startDate,
                14
        ));
    }

    @Test
    void rejectsEndDateBeforeStartDate() {
        StageTask task = task("task-1", null, "阶段任务");
        task.setProfileId("profile-1");
        LearningProfile profile = new LearningProfile();
        profile.setProfileId("profile-1");
        when(stageTaskMapper.selectOne(any())).thenReturn(task);
        when(learningProfileMapper.selectById("profile-1")).thenReturn(profile);

        assertThrows(
                RuntimeException.class,
                () -> learningPathService.generatePathDraftWithDates(
                        "task-1",
                        LocalDate.now().plusDays(5),
                        LocalDate.now().plusDays(4)
                )
        );
    }

    @Test
    void rejectsDailyPlanExtensionBeyondNinetyDayLifecycle() {
        StageTask task = task("task-1", "path-1", "计算机网络冲刺");
        task.setPathStartDate(LocalDate.now());
        LearningPath path = path("path-1", "profile-1", "计算机网络");
        path.setStartDate(LocalDate.now());
        path.setEndDate(LocalDate.now().plusDays(13));

        DailyPlanAgentResultVO result = new DailyPlanAgentResultVO();
        result.setIsValid(true);
        result.setDailyPlans(List.of(dailyPlanItem(
                LocalDate.now().plusDays(90), "超出九十天的计划", 40
        )));

        assertThrows(
                BusinessException.class,
                () -> ReflectionTestUtils.invokeMethod(
                        learningPathService,
                        "resolveDailyPlanEndDate",
                        task,
                        path,
                        result,
                        true,
                        java.util.Set.of()
                )
        );
    }

    @Test
    void dailyPlanGenerationRequiresMultipleTasksAndDailySpecificOutcomes() {
        LearningPath path = path("path-1", "profile-1", "计算机网络");
        path.setStartDate(LocalDate.now());
        path.setEndDate(LocalDate.now().plusDays(1));
        path.setPlannedDays(2);
        LearningProfile profile = new LearningProfile();

        @SuppressWarnings("unchecked")
        Map<String, Object> input = ReflectionTestUtils.invokeMethod(
                learningPathService,
                "buildDailyPlanAgentInput",
                "request-1",
                (StageTask) null,
                path,
                profile,
                List.of(),
                Map.of()
        );
        Map<?, ?> requirements = (Map<?, ?>) input.get("generationRequirements");
        assertEquals(2, requirements.get("minimumTasksPerDay"));
        assertEquals(4, requirements.get("maximumTasksPerDay"));
        assertEquals(true, requirements.get("requireDailySpecificExpectedOutcome"));
        assertEquals(true, requirements.get("requireDistinctDailyTaskContent"));
        assertFalse(requirements.containsKey("taskPerDay"));

        PathAgentResultVO.DailyPlanItem first = dailyPlanItem(
                LocalDate.now(), "网络层", 40
        );
        PathAgentResultVO.DailyPlanItem second = dailyPlanItem(
                LocalDate.now().plusDays(1), "运输层", 40
        );
        first.setTasks(List.of());
        second.setTasks(List.of());
        DailyPlanAgentResultVO result = new DailyPlanAgentResultVO();
        result.setDailyPlans(List.of(first, second));

        ReflectionTestUtils.invokeMethod(
                learningPathService,
                "ensureGeneratedDailyPlanQuality",
                null,
                path,
                List.of(),
                result,
                List.of(),
                Set.of()
        );

        assertEquals(2, first.getTasks().size());
        assertEquals(2, second.getTasks().size());
        assertNotEquals(first.getExpectedOutcome(), second.getExpectedOutcome());
        assertTrue(second.getExpectedOutcome().contains("运输层"));
    }

    @Test
    void fallbackDailyPlanProgressesAcrossDaysWithoutRepeatingTasks() {
        LearningPath path = path("path-1", "profile-1", "计算机网络");
        path.setStartDate(LocalDate.now());
        path.setEndDate(LocalDate.now().plusDays(3));

        DailyPlanAgentResultVO result = ReflectionTestUtils.invokeMethod(
                learningPathService,
                "buildFallbackDailyPlanResult",
                (StageTask) null,
                path,
                List.of()
        );

        assertEquals(4, result.getDailyPlans().size());
        assertTrue(result.getDailyPlans().get(0).getTitle().contains("基础理解"));
        assertTrue(result.getDailyPlans().get(1).getTitle().contains("巩固训练"));
        assertTrue(result.getDailyPlans().get(2).getTitle().contains("综合应用"));
        assertTrue(result.getDailyPlans().get(3).getTitle().contains("阶段复盘"));
        assertEquals(4L, result.getDailyPlans().stream()
                .map(PathAgentResultVO.DailyPlanItem::getTasks)
                .distinct()
                .count());
        assertDoesNotThrow(() -> ReflectionTestUtils.invokeMethod(
                learningPathService,
                "validateDailyPlans",
                result.getDailyPlans(),
                List.of(),
                path.getStartDate(),
                path.getEndDate(),
                java.util.Set.of()
        ));
    }

    @Test
    void rejectsIdenticalTaskContentAcrossDifferentDates() {
        LocalDate startDate = LocalDate.now();
        PathAgentResultVO.Task sharedTask = new PathAgentResultVO.Task();
        sharedTask.setType("exercise");
        sharedTask.setTitle("完成 TCP 拥塞控制练习");
        sharedTask.setDescription("完成同一组练习并整理错因");
        sharedTask.setEstimatedMinutes(40);

        PathAgentResultVO.DailyPlanItem first = dailyPlanItem(startDate, "TCP 拥塞控制", 40);
        first.setTasks(List.of(sharedTask));
        first.setExpectedOutcome("掌握基础概念");
        PathAgentResultVO.DailyPlanItem second = dailyPlanItem(startDate.plusDays(1), "TCP 拥塞控制", 40);
        second.setTasks(List.of(sharedTask));
        second.setExpectedOutcome("完成进阶练习");

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> ReflectionTestUtils.invokeMethod(
                        learningPathService,
                        "validateDailyPlans",
                        List.of(first, second),
                        List.of(),
                        startDate,
                        startDate.plusDays(1),
                        java.util.Set.of()
                )
        );
        assertTrue(exception.getMessage().contains("跨日重复任务"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void exposesEveryPathReplanningEventAndMarksOnlyTheLatest() {
        LearningPath original = path("path-1", "profile-1", "计算机网络");
        original.setStartDate(LocalDate.of(2026, 7, 12));
        LearningPath firstUpdate = path("path-2", "profile-1", "计算机网络");
        firstUpdate.setStartDate(LocalDate.of(2026, 7, 16));
        firstUpdate.setRawAgentResult("""
                {"adaptationMetadata":{"basePathId":"path-1","changeBoundaryDate":"2026-07-16"}}
                """);
        LearningPath latestUpdate = path("path-3", "profile-1", "计算机网络");
        latestUpdate.setStartDate(LocalDate.of(2026, 7, 20));
        latestUpdate.setRawAgentResult("""
                {"adaptationMetadata":{"basePathId":"path-2","changeBoundaryDate":"2026-07-20"}}
                """);

        List<Map<String, Object>> events = ReflectionTestUtils.invokeMethod(
                learningPathService,
                "buildPlanningEvents",
                List.of(original, firstUpdate, latestUpdate),
                latestUpdate
        );

        assertEquals(2, events.size());
        assertEquals("2026-07-16", events.get(0).get("date"));
        assertEquals(false, events.get(0).get("isLatest"));
        assertEquals("2026-07-20", events.get(1).get("date"));
        assertEquals(true, events.get(1).get("isLatest"));
    }

    @Test
    void returnsTodayPlanFromTheOnlyActiveStageTask() {
        LearningPath dataPath = path("path-1", "profile-1", "数据结构");
        StageTask dataTask = task("task-1", "path-1", "数据结构冲刺");
        when(stageTaskMapper.selectOne(any())).thenReturn(dataTask);
        when(learningPathMapper.selectOne(any())).thenReturn(dataPath);
        when(milestoneMapper.selectList(any())).thenReturn(List.of());

        DailyPlan dataPlan = plan("day-1", "path-1", "递归算法", 45, "done");
        when(dailyPlanMapper.selectList(any())).thenReturn(List.of(dataPlan));

        DailyPlanFeedback feedback = new DailyPlanFeedback();
        feedback.setFeedbackId("feedback-1");
        feedback.setDailyPlanId("day-1");
        feedback.setUserId("user-1");
        feedback.setCompletionRate(100);
        feedback.setQuality("great");
        feedback.setUpdateTime(LocalDateTime.now());
        when(feedbackMapper.selectList(any())).thenReturn(List.of(feedback));
        LearningProfile profile = new LearningProfile();
        profile.setProfileId("profile-1");
        profile.setCourseName("数据结构");
        when(learningProfileMapper.selectById("profile-1")).thenReturn(profile);

        Map<String, Object> result = learningPathService.getTodayPlan(null);

        Map<?, ?> todayPlan = (Map<?, ?>) result.get("todayPlan");
        assertEquals("day-1", todayPlan.get("dailyPlanId"));
        assertEquals("path-1", result.get("pathId"));
        assertEquals("数据结构", result.get("courseName"));
        assertNull(result.get("todayPlans"));
    }

    @Test
    void persistsDailyLearningFeedback() {
        DailyPlan plan = plan("day-1", "path-1", "递归算法", 45, "todo");
        LearningPath path = path("path-1", "profile-1", "数据结构");
        when(dailyPlanMapper.selectOne(any())).thenReturn(plan);
        when(learningPathMapper.selectById("path-1")).thenReturn(path);

        DailyPlanFeedbackDTO dto = new DailyPlanFeedbackDTO();
        dto.setDailyPlanId("day-1");
        dto.setCompletionRate(80);
        dto.setQuality("great");
        dto.setDifficulty("normal");
        dto.setActualMinutes(50);
        dto.setFeedback("递归出口已经掌握");

        Map<String, Object> result = learningPathService.submitDailyFeedback(dto);

        ArgumentCaptor<DailyPlanFeedback> feedbackCaptor = ArgumentCaptor.forClass(DailyPlanFeedback.class);
        verify(feedbackMapper).insert(feedbackCaptor.capture());
        assertEquals("user-1", feedbackCaptor.getValue().getUserId());
        assertEquals("递归出口已经掌握", feedbackCaptor.getValue().getFeedback());
        assertEquals(80, result.get("completionRate"));
        assertEquals("doing", plan.getStatus());
        verify(dailyPlanMapper).updateById(plan);
    }

    @Test
    void dailyPlanUpdatePreservesProgressFeedbackAndOnlyChangesUnstartedFuturePlan() {
        LearningPath path = path("path-1", "profile-1", "计算机网络");
        DailyPlan progressedPlan = plan("day-progress", "path-1", "已开始的网络层", 45, "todo");
        progressedPlan.setPlanDate(LocalDate.now().plusDays(1));
        DailyPlan pendingPlan = plan("day-pending", "path-1", "原运输层计划", 30, "todo");
        pendingPlan.setPlanDate(LocalDate.now().plusDays(2));

        DailyPlanFeedback feedback = new DailyPlanFeedback();
        feedback.setFeedbackId("feedback-progress");
        feedback.setDailyPlanId("day-progress");
        feedback.setUserId("user-1");
        feedback.setCompletionRate(50);
        feedback.setFeedback("已经完成一半，不能被重规划覆盖");
        feedback.setUpdateTime(LocalDateTime.now());

        when(dailyPlanMapper.selectList(any())).thenReturn(List.of(progressedPlan, pendingPlan));
        when(feedbackMapper.selectList(any())).thenReturn(List.of(feedback));

        PathAgentResultVO.DailyPlanItem progressedReplacement = dailyPlanItem(
                progressedPlan.getPlanDate(), "不应覆盖的标题", 60
        );
        PathAgentResultVO.DailyPlanItem pendingReplacement = dailyPlanItem(
                pendingPlan.getPlanDate(), "调整后的运输层计划", 50
        );

        ReflectionTestUtils.invokeMethod(
                learningPathService,
                "saveDailyPlans",
                path,
                List.of(),
                List.of(progressedReplacement, pendingReplacement),
                true,
                path.getEndDate()
        );

        assertEquals("已开始的网络层", progressedPlan.getTitle());
        assertEquals(45, progressedPlan.getEstimatedMinutes());
        assertEquals("调整后的运输层计划", pendingPlan.getTitle());
        assertEquals(50, pendingPlan.getEstimatedMinutes());
        verify(dailyPlanMapper, never()).delete(any());
        verify(feedbackMapper, never()).delete(any());
        verify(dailyPlanMapper, never()).updateById(progressedPlan);
        verify(dailyPlanMapper).updateById(pendingPlan);
    }

    @Test
    void dailyPlanPreservationBoundaryReplansTodayTodoButKeepsLockedWork() {
        DailyPlan yesterdayTodo = plan("day-yesterday", "path-1", "昨天未完成", 30, "todo");
        yesterdayTodo.setPlanDate(LocalDate.now().minusDays(1));
        DailyPlan todayTodo = plan("day-today-todo", "path-1", "今天未开始", 30, "todo");
        DailyPlan todayDoing = plan("day-today-doing", "path-1", "今天进行中", 30, "doing");
        DailyPlan todayDone = plan("day-today-done", "path-1", "今天已完成", 30, "done");
        DailyPlan tomorrowTodo = plan("day-tomorrow", "path-1", "明天未开始", 30, "todo");
        tomorrowTodo.setPlanDate(LocalDate.now().plusDays(1));

        DailyPlanFeedback progress = new DailyPlanFeedback();
        progress.setDailyPlanId("day-today-todo");
        progress.setCompletionRate(25);

        assertTrue(shouldPreserve(yesterdayTodo, null), "昨天属于不可变历史");
        assertFalse(shouldPreserve(todayTodo, null), "今天 todo 且无反馈应从今日开始重排");
        assertTrue(shouldPreserve(todayDoing, null), "今天 doing 必须保留");
        assertTrue(shouldPreserve(todayDone, null), "今天 done 必须保留");
        assertTrue(shouldPreserve(todayTodo, progress), "今天已有学习进度必须保留");
        assertFalse(shouldPreserve(tomorrowTodo, null), "明天 todo 可以重排");
    }

    @Test
    void pathTimelineRetainsYesterdayAndUsesCurrentPathFromToday() {
        LearningPath oldPath = path("path-old", "profile-1", "计算机网络");
        oldPath.setVersion(1);
        oldPath.setIsCurrent(0);
        LearningPath currentPath = path("path-current", "profile-1", "计算机网络");
        currentPath.setVersion(2);
        currentPath.setStartDate(LocalDate.now());
        currentPath.setEndDate(LocalDate.now().plusDays(1));

        DailyPlan oldYesterday = plan("old-yesterday", "path-old", "昨天历史", 30, "todo");
        oldYesterday.setPlanDate(LocalDate.now().minusDays(1));
        DailyPlan oldToday = plan("old-today", "path-old", "旧版今天", 30, "todo");
        DailyPlan oldTomorrow = plan("old-tomorrow", "path-old", "旧版明天", 30, "todo");
        oldTomorrow.setPlanDate(LocalDate.now().plusDays(1));
        DailyPlan newToday = plan("new-today", "path-current", "新版今天", 45, "todo");
        DailyPlan newTomorrow = plan("new-tomorrow", "path-current", "新版明天", 45, "todo");
        newTomorrow.setPlanDate(LocalDate.now().plusDays(1));

        when(dailyPlanMapper.selectList(any()))
                .thenReturn(List.of(oldYesterday, oldToday, oldTomorrow))
                .thenReturn(List.of(newToday, newTomorrow));

        @SuppressWarnings("unchecked")
        List<DailyPlan> visible = ReflectionTestUtils.invokeMethod(
                learningPathService,
                "buildVisibleLifecyclePlans",
                "user-1",
                List.of(oldPath, currentPath)
        );

        assertEquals(
                List.of("old-yesterday", "new-today", "new-tomorrow"),
                visible.stream().map(DailyPlan::getDailyPlanId).toList()
        );
    }

    @Test
    void currentPathMilestoneRemainsReplannedAfterLaterDailyPlanUpdateAudit() {
        LearningPath currentPath = path("path-current", "profile-1", "计算机网络");
        currentPath.setRawAgentResult("""
                {
                  "adaptationMetadata": {"basePathId": "path-old"},
                  "lastDailyPlanAdjustment": {"operation": "update"}
                }
                """);
        LearningPathMilestone milestone = new LearningPathMilestone();
        milestone.setMilestoneId("milestone-current");
        milestone.setPathId("path-current");
        milestone.setClientKey("finish");
        milestone.setType("finish");
        milestone.setTitle("新版终点");
        milestone.setTarget("完成新版目标");
        milestone.setPlanDate(LocalDate.now().plusDays(2));

        @SuppressWarnings("unchecked")
        Map<String, Object> result = ReflectionTestUtils.invokeMethod(
                learningPathService,
                "toTimelineMilestoneMap",
                milestone,
                currentPath
        );

        assertEquals("replanned", result.get("adjustmentStatus"));
        assertEquals("path-current", result.get("originPathId"));
    }

    @Test
    void secondPathAdjustmentContextUsesFullLineageButOnlyLightweightHistoryFields() {
        LocalDate yesterday = LocalDate.now().minusDays(1);
        LearningPath oldPath = path("path-old", "profile-1", "计算机网络");
        oldPath.setStartDate(yesterday);
        oldPath.setEndDate(LocalDate.now().plusDays(2));
        LearningPath currentPath = path("path-current", "profile-1", "计算机网络");
        currentPath.setStartDate(LocalDate.now());
        currentPath.setEndDate(LocalDate.now().plusDays(2));
        currentPath.setVersion(2);
        currentPath.setRawAgentResult("""
                {"adaptationMetadata":{"basePathId":"path-old"}}
                """);

        LearningPathMilestone oldMilestone = new LearningPathMilestone();
        oldMilestone.setMilestoneId("milestone-old");
        oldMilestone.setPathId("path-old");
        oldMilestone.setTitle("历史起点");
        oldMilestone.setTarget("完成历史学习");
        oldMilestone.setPlanDate(yesterday);
        oldMilestone.setSortOrder(1);
        LearningPathMilestone currentMilestone = new LearningPathMilestone();
        currentMilestone.setMilestoneId("milestone-current");
        currentMilestone.setPathId("path-current");
        currentMilestone.setTitle("当前阶段");
        currentMilestone.setTarget("完成当前学习");
        currentMilestone.setPlanDate(LocalDate.now());
        currentMilestone.setSortOrder(1);

        DailyPlan oldPlan = plan("day-old", "path-old", "历史网络层", 30, "done");
        oldPlan.setPlanDate(yesterday);
        DailyPlan currentPlan = plan("day-current", "path-current", "当前传输层", 40, "doing");
        DailyPlanFeedback currentFeedback = new DailyPlanFeedback();
        currentFeedback.setDailyPlanId("day-current");
        currentFeedback.setUserId("user-1");
        currentFeedback.setCompletionRate(60);

        when(learningPathMapper.selectById("path-old")).thenReturn(oldPath);
        when(milestoneMapper.selectList(any()))
                .thenReturn(List.of(oldMilestone))
                .thenReturn(List.of(currentMilestone));
        when(dailyPlanMapper.selectList(any()))
                .thenReturn(List.of(oldPlan))
                .thenReturn(List.of(currentPlan));
        when(feedbackMapper.selectList(any())).thenReturn(List.of(currentFeedback));

        @SuppressWarnings("unchecked")
        Map<String, Object> context = ReflectionTestUtils.invokeMethod(
                learningPathService,
                "buildPathAdaptationContext",
                currentPath,
                "user-1",
                LocalDate.now().plusDays(1)
        );

        List<?> plans = (List<?>) context.get("lockedDailyPlans");
        List<?> milestones = (List<?>) context.get("milestones");
        assertEquals(2, plans.size());
        assertEquals(2, milestones.size());
        Map<?, ?> currentPlanContext = (Map<?, ?>) plans.get(1);
        assertEquals(60, currentPlanContext.get("completionRate"));
        assertEquals(
                java.util.Set.of("date", "status", "title", "knowledgePoint", "completionRate"),
                currentPlanContext.keySet()
        );
        Map<?, ?> milestoneContext = (Map<?, ?>) milestones.get(1);
        assertEquals(java.util.Set.of("date", "title", "target"), milestoneContext.keySet());
        assertFalse(currentPlanContext.containsKey("tasks"));
        assertFalse(currentPlanContext.containsKey("resourceSuggestions"));
    }

    @Test
    void adaptivePathDraftReturnsFullTimelineWithRetainedAndReplannedMarkers() {
        LearningPath basePath = path("path-old", "profile-1", "计算机网络");
        basePath.setStartDate(LocalDate.now().minusDays(2));
        basePath.setEndDate(LocalDate.now().plusDays(2));

        DailyPlan yesterday = plan("day-yesterday", "path-old", "已发生的历史计划", 40, "todo");
        yesterday.setPlanDate(LocalDate.now().minusDays(1));
        DailyPlan replacedToday = plan("day-today-old", "path-old", "旧版今天计划", 40, "todo");

        when(milestoneMapper.selectList(any())).thenReturn(List.of());
        when(dailyPlanMapper.selectList(any())).thenReturn(List.of(yesterday, replacedToday));
        when(feedbackMapper.selectList(any())).thenReturn(List.of());

        Map<String, Object> draft = new java.util.LinkedHashMap<>();
        draft.put("learningPath", Map.of(
                "startDate", LocalDate.now().toString(),
                "endDate", LocalDate.now().plusDays(2).toString(),
                "milestones", List.of(),
                "dailyPlans", List.of(
                        Map.of("date", LocalDate.now().toString(), "title", "新版今天计划"),
                        Map.of("date", LocalDate.now().plusDays(1).toString(), "title", "新版明天计划")
                )
        ));

        ReflectionTestUtils.invokeMethod(
                learningPathService,
                "attachAdaptivePathDraftTimeline",
                draft,
                basePath,
                LocalDate.now(),
                "user-1"
        );

        List<?> displayPlans = (List<?>) draft.get("displayDailyPlans");
        assertEquals(3, displayPlans.size());
        Map<?, ?> retainedPlan = (Map<?, ?>) displayPlans.get(0);
        Map<?, ?> replannedToday = (Map<?, ?>) displayPlans.get(1);
        assertEquals("day-yesterday", retainedPlan.get("dailyPlanId"));
        assertEquals("retained", retainedPlan.get("adjustmentStatus"));
        assertEquals("path-old", retainedPlan.get("originPathId"));
        assertEquals(true, retainedPlan.get("locked"));
        assertEquals("replanned", replannedToday.get("adjustmentStatus"));
        assertEquals(false, replannedToday.get("locked"));

        Map<?, ?> timelineSegment = (Map<?, ?>) draft.get("timelineSegment");
        Map<?, ?> retained = (Map<?, ?>) timelineSegment.get("retained");
        Map<?, ?> replanned = (Map<?, ?>) timelineSegment.get("replanned");
        assertEquals(LocalDate.now().toString(), timelineSegment.get("cutoverDate"));
        assertEquals(1, ((List<?>) retained.get("dailyPlans")).size());
        assertEquals(2, ((List<?>) replanned.get("dailyPlans")).size());
    }

    @Test
    void dailyPlanDraftKeepsPastAndDoingPlansButMarksFutureAsReplanned() {
        LearningPath path = path("path-1", "profile-1", "计算机网络");
        path.setStartDate(LocalDate.now().minusDays(1));
        path.setEndDate(LocalDate.now().plusDays(2));

        DailyPlan yesterday = plan("day-yesterday", "path-1", "昨天计划", 30, "todo");
        yesterday.setPlanDate(LocalDate.now().minusDays(1));
        DailyPlan todayDoing = plan("day-today", "path-1", "今天进行中", 45, "doing");
        DailyPlan tomorrowTodo = plan("day-tomorrow", "path-1", "旧版明天计划", 45, "todo");
        tomorrowTodo.setPlanDate(LocalDate.now().plusDays(1));

        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("dailyPlans", List.of(
                Map.of("date", LocalDate.now().minusDays(1).toString(), "title", "不应覆盖昨天"),
                Map.of("date", LocalDate.now().toString(), "title", "不应覆盖进行中"),
                Map.of("date", LocalDate.now().plusDays(1).toString(), "title", "新版明天计划"),
                Map.of("date", LocalDate.now().plusDays(2).toString(), "title", "新版后天计划")
        ));

        ReflectionTestUtils.invokeMethod(
                learningPathService,
                "mergeLockedPlansIntoDraft",
                payload,
                path,
                List.of(yesterday, todayDoing, tomorrowTodo),
                Map.of()
        );

        List<?> merged = (List<?>) payload.get("dailyPlans");
        assertEquals(4, merged.size());
        Map<?, ?> retainedYesterday = (Map<?, ?>) merged.get(0);
        Map<?, ?> retainedToday = (Map<?, ?>) merged.get(1);
        Map<?, ?> replannedTomorrow = (Map<?, ?>) merged.get(2);
        assertEquals("day-yesterday", retainedYesterday.get("dailyPlanId"));
        assertEquals("retained", retainedYesterday.get("adjustmentStatus"));
        assertEquals("day-today", retainedToday.get("dailyPlanId"));
        assertEquals("retained", retainedToday.get("adjustmentStatus"));
        assertEquals("新版明天计划", replannedTomorrow.get("title"));
        assertEquals("replanned", replannedTomorrow.get("adjustmentStatus"));
        assertEquals("path-1", replannedTomorrow.get("originPathId"));

        Map<?, ?> timelineSegment = (Map<?, ?>) payload.get("timelineSegment");
        assertEquals(2, ((List<?>) ((Map<?, ?>) timelineSegment.get("retained")).get("dailyPlans")).size());
        assertEquals(2, ((List<?>) ((Map<?, ?>) timelineSegment.get("replanned")).get("dailyPlans")).size());
    }

    @Test
    void importingExtendedDailyPlanSynchronizesPathFinishAndTaskWithoutDeletingLockedPlan() {
        LocalDate startDate = LocalDate.now().minusDays(1);
        LocalDate oldEndDate = LocalDate.now();
        LocalDate extendedEndDate = LocalDate.now().plusDays(1);

        StageTask task = task("task-1", "path-1", "计算机网络冲刺");
        task.setProfileId("profile-1");
        task.setPathStartDate(startDate);
        task.setPathEndDate(oldEndDate);
        task.setPlannedDays(2);

        LearningPath path = path("path-1", "profile-1", "计算机网络");
        path.setStartDate(startDate);
        path.setEndDate(oldEndDate);
        path.setPlannedDays(2);

        LearningPathMilestone finish = new LearningPathMilestone();
        finish.setMilestoneId("milestone-finish");
        finish.setPathId("path-1");
        finish.setClientKey("finish");
        finish.setType("finish");
        finish.setTitle("完成复盘");
        finish.setTarget("完成阶段复盘");
        finish.setPlanDate(oldEndDate);
        finish.setSortOrder(2);

        DailyPlan lockedYesterday = plan(
                "day-locked", "path-1", "已发生且必须保留的计划", 30, "todo"
        );
        lockedYesterday.setPlanDate(startDate);
        DailyPlan todayTodo = plan("day-today", "path-1", "旧版今天计划", 30, "todo");
        DailyPlan finalTomorrow = plan(
                "day-tomorrow", "path-1", "延期后的新增计划", 40, "todo"
        );
        finalTomorrow.setPlanDate(extendedEndDate);
        DailyPlan staleFutureTodo = plan(
                "day-stale", "path-1", "应被清理的旧未来待办", 30, "todo"
        );
        staleFutureTodo.setPlanDate(extendedEndDate.plusDays(1));

        DailyPlanFeedback lockedFeedback = new DailyPlanFeedback();
        lockedFeedback.setFeedbackId("feedback-locked");
        lockedFeedback.setDailyPlanId("day-locked");
        lockedFeedback.setUserId("user-1");
        lockedFeedback.setCompletionRate(50);
        lockedFeedback.setUpdateTime(LocalDateTime.now());

        when(stageTaskMapper.selectOne(any())).thenReturn(task);
        when(learningPathMapper.selectById("path-1")).thenReturn(path);
        when(learningPathMapper.selectOne(any())).thenReturn(path);
        when(milestoneMapper.selectList(any())).thenReturn(List.of(finish));
        when(dailyPlanMapper.selectList(any()))
                .thenReturn(List.of(lockedYesterday, todayTodo, staleFutureTodo))
                .thenReturn(List.of(lockedYesterday, todayTodo, staleFutureTodo))
                .thenReturn(List.of(lockedYesterday, todayTodo, finalTomorrow))
                .thenReturn(List.of(lockedYesterday, todayTodo, finalTomorrow));
        when(feedbackMapper.selectList(any())).thenReturn(List.of(lockedFeedback));

        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("pathId", "path-1");
        payload.put("updateMode", true);
        payload.put("is_valid", true);
        payload.put("endDate", extendedEndDate.toString());
        payload.put("dailyPlans", List.of(
                dailyPlanPayloadItem(startDate, "试图覆盖历史的内容"),
                dailyPlanPayloadItem(LocalDate.now(), "新版今天计划"),
                dailyPlanPayloadItem(extendedEndDate, "延期后的新增计划")
        ));

        Map<String, Object> result = learningPathService.importDailyPlanDraft("task-1", payload);

        assertEquals("path-1", result.get("pathId"));
        assertEquals(extendedEndDate, path.getEndDate());
        assertEquals(3, path.getPlannedDays());
        assertEquals(extendedEndDate, finish.getPlanDate());
        assertEquals(extendedEndDate, task.getPathEndDate());
        assertEquals(3, task.getPlannedDays());
        assertEquals("已发生且必须保留的计划", lockedYesterday.getTitle());
        assertEquals("新版今天计划", todayTodo.getTitle());
        verify(learningPathMapper, org.mockito.Mockito.atLeast(2)).updateById(path);
        verify(milestoneMapper).updateById(finish);
        verify(stageTaskMapper).updateById(task);
        verify(dailyPlanMapper, never()).updateById(lockedYesterday);
        verify(dailyPlanMapper, never()).deleteById("day-locked");
        verify(dailyPlanMapper).deleteById("day-stale");
        verify(feedbackMapper).delete(any());
        verify(dailyPlanMapper).insert(any(DailyPlan.class));
    }

    @Test
    void currentPathKeepsCompletedPlansFromEarlierPathVersionVisible() {
        LearningPath oldPath = path("path-old", "profile-1", "计算机网络");
        oldPath.setVersion(1);
        oldPath.setIsCurrent(0);
        oldPath.setStartDate(LocalDate.now().minusDays(2));
        oldPath.setEndDate(LocalDate.now().plusDays(3));
        LearningPath currentPath = path("path-current", "profile-1", "计算机网络");
        currentPath.setVersion(2);
        currentPath.setStartDate(LocalDate.now().plusDays(1));
        currentPath.setEndDate(LocalDate.now().plusDays(3));
        currentPath.setPlannedDays(3);
        currentPath.setRawAgentResult("""
                {"adaptationMetadata":{"basePathId":"path-old"}}
                """);

        DailyPlan completedToday = plan("day-old", "path-old", "已完成的网络层", 45, "done");
        DailyPlan futurePlan = plan("day-new", "path-current", "后续运输层", 50, "todo");
        futurePlan.setPlanDate(LocalDate.now().plusDays(1));
        DailyPlanFeedback feedback = new DailyPlanFeedback();
        feedback.setDailyPlanId("day-old");
        feedback.setUserId("user-1");
        feedback.setCompletionRate(100);
        feedback.setUpdateTime(LocalDateTime.now());

        when(learningPathMapper.selectOne(any())).thenReturn(currentPath);
        when(learningPathMapper.selectById("path-old")).thenReturn(oldPath);
        when(milestoneMapper.selectList(any())).thenReturn(List.of());
        when(dailyPlanMapper.selectList(any()))
                .thenReturn(List.of(futurePlan))
                .thenReturn(List.of(completedToday))
                .thenReturn(List.of(futurePlan));
        when(feedbackMapper.selectList(any())).thenReturn(List.of(feedback));

        Map<String, Object> result = learningPathService.getCurrentPath("profile-1");

        List<?> visiblePlans = (List<?>) result.get("dailyPlans");
        Map<?, ?> todayPlan = (Map<?, ?>) result.get("todayPlan");
        assertEquals(2, visiblePlans.size());
        assertEquals("day-old", todayPlan.get("dailyPlanId"));
        assertEquals(50, result.get("completionProgress"));

        Map<?, ?> retainedPlan = (Map<?, ?>) visiblePlans.get(0);
        Map<?, ?> replannedPlan = (Map<?, ?>) visiblePlans.get(1);
        assertEquals("retained", retainedPlan.get("adjustmentStatus"));
        assertEquals("path-old", retainedPlan.get("originPathId"));
        assertEquals(true, retainedPlan.get("locked"));
        assertEquals("replanned", replannedPlan.get("adjustmentStatus"));
        assertEquals("path-current", replannedPlan.get("originPathId"));

        Map<?, ?> timelineSegment = (Map<?, ?>) result.get("timelineSegment");
        Map<?, ?> retained = (Map<?, ?>) timelineSegment.get("retained");
        Map<?, ?> replanned = (Map<?, ?>) timelineSegment.get("replanned");
        assertEquals(LocalDate.now().plusDays(1).toString(), timelineSegment.get("cutoverDate"));
        assertEquals(List.of("path-old"), retained.get("pathIds"));
        assertEquals("path-current", replanned.get("pathId"));
        assertEquals(1, ((List<?>) retained.get("dailyPlans")).size());
        assertEquals(1, ((List<?>) replanned.get("dailyPlans")).size());
    }

    private PathAgentResultVO validPathResult(LocalDate startDate, int days) {
        PathAgentResultVO result = new PathAgentResultVO();
        result.setIsValid(true);

        PathAgentResultVO.PhaseGoal goal = new PathAgentResultVO.PhaseGoal();
        goal.setCourseName("数据结构");
        goal.setTitle("阶段学习");
        goal.setGoal("完成阶段学习目标");
        goal.setPlannedDays(days);
        result.setPhaseGoal(goal);

        PathAgentResultVO.Milestone start = milestone(
                "start", "start", "学习起点", "明确学习范围", startDate
        );
        PathAgentResultVO.Milestone finish = milestone(
                "finish", "finish", "完成复盘", "完成阶段复盘", startDate.plusDays(days - 1L)
        );

        PathAgentResultVO.LearningPathData path = new PathAgentResultVO.LearningPathData();
        path.setOverview("从基础到综合复盘");
        path.setStartDate(startDate);
        path.setEndDate(startDate.plusDays(days - 1L));
        path.setMilestones(List.of(start, finish));
        path.setDailyPlans(null);
        result.setLearningPath(path);
        return result;
    }

    private LearningPath path(String pathId, String profileId, String courseName) {
        LearningPath path = new LearningPath();
        path.setPathId(pathId);
        path.setProfileId(profileId);
        path.setUserId("user-1");
        path.setCourseName(courseName);
        path.setOverview(courseName + "学习路径");
        path.setIsCurrent(1);
        path.setUpdateTime(LocalDateTime.now());
        return path;
    }

    private StageTask task(String taskId, String pathId, String title) {
        StageTask task = new StageTask();
        task.setTaskId(taskId);
        task.setUserId("user-1");
        task.setPathId(pathId);
        task.setTitle(title);
        task.setStatus("active");
        return task;
    }

    private DailyPlan plan(String planId,
                           String pathId,
                           String title,
                           int estimatedMinutes,
                           String status) {
        DailyPlan plan = new DailyPlan();
        plan.setDailyPlanId(planId);
        plan.setPathId(pathId);
        plan.setPlanDate(LocalDate.now());
        plan.setTitle(title);
        plan.setKnowledgePoint(title);
        plan.setTasks("[]");
        plan.setEstimatedMinutes(estimatedMinutes);
        plan.setStatus(status);
        plan.setSortOrder(0);
        return plan;
    }

    private PathAgentResultVO.DailyPlanItem dailyPlanItem(LocalDate date,
                                                           String title,
                                                           int estimatedMinutes) {
        PathAgentResultVO.DailyPlanItem item = new PathAgentResultVO.DailyPlanItem();
        item.setDate(date);
        item.setTitle(title);
        item.setKnowledgePoint(title);
        item.setTasks(List.of());
        item.setEstimatedMinutes(estimatedMinutes);
        item.setExpectedOutcome("完成当天目标");
        item.setResourceSuggestions(List.of());
        return item;
    }

    private Map<String, Object> dailyPlanPayloadItem(LocalDate date, String title) {
        Map<String, Object> item = new java.util.LinkedHashMap<>();
        item.put("date", date.toString());
        item.put("milestoneKey", "finish");
        item.put("title", title);
        item.put("knowledgePoint", title);
        item.put("tasks", List.of(Map.of(
                "type", "review",
                "title", title,
                "description", "完成当天学习、练习与复盘",
                "estimatedMinutes", 40
        )));
        item.put("expectedOutcome", "完成当天目标");
        item.put("resourceSuggestions", List.of(Map.of(
                "type", "doc",
                "topic", title
        )));
        return item;
    }

    private boolean shouldPreserve(DailyPlan plan, DailyPlanFeedback feedback) {
        return Boolean.TRUE.equals(ReflectionTestUtils.invokeMethod(
                learningPathService,
                "shouldPreserveDailyPlan",
                plan,
                feedback
        ));
    }

    private PathAgentResultVO.Milestone milestone(String key,
                                                   String type,
                                                   String title,
                                                   String target,
                                                   LocalDate date) {
        PathAgentResultVO.Milestone milestone = new PathAgentResultVO.Milestone();
        milestone.setClientKey(key);
        milestone.setType(type);
        milestone.setTitle(title);
        milestone.setTarget(target);
        milestone.setPlanDate(date);
        return milestone;
    }
}
