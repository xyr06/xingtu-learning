package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.agent.planning.ProfilePlanningDetails;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.mapper.LearningPathMapper;
import com.a3.multi_agent_backend.mapper.LearningPathMilestoneMapper;
import com.a3.multi_agent_backend.mapper.LearningProfileMapper;
import com.a3.multi_agent_backend.mapper.LearningProfileVersionMapper;
import com.a3.multi_agent_backend.mapper.StageTaskMapper;
import com.a3.multi_agent_backend.mapper.UserMapper;
import com.a3.multi_agent_backend.mapper.DailyPlanMapper;
import com.a3.multi_agent_backend.mapper.DailyPlanFeedbackMapper;
import com.a3.multi_agent_backend.mapper.ChatArtifactMapper;
import com.a3.multi_agent_backend.mapper.CourseKnowledgeGraphMapper;
import com.a3.multi_agent_backend.model.entity.ChatArtifact;
import com.a3.multi_agent_backend.model.entity.CourseKnowledgeGraph;
import com.a3.multi_agent_backend.model.entity.DailyPlan;
import com.a3.multi_agent_backend.model.entity.DailyPlanFeedback;
import com.a3.multi_agent_backend.model.entity.LearningPath;
import com.a3.multi_agent_backend.model.entity.LearningPathMilestone;
import com.a3.multi_agent_backend.model.entity.LearningProfile;
import com.a3.multi_agent_backend.model.entity.LearningProfileVersion;
import com.a3.multi_agent_backend.model.entity.StageTask;
import com.a3.multi_agent_backend.model.entity.User;
import com.a3.multi_agent_backend.service.StageTaskService;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class StageTaskServiceImpl implements StageTaskService {

    private final StageTaskMapper stageTaskMapper;
    private final LearningProfileMapper learningProfileMapper;
    private final LearningProfileVersionMapper learningProfileVersionMapper;
    private final LearningPathMapper learningPathMapper;
    private final LearningPathMilestoneMapper learningPathMilestoneMapper;
    private final DailyPlanMapper dailyPlanMapper;
    private final DailyPlanFeedbackMapper dailyPlanFeedbackMapper;
    private final ChatArtifactMapper chatArtifactMapper;
    private final CourseKnowledgeGraphMapper courseKnowledgeGraphMapper;
    private final UserMapper userMapper;
    private final ProfilePlanningDetails profilePlanningDetails;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public StageTaskServiceImpl(StageTaskMapper stageTaskMapper,
                                LearningProfileMapper learningProfileMapper,
                                LearningProfileVersionMapper learningProfileVersionMapper,
                                LearningPathMapper learningPathMapper,
                                LearningPathMilestoneMapper learningPathMilestoneMapper,
                                DailyPlanMapper dailyPlanMapper,
                                DailyPlanFeedbackMapper dailyPlanFeedbackMapper,
                                ChatArtifactMapper chatArtifactMapper,
                                CourseKnowledgeGraphMapper courseKnowledgeGraphMapper,
                                UserMapper userMapper, ProfilePlanningDetails profilePlanningDetails) {
        this.stageTaskMapper = stageTaskMapper;
        this.learningProfileMapper = learningProfileMapper;
        this.learningProfileVersionMapper = learningProfileVersionMapper;
        this.learningPathMapper = learningPathMapper;
        this.learningPathMilestoneMapper = learningPathMilestoneMapper;
        this.dailyPlanMapper = dailyPlanMapper;
        this.dailyPlanFeedbackMapper = dailyPlanFeedbackMapper;
        this.chatArtifactMapper = chatArtifactMapper;
        this.courseKnowledgeGraphMapper = courseKnowledgeGraphMapper;
        this.userMapper = userMapper;
        this.profilePlanningDetails = profilePlanningDetails;
    }

    @Override
    public List<Map<String, Object>> listTasks(String purpose) {
        String userId = currentUserId();
        archiveExpiredTasks(userId);
        LambdaQueryWrapper<StageTask> wrapper = new LambdaQueryWrapper<StageTask>()
                .eq(StageTask::getUserId, userId)
                .orderByDesc(StageTask::getStatus)
                .orderByDesc(StageTask::getUpdateTime);

        if (StringUtils.hasText(purpose)) {
            wrapper.eq(StageTask::getStatus, "active");
        }
        if ("path_build".equals(purpose)) {
            wrapper.isNull(StageTask::getPathId);
        } else if ("daily_plan_build".equals(purpose)) {
            wrapper.isNotNull(StageTask::getPathId);
        }

        return stageTaskMapper.selectList(wrapper).stream()
                .map(this::toTaskCard)
                .filter(task -> !"daily_plan_build".equals(purpose)
                        || !Boolean.TRUE.equals(task.get("hasDailyPlan")))
                .toList();
    }

    @Override
    public Map<String, Object> getTaskDetail(String taskId, String profileId) {
        archiveExpiredTasks(currentUserId());
        StageTask task = findOwnedTask(taskId, profileId);
        Map<String, Object> data = toTaskCard(task);
        LearningProfile profile = learningProfileMapper.selectById(task.getProfileId());
        var profileData = toProfileMap(profile);
        if (profile != null) profileData.putAll(profilePlanningDetails.confirmed(task.getUserId(), profile.getProfileId()));
        data.put("profile", profileData);
        return data;
    }

    @Override
    public Map<String, Object> getStudyStats() {
        String userId = currentUserId();
        User user = userMapper.selectById(userId);
        int registrationDays = calculateRegistrationDays(user);
        Map<String, Object> stats = normalizeStudyTimeStats(
                dailyPlanFeedbackMapper.selectUserStudyStats(userId)
        );
        long totalMinutes = ((Number) stats.get("totalActualMinutes")).longValue();
        Integer learningDays = dailyPlanFeedbackMapper.selectUserLearningDays(userId);
        stats.put("registrationDays", registrationDays);
        stats.put("averageActualMinutes", Math.round((double) totalMinutes / registrationDays));
        stats.put("learningDays", learningDays == null ? 0 : learningDays);
        return stats;
    }

    @Override
    @Transactional
    public void selectTask(String taskId) {
        String owner=currentUserId();
        userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getId,owner).last("FOR UPDATE"));
        archiveExpiredTasks(owner);
        StageTask task=findOwnedTask(taskId);
        if(!"active".equals(task.getStatus())) throw new BusinessException(400,"请选择进行中的学习任务");
        LearningProfile profile=learningProfileMapper.selectById(task.getProfileId());
        if(profile==null || !owner.equals(profile.getUserId())) throw new BusinessException(404,"阶段任务画像不存在");
        learningProfileMapper.update(null,new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<LearningProfile>()
                .eq(LearningProfile::getUserId,owner).set(LearningProfile::getIsCurrent,0));
        profile.setIsCurrent(1);
        learningProfileMapper.updateById(profile);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteTask(String taskId) {
        StageTask task = findOwnedTask(taskId);
        String userId = task.getUserId();
        List<LearningPath> paths = learningPathMapper.selectList(
                new LambdaQueryWrapper<LearningPath>()
                        .eq(LearningPath::getProfileId, task.getProfileId())
                        .eq(LearningPath::getUserId, userId)
        );
        List<String> pathIds = paths.stream().map(LearningPath::getPathId).toList();

        if (!pathIds.isEmpty()) {
            List<DailyPlan> dailyPlans = dailyPlanMapper.selectList(
                    new LambdaQueryWrapper<DailyPlan>().in(DailyPlan::getPathId, pathIds)
            );
            List<String> dailyPlanIds = dailyPlans.stream().map(DailyPlan::getDailyPlanId).toList();
            if (!dailyPlanIds.isEmpty()) {
                dailyPlanFeedbackMapper.delete(
                        new LambdaQueryWrapper<DailyPlanFeedback>()
                                .in(DailyPlanFeedback::getDailyPlanId, dailyPlanIds)
                );
            }
            dailyPlanMapper.delete(
                    new LambdaQueryWrapper<DailyPlan>().in(DailyPlan::getPathId, pathIds)
            );
            learningPathMilestoneMapper.delete(
                    new LambdaQueryWrapper<LearningPathMilestone>()
                            .in(LearningPathMilestone::getPathId, pathIds)
            );
            learningPathMapper.delete(
                    new LambdaQueryWrapper<LearningPath>()
                            .in(LearningPath::getPathId, pathIds)
                            .eq(LearningPath::getUserId, userId)
            );
        }

        LambdaQueryWrapper<ChatArtifact> artifactWrapper = new LambdaQueryWrapper<ChatArtifact>()
                .eq(ChatArtifact::getUserId, userId)
                .and(wrapper -> {
                    wrapper.eq(ChatArtifact::getTargetTaskId, taskId)
                            .or()
                            .eq(ChatArtifact::getImportedEntityId, task.getProfileId());
                    if (!pathIds.isEmpty()) {
                        wrapper.or().in(ChatArtifact::getImportedEntityId, pathIds);
                    }
                });
        chatArtifactMapper.delete(artifactWrapper);
        learningProfileVersionMapper.delete(
                new LambdaQueryWrapper<LearningProfileVersion>()
                        .eq(LearningProfileVersion::getTaskId, taskId)
                        .eq(LearningProfileVersion::getUserId, userId)
        );
        stageTaskMapper.deleteById(taskId);
        learningProfileMapper.deleteAgentPlanSettings(task.getProfileId());
        learningProfileMapper.deleteById(task.getProfileId());
    }

    private Map<String, Object> toTaskCard(StageTask task) {
        LearningProfile profile = learningProfileMapper.selectById(task.getProfileId());
        LearningPath path = null;
        if (StringUtils.hasText(task.getPathId())) {
            path = learningPathMapper.selectById(task.getPathId());
        }
        String courseName = profile != null && StringUtils.hasText(profile.getCourseName())
                ? profile.getCourseName()
                : (StringUtils.hasText(task.getCourseName()) ? task.getCourseName() : task.getTitle());
        courseName = normalizeTaskCourseName(task, profile, courseName);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("taskId", task.getTaskId());
        data.put("title", courseName);
        data.put("courseName", courseName);
        data.put("profileId", task.getProfileId());
        data.put("pathId", task.getPathId());
        data.put("pathStartDate", task.getPathStartDate());
        data.put("pathEndDate", task.getPathEndDate());
        data.put("plannedDays", task.getPlannedDays());
        data.put("status", task.getStatus());
        data.put("selected", "active".equals(task.getStatus()) && profile!=null && Integer.valueOf(1).equals(profile.getIsCurrent()));
        data.put("foundationLevel", profile == null ? "" : profile.getFoundationLevel());
        data.put("learningGoal", profile == null ? "" : profile.getLearningGoal());
        data.put("availableTime", profile == null ? "" : profile.getAvailableTime());
        data.put("hasPath", path != null);
        Long dailyPlanCount = path == null ? 0L : dailyPlanMapper.selectCount(
                new LambdaQueryWrapper<DailyPlan>().eq(DailyPlan::getPathId, path.getPathId())
        );
        data.put("hasDailyPlan", dailyPlanCount != null && dailyPlanCount > 0);
        Map<String, Object> timeStats = path == null
                ? emptyStudyTimeStats()
                : normalizeStudyTimeStats(
                        dailyPlanFeedbackMapper.selectPathStudyStats(task.getUserId(), path.getPathId())
                );
        data.put("totalActualMinutes", timeStats.get("totalActualMinutes"));
        data.put("recordedDays", timeStats.get("recordedDays"));
        data.put("pathStatus", path == null ? "empty" : path.getStatus());
        data.put("createTime", task.getCreateTime());
        data.put("updateTime", task.getUpdateTime());
        return data;
    }

    private String normalizeTaskCourseName(StageTask task, LearningProfile profile, String courseName) {
        if (!isOperationCommand(courseName)) {
            return courseName;
        }
        String fallbackCourseName = findSingleAvailableCourseName();
        if (!StringUtils.hasText(fallbackCourseName)) {
            return courseName;
        }
        LocalDateTime now = LocalDateTime.now();
        if (profile != null && !fallbackCourseName.equals(profile.getCourseName())) {
            profile.setCourseName(fallbackCourseName);
            profile.setUpdateTime(now);
            learningProfileMapper.updateById(profile);
        }
        if (task != null && !fallbackCourseName.equals(task.getCourseName())) {
            task.setCourseName(fallbackCourseName);
            task.setTitle(fallbackCourseName);
            task.setUpdateTime(now);
            stageTaskMapper.updateById(task);
        }
        return fallbackCourseName;
    }

    private String findSingleAvailableCourseName() {
        List<CourseKnowledgeGraph> graphs = courseKnowledgeGraphMapper.selectList(
                new LambdaQueryWrapper<CourseKnowledgeGraph>()
                        .isNotNull(CourseKnowledgeGraph::getGraphJson)
                        .ne(CourseKnowledgeGraph::getGraphJson, "")
                        .orderByDesc(CourseKnowledgeGraph::getIsCurrent)
                        .orderByDesc(CourseKnowledgeGraph::getUpdatedAt)
                        .last("LIMIT 2")
        );
        if (graphs == null || graphs.size() != 1 || !StringUtils.hasText(graphs.get(0).getCourseName())) {
            return "";
        }
        return graphs.get(0).getCourseName().trim();
    }

    private boolean isOperationCommand(String courseName) {
        if (!StringUtils.hasText(courseName)) {
            return false;
        }
        String value = courseName.trim();
        return "构建画像".equals(value)
                || "更新画像".equals(value)
                || "构建学习路径".equals(value)
                || value.startsWith("构建学习路径：")
                || "更新路径".equals(value)
                || "构建每日计划".equals(value);
    }

    private Map<String, Object> normalizeStudyTimeStats(Map<String, Object> rawStats) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("totalActualMinutes", numberValue(rawStats, "totalActualMinutes").longValue());
        data.put("recordedDays", numberValue(rawStats, "recordedDays").intValue());
        data.put("averageActualMinutes", numberValue(rawStats, "averageActualMinutes").intValue());
        return data;
    }

    private Number numberValue(Map<String, Object> values, String key) {
        if (values == null) {
            return 0;
        }
        Object value = values.get(key);
        if (value instanceof Number number) {
            return number;
        }
        if (value == null) {
            return 0;
        }
        try {
            return Double.parseDouble(value.toString());
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private int calculateRegistrationDays(User user) {
        if (user == null || user.getCreateTime() == null) {
            return 1;
        }
        LocalDate registrationDate = user.getCreateTime().toLocalDate();
        LocalDate today = LocalDate.now();
        if (registrationDate.isAfter(today)) {
            return 1;
        }
        return (int) ChronoUnit.DAYS.between(registrationDate, today) + 1;
    }

    private Map<String, Object> emptyStudyTimeStats() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("totalActualMinutes", 0);
        data.put("recordedDays", 0);
        data.put("averageActualMinutes", 0);
        return data;
    }

    private Map<String, Object> toProfileMap(LearningProfile profile) {
        if (profile == null) {
            return null;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("profileId", profile.getProfileId());
        data.put("courseName", profile.getCourseName());
        data.put("learningGoal", profile.getLearningGoal());
        data.put("foundationLevel", profile.getFoundationLevel());
        data.put("learningHistory", profile.getLearningHistory());
        data.put("weakPoints", parseList(profile.getWeakPoints()));
        data.put("cognitiveStyle", profile.getCognitiveStyle());
        data.put("errorPreference", parseList(profile.getErrorPreference()));
        data.put("resourcePreference", parseList(profile.getResourcePreference()));
        data.put("availableTime", profile.getAvailableTime());
        return data;
    }

    private void archiveExpiredTasks(String userId) {
        List<StageTask> expiredTasks = stageTaskMapper.selectList(
                new LambdaQueryWrapper<StageTask>()
                        .eq(StageTask::getUserId, userId)
                        .eq(StageTask::getStatus, "active")
                        .isNotNull(StageTask::getPathEndDate)
                        .lt(StageTask::getPathEndDate, LocalDate.now())
        );
        if (expiredTasks == null || expiredTasks.isEmpty()) {
            return;
        }

        LocalDateTime now = LocalDateTime.now();
        for (StageTask task : expiredTasks) {
            task.setStatus("completed");
            task.setUpdateTime(now);
            stageTaskMapper.updateById(task);

            LearningProfile profile = learningProfileMapper.selectById(task.getProfileId());
            if (profile != null && Integer.valueOf(1).equals(profile.getIsCurrent())) {
                profile.setIsCurrent(0);
                profile.setUpdateTime(now);
                learningProfileMapper.updateById(profile);
            }
        }
    }

    private List<String> parseList(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private StageTask findOwnedTask(String taskId) {
        return findOwnedTask(taskId, null);
    }

    private StageTask findOwnedTask(String taskId, String profileId) {
        if (!StringUtils.hasText(taskId) && !StringUtils.hasText(profileId)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "任务 ID 或画像 ID 不能为空");
        }

        LambdaQueryWrapper<StageTask> wrapper = new LambdaQueryWrapper<StageTask>()
                .eq(StageTask::getUserId, currentUserId());
        if (StringUtils.hasText(taskId)) {
            wrapper.eq(StageTask::getTaskId, taskId);
        } else {
            wrapper.eq(StageTask::getProfileId, profileId);
        }

        StageTask task = stageTaskMapper.selectOne(wrapper.last("LIMIT 1"));
        if (task == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "阶段任务不存在");
        }
        return task;
    }

    private String currentUserId() {
        Map<String, Object> user = ThreadLocalUtil.get();
        if (user == null || user.get("id") == null) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "用户未登录");
        }
        return user.get("id").toString();
    }
}
