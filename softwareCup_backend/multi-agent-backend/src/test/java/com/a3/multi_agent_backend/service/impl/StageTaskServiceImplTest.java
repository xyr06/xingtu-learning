package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.mapper.ChatArtifactMapper;
import com.a3.multi_agent_backend.mapper.CourseKnowledgeGraphMapper;
import com.a3.multi_agent_backend.mapper.DailyPlanFeedbackMapper;
import com.a3.multi_agent_backend.mapper.DailyPlanMapper;
import com.a3.multi_agent_backend.mapper.LearningPathMapper;
import com.a3.multi_agent_backend.mapper.LearningPathMilestoneMapper;
import com.a3.multi_agent_backend.mapper.LearningProfileMapper;
import com.a3.multi_agent_backend.mapper.LearningProfileVersionMapper;
import com.a3.multi_agent_backend.mapper.StageTaskMapper;
import com.a3.multi_agent_backend.mapper.UserMapper;
import com.a3.multi_agent_backend.model.entity.DailyPlan;
import com.a3.multi_agent_backend.model.entity.LearningPath;
import com.a3.multi_agent_backend.model.entity.LearningProfile;
import com.a3.multi_agent_backend.model.entity.StageTask;
import com.a3.multi_agent_backend.model.entity.User;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StageTaskServiceImplTest {

    @Mock
    private StageTaskMapper stageTaskMapper;
    @Mock
    private LearningProfileMapper learningProfileMapper;
    @Mock
    private LearningProfileVersionMapper learningProfileVersionMapper;
    @Mock
    private LearningPathMapper learningPathMapper;
    @Mock
    private LearningPathMilestoneMapper learningPathMilestoneMapper;
    @Mock
    private DailyPlanMapper dailyPlanMapper;
    @Mock
    private DailyPlanFeedbackMapper dailyPlanFeedbackMapper;
    @Mock
    private ChatArtifactMapper chatArtifactMapper;
    @Mock
    private CourseKnowledgeGraphMapper courseKnowledgeGraphMapper;
    @Mock
    private UserMapper userMapper;

    @Mock
    private com.a3.multi_agent_backend.agent.planning.ProfilePlanningDetails profilePlanningDetails;

    private StageTaskServiceImpl stageTaskService;

    @BeforeEach
    void setUp() {
        stageTaskService = new StageTaskServiceImpl(
                stageTaskMapper,
                learningProfileMapper,
                learningProfileVersionMapper,
                learningPathMapper,
                learningPathMilestoneMapper,
                dailyPlanMapper,
                dailyPlanFeedbackMapper,
                chatArtifactMapper,
                courseKnowledgeGraphMapper,
                userMapper, profilePlanningDetails
        );
        ThreadLocalUtil.set(Map.of("id", "user-1"));
    }

    @AfterEach
    void tearDown() {
        ThreadLocalUtil.remove();
    }

    @Test
    void deletesTaskProfileAllPathDataAndArtifacts() {
        StageTask task = new StageTask();
        task.setTaskId("task-1");
        task.setUserId("user-1");
        task.setProfileId("profile-1");
        when(stageTaskMapper.selectOne(any())).thenReturn(task);

        LearningPath path = new LearningPath();
        path.setPathId("path-1");
        when(learningPathMapper.selectList(any())).thenReturn(List.of(path));

        DailyPlan dailyPlan = new DailyPlan();
        dailyPlan.setDailyPlanId("daily-1");
        when(dailyPlanMapper.selectList(any())).thenReturn(List.of(dailyPlan));

        stageTaskService.deleteTask("task-1");

        verify(dailyPlanFeedbackMapper).delete(any());
        verify(dailyPlanMapper).delete(any());
        verify(learningPathMilestoneMapper).delete(any());
        verify(learningPathMapper).delete(any());
        verify(chatArtifactMapper).delete(any());
        verify(learningProfileVersionMapper).delete(any());
        verify(stageTaskMapper).deleteById("task-1");
        verify(learningProfileMapper).deleteById("profile-1");
    }

    @Test
    void loadsTaskDetailByProfileIdForHistoryNavigation() {
        StageTask task = new StageTask();
        task.setTaskId("task-1");
        task.setUserId("user-1");
        task.setProfileId("profile-1");
        task.setCourseName("计算机网络");
        task.setStatus("archived");
        when(stageTaskMapper.selectOne(any())).thenReturn(task);

        LearningProfile profile = new LearningProfile();
        profile.setProfileId("profile-1");
        profile.setCourseName("计算机网络");
        when(learningProfileMapper.selectById("profile-1")).thenReturn(profile);

        Map<String, Object> detail = stageTaskService.getTaskDetail(null, "profile-1");

        assertEquals("task-1", detail.get("taskId"));
        assertEquals("profile-1", detail.get("profileId"));
        assertEquals("archived", detail.get("status"));
    }

    @Test
    void taskCardUsesProfileCourseNameInsteadOfLegacyOperationTitle() {
        StageTask task = new StageTask();
        task.setTaskId("task-1");
        task.setUserId("user-1");
        task.setProfileId("profile-1");
        task.setTitle("构建画像");
        task.setCourseName("构建画像");
        task.setStatus("active");
        when(stageTaskMapper.selectList(any())).thenReturn(List.of(task));

        LearningProfile profile = new LearningProfile();
        profile.setProfileId("profile-1");
        profile.setCourseName("计算机网络");
        when(learningProfileMapper.selectById("profile-1")).thenReturn(profile);

        List<Map<String, Object>> tasks = stageTaskService.listTasks("active");

        assertEquals("计算机网络", tasks.get(0).get("title"));
        assertEquals("计算机网络", tasks.get(0).get("courseName"));
    }

    @Test
    void dailyPlanBuildOnlyReturnsTasksWithoutExistingPlans() {
        StageTask available = new StageTask();
        available.setTaskId("task-1");
        available.setUserId("user-1");
        available.setProfileId("profile-1");
        available.setPathId("path-1");
        available.setStatus("active");

        StageTask generated = new StageTask();
        generated.setTaskId("task-2");
        generated.setUserId("user-1");
        generated.setProfileId("profile-2");
        generated.setPathId("path-2");
        generated.setStatus("active");
        when(stageTaskMapper.selectList(any())).thenReturn(List.of(available, generated));

        LearningPath firstPath = new LearningPath();
        firstPath.setPathId("path-1");
        LearningPath secondPath = new LearningPath();
        secondPath.setPathId("path-2");
        when(learningPathMapper.selectById("path-1")).thenReturn(firstPath);
        when(learningPathMapper.selectById("path-2")).thenReturn(secondPath);
        when(dailyPlanMapper.selectCount(any())).thenReturn(0L, 2L);

        List<Map<String, Object>> tasks = stageTaskService.listTasks("daily_plan_build");

        assertEquals(1, tasks.size());
        assertEquals("task-1", tasks.get(0).get("taskId"));
        assertEquals(false, tasks.get(0).get("hasDailyPlan"));
    }

    @Test
    void calculatesActualAverageAndTaskTotalFromFeedback() {
        User user = new User();
        user.setCreateTime(LocalDateTime.now().minusDays(2));
        when(userMapper.selectById("user-1")).thenReturn(user);
        when(dailyPlanFeedbackMapper.selectUserStudyStats("user-1"))
                .thenReturn(Map.of(
                        "totalActualMinutes", 120,
                        "recordedDays", 2,
                        "averageActualMinutes", 60
                ));
        when(dailyPlanFeedbackMapper.selectUserLearningDays("user-1")).thenReturn(3);

        Map<String, Object> stats = stageTaskService.getStudyStats();

        assertEquals(120L, stats.get("totalActualMinutes"));
        assertEquals(2, stats.get("recordedDays"));
        assertEquals(3, stats.get("registrationDays"));
        assertEquals(40L, stats.get("averageActualMinutes"));
        assertEquals(3, stats.get("learningDays"));
    }
}
