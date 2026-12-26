package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.service.DailyPlanProtection;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.mapper.CourseKnowledgeGraphMapper;
import com.a3.multi_agent_backend.mapper.DailyPlanFeedbackMapper;
import com.a3.multi_agent_backend.mapper.DailyPlanMapper;
import com.a3.multi_agent_backend.mapper.LearningProfileMapper;
import com.a3.multi_agent_backend.mapper.LearningPathMapper;
import com.a3.multi_agent_backend.mapper.LearningPathMilestoneMapper;
import com.a3.multi_agent_backend.mapper.StageTaskMapper;
import com.a3.multi_agent_backend.mapper.MistakeRecordMapper;
import com.a3.multi_agent_backend.mapper.StudyNoteMapper;
import com.a3.multi_agent_backend.model.dto.DailyPlanFeedbackDTO;
import com.a3.multi_agent_backend.model.dto.LearningAssessmentDTO;
import com.a3.multi_agent_backend.model.dto.PathGenerateDTO;
import com.a3.multi_agent_backend.model.entity.CourseKnowledgeGraph;
import com.a3.multi_agent_backend.model.entity.DailyPlan;
import com.a3.multi_agent_backend.model.entity.DailyPlanFeedback;
import com.a3.multi_agent_backend.model.entity.LearningProfile;
import com.a3.multi_agent_backend.model.entity.LearningPath;
import com.a3.multi_agent_backend.model.entity.LearningPathMilestone;
import com.a3.multi_agent_backend.model.entity.MistakeRecord;
import com.a3.multi_agent_backend.model.entity.StageTask;
import com.a3.multi_agent_backend.model.entity.StudyNote;
import com.a3.multi_agent_backend.model.vo.DailyPlanAgentResultVO;
import com.a3.multi_agent_backend.model.vo.PathAgentCallResultVO;
import com.a3.multi_agent_backend.model.vo.PathAgentResultVO;
import com.a3.multi_agent_backend.service.LearningPathService;
import com.a3.multi_agent_backend.service.agent.DailyPlanAgentClient;
import com.a3.multi_agent_backend.service.agent.LearningAssessmentAgentClient;
import com.a3.multi_agent_backend.service.agent.LearningPathAgentClient;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class LearningPathServiceImpl implements LearningPathService {

    private static final Logger log = LoggerFactory.getLogger(LearningPathServiceImpl.class);
    private static final int DEFAULT_PLANNED_DAYS = 14;
    private static final int MAX_PLANNED_DAYS = 90;
    private static final int MIN_TASKS_PER_DAY = 2;
    private static final int MAX_TASKS_PER_DAY = 4;
    private static final List<String> DAILY_FOCUS_LABELS = List.of(
            "概念框架", "关键机制", "方法辨析", "专项训练",
            "综合应用", "错因复盘", "迁移实践", "阶段总结"
    );
    private static final Set<String> TASK_TYPES = Set.of(
            "lecture", "review", "exercise", "code", "reading", "reflection", "project"
    );
    private static final Set<String> RESOURCE_TYPES = Set.of(
            "doc", "question", "case", "mindmap", "video", "codeCase"
    );
    private static final Set<String> MILESTONE_TYPES = Set.of("start", "milestone", "finish");

    @Autowired
    private LearningPathMapper learningPathMapper;

    @Autowired
    private LearningPathMilestoneMapper milestoneMapper;

    @Autowired
    private DailyPlanMapper dailyPlanMapper;

    @Autowired
    private DailyPlanFeedbackMapper feedbackMapper;

    @Autowired
    private StudyNoteMapper studyNoteMapper;

    @Autowired
    private MistakeRecordMapper mistakeRecordMapper;

    @Autowired
    private LearningProfileMapper learningProfileMapper;

    @Autowired
    private CourseKnowledgeGraphMapper courseKnowledgeGraphMapper;
    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate agentJdbc;

    @Autowired
    private LearningPathAgentClient learningPathAgentClient;

    @Autowired
    private DailyPlanAgentClient dailyPlanAgentClient;

    @Autowired
    private LearningAssessmentAgentClient learningAssessmentAgentClient;

    @Autowired
    private StageTaskMapper stageTaskMapper;

    private final ObjectMapper objectMapper = new ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    public void ensureDailyPlanFeedbackSchema() {
        try {
            Integer columnCount = feedbackMapper.countCompletedTaskIndexesColumn();
            if (columnCount == null || columnCount == 0) {
                feedbackMapper.addCompletedTaskIndexesColumn();
            }
        } catch (Exception e) {
            log.warn(
                    "Daily plan feedback schema check skipped during startup; normal requests will retry database access. reason={}",
                    e.getMessage()
            );
        }
    }

    @Override
    @Transactional
    public Map<String, Object> generatePath(PathGenerateDTO pathGenerateDTO) {
        String userId = getCurrentUserId();
        PathGenerateDTO request = pathGenerateDTO == null ? new PathGenerateDTO() : pathGenerateDTO;

        LearningProfile profile = findProfileForGenerate(userId, request.getProfileId());
        String courseName = resolveCourseName(request.getCourseName(), profile.getCourseName());
        LocalDate startDate = request.getStartDate() == null ? LocalDate.now() : request.getStartDate();
        int plannedDays = request.getPlannedDays() == null ? DEFAULT_PLANNED_DAYS : request.getPlannedDays();

        CourseKnowledgeGraph graph = findCurrentCourseKnowledge(courseName);
        courseName = resolveCourseNameFromGraph(courseName, graph);
        Map<String, Object> courseKnowledge = parseCourseKnowledge(graph.getGraphJson());
        String courseVersion = StringUtils.hasText(graph.getCourseVersion()) ? graph.getCourseVersion() : "v1";

        String requestId = generateRequestId();
        Map<String, Object> agentInput = buildPathAgentInput(
                requestId,
                courseName,
                startDate,
                plannedDays,
                profile,
                courseKnowledge
        );

        PathAgentCallResultVO callResult = learningPathAgentClient.generatePath(requestId, agentInput);
        PathAgentResultVO result = callResult.getResult();
        validatePathAgentResult(result, startDate, plannedDays);

        updateProfileCourseName(profile, courseName);
        saveGeneratedPath(userId, profile.getProfileId(), courseName, result, callResult.getOutputJson());
        return getCurrentPath(profile.getProfileId());
    }

    @Override
    public Map<String, Object> generatePathDraft(String taskId, String userRequest) {
        String userId = getCurrentUserId();
        StageTask task = findOwnedTask(taskId, userId);
        requireActiveTask(task);
        LearningProfile profile = learningProfileMapper.selectById(task.getProfileId());
        if (profile == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "阶段任务画像不存在");
        }

        LearningPath currentPath = StringUtils.hasText(task.getPathId())
                ? learningPathMapper.selectById(task.getPathId())
                : null;
        LocalDate startDate = task.getPathStartDate() != null
                ? task.getPathStartDate()
                : currentPath == null ? LocalDate.now() : currentPath.getStartDate();
        int plannedDays = task.getPlannedDays() != null
                ? task.getPlannedDays()
                : currentPath == null || currentPath.getPlannedDays() == null
                        ? DEFAULT_PLANNED_DAYS
                        : currentPath.getPlannedDays();
        return generatePathDraft(task, profile, userRequest, startDate, plannedDays);
    }

    @Override
    public Map<String, Object> generateAdaptivePathDraft(String taskId, String userRequest) {
        String userId = getCurrentUserId();
        StageTask task = findOwnedTask(taskId, userId);
        requireActiveTask(task);
        LearningProfile profile = learningProfileMapper.selectById(task.getProfileId());
        if (profile == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "阶段任务画像不存在");
        }
        LearningPath currentPath = StringUtils.hasText(task.getPathId())
                ? learningPathMapper.selectById(task.getPathId())
                : null;
        if (currentPath == null || !userId.equals(currentPath.getUserId())) {
            return generatePathDraft(taskId, userRequest);
        }

        if (currentPath.getStartDate() == null || currentPath.getEndDate() == null) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "当前学习路径日期不完整，请重新生成路径");
        }
        LocalDate adjustmentStart = LocalDate.now().isBefore(currentPath.getStartDate())
                ? currentPath.getStartDate()
                : LocalDate.now();
        List<DailyPlan> currentPlans = dailyPlanMapper.selectList(
                new LambdaQueryWrapper<DailyPlan>()
                        .eq(DailyPlan::getPathId, currentPath.getPathId())
                        .orderByAsc(DailyPlan::getPlanDate)
        );
        Map<String, DailyPlanFeedback> currentFeedback = findLatestFeedbackMap(currentPlans, userId);
        LocalDate boundaryCandidate = adjustmentStart;
        LocalDate latestLockedDate = currentPlans.stream()
                .filter(plan -> shouldPreserveDailyPlan(
                        plan, currentFeedback.get(plan.getDailyPlanId())
                ))
                .map(DailyPlan::getPlanDate)
                .filter(java.util.Objects::nonNull)
                .filter(date -> !date.isBefore(boundaryCandidate))
                .max(LocalDate::compareTo)
                .orElse(null);
        if (latestLockedDate != null) {
            adjustmentStart = latestLockedDate.plusDays(1);
        }
        if (adjustmentStart.isAfter(currentPath.getEndDate())) {
            throw new BusinessException(
                    ErrorCode.OPERATION_ERROR.getCode(),
                    "当前路径已无可调整的未来日期，建议完成本阶段后创建新的阶段任务"
            );
        }

        int remainingDays = calculateInclusiveDays(adjustmentStart, currentPath.getEndDate());
        String adaptiveRequest = nullToEmpty(userRequest)
                + " 当前路径摘要：" + nullToEmpty(currentPath.getOverview())
                + "。请只规划 " + adjustmentStart + " 至 " + currentPath.getEndDate()
                + " 的剩余学习内容，已完成记录由系统保留。";
        Map<String, Object> adaptationContext = buildPathAdaptationContext(
                currentPath, userId, adjustmentStart
        );
        Map<String, Object> draft = generatePathDraft(
                task, profile, adaptiveRequest, adjustmentStart, remainingDays, adaptationContext
        );
        draft.put("adaptiveUpdate", true);
        draft.put("basePathId", currentPath.getPathId());
        draft.put("basePathUpdatedAt", toRevision(currentPath.getUpdateTime()));
        draft.put("basePlanRevision", calculateDailyPlanRevision(currentPlans, currentFeedback));
        List<LearningPath> currentLineage = resolvePathLineage(userId, currentPath);
        List<DailyPlan> visiblePlansBeforeBoundary = buildVisibleLifecyclePlans(
                userId, currentLineage, adjustmentStart
        );
        draft.put("baseLifecyclePlanRevision", calculateDailyPlanRevision(
                visiblePlansBeforeBoundary,
                findLatestFeedbackMap(visiblePlansBeforeBoundary, userId)
        ));
        draft.put("baseProfileId", profile.getProfileId());
        draft.put("baseProfileUpdatedAt", toRevision(profile.getUpdateTime()));
        draft.put("changeBoundaryDate", toDateString(adjustmentStart));
        draft.put("originalStartDate", toDateString(
                task.getPathStartDate() == null ? currentPath.getStartDate() : task.getPathStartDate()
        ));
        attachAdaptivePathDraftTimeline(draft, currentPath, adjustmentStart, userId);
        return draft;
    }

    private Map<String, Object> buildPathAdaptationContext(LearningPath currentPath,
                                                           String userId,
                                                           LocalDate cutoverDate) {
        List<LearningPath> lineage = resolvePathLineage(userId, currentPath);
        List<LearningPathMilestone> milestones = buildVisibleLifecycleMilestones(lineage, cutoverDate);
        List<DailyPlan> plans = buildVisibleLifecyclePlans(userId, lineage, cutoverDate);
        Map<String, DailyPlanFeedback> feedbackByPlanId = findLatestFeedbackMap(plans, userId);
        List<Map<String, Object>> lockedPlans = plans.stream()
                .map(plan -> {
                    DailyPlanFeedback feedback = feedbackByPlanId.get(plan.getDailyPlanId());
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("date", toDateString(plan.getPlanDate()));
                    item.put("status", plan.getStatus());
                    item.put("title", plan.getTitle());
                    item.put("knowledgePoint", plan.getKnowledgePoint());
                    item.put("completionRate", resolveCompletionRate(plan, feedback));
                    return item;
                })
                .toList();
        List<String> learnedKnowledgePoints = plans.stream()
                .map(DailyPlan::getKnowledgePoint)
                .filter(StringUtils::hasText)
                .distinct()
                .toList();

        Map<String, Object> context = new LinkedHashMap<>();
        context.put("basePathId", currentPath.getPathId());
        context.put("basePathVersion", currentPath.getVersion());
        context.put("overview", nullToEmpty(currentPath.getOverview()));
        context.put("milestones", milestones.stream().map(milestone -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("date", toDateString(milestone.getPlanDate()));
            item.put("title", milestone.getTitle());
            item.put("target", milestone.getTarget());
            return item;
        }).toList());
        context.put("lockedDailyPlans", lockedPlans);
        context.put("learnedKnowledgePoints", learnedKnowledgePoints);
        context.put("preservationRules", List.of(
                "不得重复安排 lockedDailyPlans 中已经完成或正在进行的知识点",
                "只规划 changeBoundaryDate 当天及之后的日期",
                "保留已有学习反馈、笔记和错题记录"
        ));
        context.put("changeBoundaryDate", toDateString(cutoverDate));
        return context;
    }

    private void attachAdaptivePathDraftTimeline(Map<String, Object> draft,
                                                 LearningPath basePath,
                                                 LocalDate cutoverDate,
                                                 String userId) {
        List<LearningPath> lineage = resolvePathLineage(userId, basePath);
        List<LearningPathMilestone> retainedMilestoneEntities =
                buildVisibleLifecycleMilestones(lineage, cutoverDate);
        List<DailyPlan> retainedPlanEntities =
                buildVisibleLifecyclePlans(userId, lineage, cutoverDate);
        Map<String, DailyPlanFeedback> feedbackByPlanId =
                findLatestFeedbackMap(retainedPlanEntities, userId);

        List<Map<String, Object>> retainedMilestones = retainedMilestoneEntities.stream()
                .map(item -> toTimelineMilestoneMap(item, "retained"))
                .toList();
        List<Map<String, Object>> retainedPlans = retainedPlanEntities.stream()
                .map(item -> {
                    Map<String, Object> data = toDailyPlanMap(
                            item, feedbackByPlanId.get(item.getDailyPlanId())
                    );
                    data.put("segmentType", "retained");
                    data.put("adjustmentStatus", "retained");
                    data.put("originPathId", item.getPathId());
                    data.put("locked", true);
                    return data;
                })
                .toList();

        Map<String, Object> learningPath = mapValue(draft.get("learningPath"));
        List<Map<String, Object>> replannedMilestones = tagDraftItems(
                learningPath.get("milestones"), false
        );
        List<Map<String, Object>> replannedPlans = tagDraftItems(
                learningPath.get("dailyPlans"), true
        );

        List<Map<String, Object>> displayMilestones = new ArrayList<>(retainedMilestones);
        displayMilestones.addAll(replannedMilestones);
        List<Map<String, Object>> displayPlans = new ArrayList<>(retainedPlans);
        displayPlans.addAll(replannedPlans);

        List<String> retainedPathIds = lineage.stream().map(LearningPath::getPathId).toList();
        LocalDate lifecycleStart = lineage.isEmpty() ? basePath.getStartDate() : lineage.get(0).getStartDate();
        Map<String, Object> retained = new LinkedHashMap<>();
        retained.put("pathIds", retainedPathIds);
        retained.put("startDate", toDateString(lifecycleStart));
        retained.put("endDate", toDateString(cutoverDate.minusDays(1)));
        retained.put("milestones", retainedMilestones);
        retained.put("dailyPlans", retainedPlans);

        Map<String, Object> replanned = new LinkedHashMap<>();
        replanned.put("pathId", null);
        replanned.put("startDate", String.valueOf(learningPath.getOrDefault(
                "startDate", toDateString(cutoverDate)
        )));
        replanned.put("endDate", String.valueOf(learningPath.getOrDefault(
                "endDate", toDateString(basePath.getEndDate())
        )));
        replanned.put("milestones", replannedMilestones);
        replanned.put("dailyPlans", replannedPlans);

        Map<String, Object> timelineSegment = new LinkedHashMap<>();
        timelineSegment.put("cutoverDate", toDateString(cutoverDate));
        timelineSegment.put("retained", retained);
        timelineSegment.put("replanned", replanned);

        List<Map<String, Object>> timelineSegments = List.of(
                flattenTimelineSegment("retained", "已保留的历史学习", retained),
                flattenTimelineSegment("replanned", "画像更新后的新规划", replanned)
        );
        draft.put("displayMilestones", displayMilestones);
        draft.put("displayDailyPlans", displayPlans);
        draft.put("displayTimeline", timelineSegment);
        draft.put("timelineSegment", timelineSegment);
        draft.put("timelineSegments", timelineSegments);
    }

    private List<Map<String, Object>> tagDraftItems(Object value, boolean dailyPlan) {
        if (!(value instanceof Collection<?> collection)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : collection) {
            Map<String, Object> tagged = mapValue(item);
            if (tagged.isEmpty()) {
                continue;
            }
            tagged.put("segmentType", "replanned");
            tagged.put("adjustmentStatus", "replanned");
            tagged.put("originPathId", null);
            if (dailyPlan) {
                tagged.put("locked", false);
            }
            result.add(tagged);
        }
        return result;
    }

    @Override
    public Map<String, Object> generatePathDraftWithDates(
            String taskId,
            LocalDate startDate,
            LocalDate endDate
    ) {
        String userId = getCurrentUserId();
        StageTask task = findOwnedTask(taskId, userId);
        requireActiveTask(task);
        LearningProfile profile = learningProfileMapper.selectById(task.getProfileId());
        if (profile == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "阶段任务画像不存在");
        }

        if (startDate == null || endDate == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请选择开始日期和结束日期");
        }
        if (startDate.isBefore(LocalDate.now())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "开始日期不能早于今天");
        }
        long plannedDays = ChronoUnit.DAYS.between(startDate, endDate) + 1;
        if (plannedDays <= 0 || plannedDays > MAX_PLANNED_DAYS) {
            throw new BusinessException(
                    ErrorCode.PARAMS_ERROR.getCode(),
                    "结束日期必须不早于开始日期，且计划不能超过90天"
            );
        }

        return generatePathDraft(
                task,
                profile,
                "",
                startDate,
                (int) plannedDays
        );
    }

    private Map<String, Object> generatePathDraft(StageTask task,
                                                  LearningProfile profile,
                                                  String userRequest,
                                                  LocalDate startDate,
                                                  int plannedDays) {
        return generatePathDraft(task, profile, userRequest, startDate, plannedDays, Map.of());
    }

    private Map<String, Object> generatePathDraft(StageTask task,
                                                  LearningProfile profile,
                                                  String userRequest,
                                                  LocalDate startDate,
                                                  int plannedDays,
                                                  Map<String, Object> adaptationContext) {
        String courseName = resolveCourseName(task.getCourseName(), profile.getCourseName());
        CourseKnowledgeGraph graph = findCurrentCourseKnowledge(courseName);
        courseName = resolveCourseNameFromGraph(courseName, graph);
        Map<String, Object> courseKnowledge = parseCourseKnowledge(graph.getGraphJson());
        String courseVersion = StringUtils.hasText(graph.getCourseVersion()) ? graph.getCourseVersion() : "v1";
        String requestId = generateRequestId();
        Map<String, Object> agentInput = buildPathAgentInput(
                requestId, courseName, startDate, plannedDays, profile, courseKnowledge
        );
        agentInput.put("userRequest", nullToEmpty(userRequest));
        if (adaptationContext != null && !adaptationContext.isEmpty()) {
            agentInput.put("adaptationContext", adaptationContext);
        }

        PathAgentCallResultVO callResult = learningPathAgentClient.generatePath(requestId, agentInput);
        validatePathAgentResult(callResult.getResult(), startDate, plannedDays);
        Map<String, Object> payload = objectMapper.convertValue(
                callResult.getResult(), new TypeReference<Map<String, Object>>() {}
        );
        payload.put("rawAgentResult", callResult.getOutputJson());
        return payload;
    }

    @Override
    @Transactional
    public Map<String, Object> importPathDraft(String taskId, Map<String, Object> payload) {
        String userId = getCurrentUserId();
        if (payload == null || payload.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "学习路径草稿不能为空");
        }
        StageTask task = findOwnedTaskForUpdate(taskId, userId);
        requireActiveTask(task);
        LearningProfile profile = learningProfileMapper.selectById(task.getProfileId());
        if (profile == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "阶段任务画像不存在");
        }
        validatePathDraftBaseline(payload, task, profile, userId);

        Map<String, Object> copy = new LinkedHashMap<>(payload);
        Object raw = copy.remove("rawAgentResult");
        PathAgentResultVO result = objectMapper.convertValue(copy, PathAgentResultVO.class);
        if (result.getLearningPath() == null || result.getPhaseGoal() == null) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "学习路径草稿结构不完整");
        }
        Integer plannedDays = result.getPhaseGoal().getPlannedDays();
        if (plannedDays == null || plannedDays <= 0) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "学习路径计划天数不能为空");
        }
        validatePathAgentResult(
                result,
                result.getLearningPath().getStartDate(),
                plannedDays
        );

        String courseName = resolveCourseName(task.getCourseName(), profile.getCourseName());
        String knowledgeSource = metadataText(payload, "knowledgeSource");
        boolean custom = ("MODEL_SUGGESTED".equals(knowledgeSource) || "MATERIAL_CHAPTERS".equals(knowledgeSource))
                && agentJdbc != null && Integer.valueOf(1).equals(agentJdbc.queryForObject("""
                    SELECT COUNT(*) FROM agent_profile_plan_settings WHERE profile_id=? AND course_id IS NULL
                    AND JSON_UNQUOTE(JSON_EXTRACT(slots_json,'$.topicOrigin'))=?
                    """,Integer.class,profile.getProfileId(),knowledgeSource));
        if(!custom) {
            CourseKnowledgeGraph graph = findCurrentCourseKnowledge(courseName);
            courseName = resolveCourseNameFromGraph(courseName, graph);
        }
        syncTaskCourseName(task, profile, courseName);
        String auditRaw = buildPathAuditRaw(raw, copy, payload, profile);
        LearningPath path = saveGeneratedPath(
                userId,
                profile.getProfileId(),
                courseName,
                result,
                auditRaw
        );
        task.setPathId(path.getPathId());
        LocalDate lifecycleStart = resolveLifecycleStartDate(payload, task, path);
        task.setPathStartDate(lifecycleStart);
        task.setPathEndDate(path.getEndDate());
        task.setPlannedDays(calculateInclusiveDays(lifecycleStart, path.getEndDate()));
        task.setUpdateTime(LocalDateTime.now());
        stageTaskMapper.updateById(task);
        return getCurrentPath(profile.getProfileId());
    }

    private void validatePathDraftBaseline(Map<String, Object> payload,
                                           StageTask task,
                                           LearningProfile profile,
                                           String userId) {
        String basePathId = metadataText(payload, "basePathId");
        if (StringUtils.hasText(basePathId)) {
            if (!basePathId.equals(task.getPathId())) {
                throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "学习路径已有更新版本，请重新生成草稿");
            }
            LearningPath basePath = learningPathMapper.selectById(basePathId);
            if (basePath == null || !userId.equals(basePath.getUserId())) {
                throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "草稿基于的学习路径已不存在");
            }
            String basePathUpdatedAt = metadataText(payload, "basePathUpdatedAt");
            if (StringUtils.hasText(basePathUpdatedAt)
                    && !basePathUpdatedAt.equals(toRevision(basePath.getUpdateTime()))) {
                throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "学习路径内容已变化，请重新生成草稿");
            }
            List<DailyPlan> currentPlans = dailyPlanMapper.selectList(
                    new LambdaQueryWrapper<DailyPlan>()
                            .eq(DailyPlan::getPathId, basePathId)
                            .orderByAsc(DailyPlan::getPlanDate)
            );
            String basePlanRevision = metadataText(payload, "basePlanRevision");
            if (StringUtils.hasText(basePlanRevision)
                    && !basePlanRevision.equals(calculateDailyPlanRevision(
                            currentPlans, findLatestFeedbackMap(currentPlans, userId)
                    ))) {
                throw new BusinessException(
                        ErrorCode.OPERATION_ERROR.getCode(),
                        "生成草稿后学习进度或反馈已变化，请重新生成路径草稿"
                );
            }
            if (Boolean.parseBoolean(metadataText(payload, "adaptiveUpdate"))) {
                String boundaryText = metadataText(payload, "changeBoundaryDate");
                try {
                    LocalDate boundary = LocalDate.parse(boundaryText);
                    LocalDate earliestBoundary = LocalDate.now().isBefore(basePath.getStartDate())
                            ? basePath.getStartDate()
                            : LocalDate.now();
                    if (boundary.isBefore(earliestBoundary)) {
                        throw new BusinessException(
                                ErrorCode.OPERATION_ERROR.getCode(),
                                "调整草稿已跨过生效日期，请重新生成以保留最新学习进度"
                        );
                    }
                    String baseLifecyclePlanRevision = metadataText(
                            payload, "baseLifecyclePlanRevision"
                    );
                    if (StringUtils.hasText(baseLifecyclePlanRevision)) {
                        List<DailyPlan> visiblePlans = buildVisibleLifecyclePlans(
                                userId, resolvePathLineage(userId, basePath), boundary
                        );
                        String currentLifecycleRevision = calculateDailyPlanRevision(
                                visiblePlans, findLatestFeedbackMap(visiblePlans, userId)
                        );
                        if (!baseLifecyclePlanRevision.equals(currentLifecycleRevision)) {
                            throw new BusinessException(
                                    ErrorCode.OPERATION_ERROR.getCode(),
                                    "历史学习进度或反馈已变化，请重新生成路径草稿"
                            );
                        }
                    }
                } catch (BusinessException e) {
                    throw e;
                } catch (Exception e) {
                    throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "路径调整草稿缺少有效的生效日期");
                }
            }
        }
        String baseProfileId = metadataText(payload, "baseProfileId");
        if (StringUtils.hasText(baseProfileId) && !baseProfileId.equals(profile.getProfileId())) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "学习画像已变化，请重新生成路径草稿");
        }
        String baseProfileUpdatedAt = metadataText(payload, "baseProfileUpdatedAt");
        if (StringUtils.hasText(baseProfileUpdatedAt)
                && !baseProfileUpdatedAt.equals(toRevision(profile.getUpdateTime()))) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "学习画像已有新版本，请重新生成路径草稿");
        }
    }

    private String buildPathAuditRaw(Object raw,
                                     Map<String, Object> normalizedPayload,
                                     Map<String, Object> sourcePayload,
                                     LearningProfile profile) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        for (String key : List.of(
                "adaptiveUpdate", "basePathId", "basePathUpdatedAt",
                "basePlanRevision", "baseLifecyclePlanRevision",
                "baseProfileId", "baseProfileUpdatedAt", "originalStartDate",
                "changeBoundaryDate", "profileLinkedAdjustment", "sourceProfileVersionId",
                "generationSource", "modelEnhancement"
        )) {
            if (sourcePayload.containsKey(key)) {
                metadata.put(key, sourcePayload.get(key));
            }
        }
        Map<String, Object> profileSnapshot = new LinkedHashMap<>();
        profileSnapshot.put("profileId", profile.getProfileId());
        profileSnapshot.put("courseName", profile.getCourseName());
        profileSnapshot.put("learningGoal", profile.getLearningGoal());
        profileSnapshot.put("foundationLevel", profile.getFoundationLevel());
        profileSnapshot.put("learningHistory", profile.getLearningHistory());
        profileSnapshot.put("weakPoints", profile.getWeakPoints());
        profileSnapshot.put("cognitiveStyle", profile.getCognitiveStyle());
        profileSnapshot.put("resourcePreference", profile.getResourcePreference());
        profileSnapshot.put("availableTime", profile.getAvailableTime());
        profileSnapshot.put("updatedAt", toRevision(profile.getUpdateTime()));

        Map<String, Object> audit = new LinkedHashMap<>();
        audit.put("agentResult", raw == null ? normalizedPayload : raw.toString());
        audit.put("adaptationMetadata", metadata);
        audit.put("confirmedProfileSnapshot", profileSnapshot);
        audit.put("importedAt", LocalDateTime.now().toString());
        return toJson(audit);
    }

    private LocalDate resolveLifecycleStartDate(Map<String, Object> payload,
                                                StageTask task,
                                                LearningPath newPath) {
        if (!Boolean.parseBoolean(metadataText(payload, "adaptiveUpdate"))) {
            return newPath.getStartDate();
        }
        LocalDate earliest = newPath.getStartDate();
        if (task.getPathStartDate() != null && task.getPathStartDate().isBefore(earliest)) {
            earliest = task.getPathStartDate();
        }
        String originalStartDate = metadataText(payload, "originalStartDate");
        if (StringUtils.hasText(originalStartDate)) {
            try {
                LocalDate parsed = LocalDate.parse(originalStartDate);
                if (parsed.isBefore(earliest)) {
                    earliest = parsed;
                }
            } catch (Exception ignored) {
                // The validated new path remains the safe fallback.
            }
        }
        return earliest;
    }

    @Override
    public Map<String, Object> generateDailyPlanDraft(String taskId) {
        String userId = getCurrentUserId();
        StageTask task = findOwnedTask(taskId, userId);
        requireActiveTask(task);
        if (!StringUtils.hasText(task.getPathId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "请先导入学习路径");
        }
        LearningPath path = learningPathMapper.selectById(task.getPathId());
        if (path == null || !userId.equals(path.getUserId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "当前学习路径不存在");
        }
        Long existingPlanCount = dailyPlanMapper.selectCount(
                new LambdaQueryWrapper<DailyPlan>().eq(DailyPlan::getPathId, path.getPathId())
        );
        if (existingPlanCount != null && existingPlanCount > 0) {
            throw new BusinessException(
                    ErrorCode.OPERATION_ERROR.getCode(),
                    "当前学习路径已经有每日计划，请使用“更新每日计划”进行调整"
            );
        }

        DailyPlanAgentResultVO result = callDailyPlanAgent(task, path, "", false);
        return buildDailyPlanDraftPayload(task, path, result, "", false);
    }

    @Override
    public Map<String, Object> generateDailyPlanUpdateDraft(String taskId, String userRequest) {
        String userId = getCurrentUserId();
        StageTask task = findOwnedTask(taskId, userId);
        requireActiveTask(task);
        if (!StringUtils.hasText(task.getPathId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "请先导入学习路径");
        }
        LearningPath path = learningPathMapper.selectById(task.getPathId());
        if (path == null || !userId.equals(path.getUserId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "当前学习路径不存在");
        }
        List<DailyPlan> plansBeforeGeneration = dailyPlanMapper.selectList(
                new LambdaQueryWrapper<DailyPlan>().eq(DailyPlan::getPathId, path.getPathId())
        );
        if (plansBeforeGeneration == null || plansBeforeGeneration.isEmpty()) {
            return generateDailyPlanDraft(taskId);
        }
        Map<String, DailyPlanFeedback> feedbackBeforeGeneration = findLatestFeedbackMap(
                plansBeforeGeneration, userId
        );
        String revisionBeforeGeneration = calculateDailyPlanRevision(
                plansBeforeGeneration, feedbackBeforeGeneration
        );

        DailyPlanAgentResultVO result = callDailyPlanAgent(task, path, userRequest, true);
        List<DailyPlan> plansAfterGeneration = dailyPlanMapper.selectList(
                new LambdaQueryWrapper<DailyPlan>().eq(DailyPlan::getPathId, path.getPathId())
        );
        String revisionAfterGeneration = calculateDailyPlanRevision(
                plansAfterGeneration,
                findLatestFeedbackMap(plansAfterGeneration, userId)
        );
        if (!revisionBeforeGeneration.equals(revisionAfterGeneration)) {
            throw new BusinessException(
                    ErrorCode.OPERATION_ERROR.getCode(),
                    "生成期间每日计划或学习进度发生变化，请重新生成调整草稿"
            );
        }
        return buildDailyPlanDraftPayload(task, path, result, userRequest, true);
    }

    private Map<String, Object> buildDailyPlanDraftPayload(StageTask task,
                                                            LearningPath path,
                                                            DailyPlanAgentResultVO result,
                                                            String adjustmentInstruction,
                                                            boolean updateMode) {
        Map<String, Object> payload = objectMapper.convertValue(
                result, new TypeReference<Map<String, Object>>() {}
        );
        payload.put("pathId", path.getPathId());
        payload.put("taskId", task.getTaskId());
        payload.put("courseName", path.getCourseName());
        payload.put("startDate", toDateString(path.getStartDate()));
        LocalDate proposedEndDate = resolveDailyPlanEndDate(task, path, result, updateMode, Set.of());
        int proposedPlannedDays = calculateInclusiveDays(path.getStartDate(), proposedEndDate);
        payload.put("endDate", toDateString(proposedEndDate));
        payload.put("plannedDays", proposedPlannedDays);
        payload.put("originalEndDate", toDateString(path.getEndDate()));
        payload.put("scheduleChanged", !proposedEndDate.equals(path.getEndDate()));
        payload.put("updateMode", updateMode);
        payload.put("basePathUpdatedAt", toRevision(path.getUpdateTime()));
        if (StringUtils.hasText(adjustmentInstruction)) {
            payload.put("adjustmentInstruction", adjustmentInstruction.trim());
        }
        if (updateMode) {
            List<DailyPlan> existingPlans = dailyPlanMapper.selectList(
                    new LambdaQueryWrapper<DailyPlan>()
                            .eq(DailyPlan::getPathId, path.getPathId())
                            .orderByAsc(DailyPlan::getPlanDate)
            );
            Map<String, DailyPlanFeedback> feedbackByPlanId = findLatestFeedbackMap(existingPlans, path.getUserId());
            mergeLockedPlansIntoDraft(payload, path, existingPlans, feedbackByPlanId);
            payload.put("basePlanRevision", calculateDailyPlanRevision(existingPlans, feedbackByPlanId));
        }
        return payload;
    }

    @SuppressWarnings("unchecked")
    private void mergeLockedPlansIntoDraft(Map<String, Object> payload,
                                           LearningPath path,
                                           List<DailyPlan> existingPlans,
                                           Map<String, DailyPlanFeedback> feedbackByPlanId) {
        Map<String, Map<String, Object>> lockedByDate = new LinkedHashMap<>();
        Map<String, DailyPlan> existingByDate = new LinkedHashMap<>();
        for (DailyPlan plan : existingPlans) {
            existingByDate.put(toDateString(plan.getPlanDate()), plan);
            DailyPlanFeedback feedback = feedbackByPlanId.get(plan.getDailyPlanId());
            if (!shouldPreserveDailyPlan(plan, feedback)) {
                continue;
            }
            Map<String, Object> locked = toDailyPlanMap(plan, feedback);
            locked.put("locked", true);
            locked.put("segmentType", "retained");
            locked.put("adjustmentStatus", "retained");
            locked.put("originPathId", plan.getPathId());
            lockedByDate.put(toDateString(plan.getPlanDate()), locked);
        }
        Object draftPlansObject = payload.get("dailyPlans");
        if (!(draftPlansObject instanceof List<?> draftPlans)) {
            return;
        }
        List<Map<String, Object>> merged = new ArrayList<>();
        Set<String> includedDates = new HashSet<>();
        for (Object draftPlan : draftPlans) {
            if (draftPlan instanceof Map<?, ?> map) {
                Object date = map.get("date");
                String dateText = date == null ? "" : String.valueOf(date);
                Map<String, Object> locked = lockedByDate.get(dateText);
                if (locked != null) {
                    merged.add(locked);
                } else {
                    Map<String, Object> replanned = mapValue(draftPlan);
                    replanned.put("locked", false);
                    replanned.put("segmentType", "replanned");
                    replanned.put("adjustmentStatus", "replanned");
                    DailyPlan existing = existingByDate.get(dateText);
                    replanned.put("originPathId", existing == null ? path.getPathId() : existing.getPathId());
                    merged.add(replanned);
                }
                includedDates.add(dateText);
            }
        }
        lockedByDate.forEach((date, plan) -> {
            if (!includedDates.contains(date)) {
                merged.add(plan);
            }
        });
        merged.sort(Comparator.comparing(item -> String.valueOf(item.getOrDefault("date", ""))));
        payload.put("dailyPlans", merged);
        payload.put("displayDailyPlans", merged);
        payload.put("lockedDates", new ArrayList<>(lockedByDate.keySet()));
        payload.put("changeBoundaryDate", LocalDate.now().toString());

        List<Map<String, Object>> retainedPlans = filterSegment(merged, "retained");
        List<Map<String, Object>> replannedPlans = filterSegment(merged, "replanned");
        Map<String, Object> retained = buildDailyPlanSegment(
                "retained", path, retainedPlans
        );
        Map<String, Object> replanned = buildDailyPlanSegment(
                "replanned", path, replannedPlans
        );
        Map<String, Object> timelineSegment = new LinkedHashMap<>();
        timelineSegment.put("cutoverDate", LocalDate.now().toString());
        timelineSegment.put("retained", retained);
        timelineSegment.put("replanned", replanned);
        payload.put("timelineSegment", timelineSegment);
        payload.put("displayTimeline", timelineSegment);
        payload.put("timelineSegments", List.of(
                flattenTimelineSegment("retained", "保持不变的学习计划", retained),
                flattenTimelineSegment("replanned", "本次重新安排的学习计划", replanned)
        ));
    }

    private Map<String, Object> buildDailyPlanSegment(String segmentType,
                                                      LearningPath path,
                                                      List<Map<String, Object>> plans) {
        List<String> dates = plans.stream()
                .map(item -> String.valueOf(item.getOrDefault("date", "")))
                .filter(StringUtils::hasText)
                .sorted()
                .toList();
        Map<String, Object> segment = new LinkedHashMap<>();
        segment.put("pathId", path.getPathId());
        segment.put("pathIds", List.of(path.getPathId()));
        segment.put("startDate", dates.isEmpty() ? "" : dates.get(0));
        segment.put("endDate", dates.isEmpty() ? "" : dates.get(dates.size() - 1));
        segment.put("milestones", List.of());
        segment.put("dailyPlans", plans);
        return segment;
    }

    private String calculateDailyPlanRevision(List<DailyPlan> plans,
                                              Map<String, DailyPlanFeedback> feedbackByPlanId) {
        List<DailyPlan> sorted = new ArrayList<>(plans == null ? List.of() : plans);
        sorted.sort(Comparator
                .comparing(DailyPlan::getPlanDate, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(DailyPlan::getDailyPlanId, Comparator.nullsFirst(String::compareTo)));
        StringBuilder revision = new StringBuilder();
        for (DailyPlan plan : sorted) {
            DailyPlanFeedback feedback = feedbackByPlanId.get(plan.getDailyPlanId());
            revision.append(plan.getDailyPlanId()).append(':')
                    .append(toRevision(plan.getUpdateTime())).append(':')
                    .append(feedback == null ? "" : toRevision(feedback.getUpdateTime())).append(':')
                    .append(feedback == null ? "" : nullToEmpty(feedback.getCompletedTaskIndexes()))
                    .append('|');
        }
        return UUID.nameUUIDFromBytes(revision.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    }

    @Override
    @Transactional
    public Map<String, Object> importDailyPlanDraft(String taskId, Map<String, Object> payload) {
        return importDailyPlanDraft(taskId, payload, Set.of());
    }

    @Override
    @Transactional
    public Map<String, Object> importDailyPlanDraft(String taskId, Map<String, Object> payload, Set<LocalDate> restDates) {
        String userId = getCurrentUserId();
        if (payload == null || payload.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "每日计划草稿不能为空");
        }
        StageTask task = findOwnedTaskForUpdate(taskId, userId);
        requireActiveTask(task);
        if (!StringUtils.hasText(task.getPathId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "请先导入学习路径");
        }
        LearningPath path = learningPathMapper.selectById(task.getPathId());
        if (path == null || !userId.equals(path.getUserId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "当前学习路径不存在");
        }
        Object draftPathId = payload == null ? null : payload.get("pathId");
        if (draftPathId != null && !path.getPathId().equals(String.valueOf(draftPathId))) {
            throw new BusinessException(
                    ErrorCode.OPERATION_ERROR.getCode(),
                    "学习路径已发生变化，请重新生成每日计划"
            );
        }
        String basePathUpdatedAt = metadataText(payload, "basePathUpdatedAt");
        if (StringUtils.hasText(basePathUpdatedAt)
                && !basePathUpdatedAt.equals(toRevision(path.getUpdateTime()))) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "学习路径内容已变化，请重新生成每日计划");
        }

        List<DailyPlan> existingPlans = dailyPlanMapper.selectList(
                new LambdaQueryWrapper<DailyPlan>().eq(DailyPlan::getPathId, path.getPathId())
        );
        Map<String, DailyPlanFeedback> currentFeedback = findLatestFeedbackMap(existingPlans, userId);
        String basePlanRevision = metadataText(payload, "basePlanRevision");
        if (StringUtils.hasText(basePlanRevision)
                && !basePlanRevision.equals(calculateDailyPlanRevision(existingPlans, currentFeedback))) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "每日计划或学习进度已有变化，请重新生成调整草稿");
        }

        boolean requestedUpdateMode = Boolean.parseBoolean(String.valueOf(payload.get("updateMode")));
        boolean updateMode = requestedUpdateMode || !existingPlans.isEmpty();
        DailyPlanAgentResultVO result = objectMapper.convertValue(payload, DailyPlanAgentResultVO.class);
        List<LearningPathMilestone> currentMilestones = milestoneMapper.selectList(
                new LambdaQueryWrapper<LearningPathMilestone>()
                        .eq(LearningPathMilestone::getPathId, path.getPathId())
                        .orderByAsc(LearningPathMilestone::getSortOrder)
        );
        List<LearningPath> lineage = resolvePathLineage(userId, path);
        List<LearningPathMilestone> milestones = milestoneMapper.selectList(
                new LambdaQueryWrapper<LearningPathMilestone>()
                        .eq(LearningPathMilestone::getPathId, path.getPathId())
                        .orderByAsc(LearningPathMilestone::getSortOrder)
        );
        LocalDate endDate = validateDailyPlanAgentResult(task, path, milestones, result, updateMode, restDates);
        DailyPlanSaveResult saveResult = saveDailyPlans(path, milestones, result.getDailyPlans(), updateMode, endDate);
        applyDailyPlanScheduleChange(task, path, currentMilestones, saveResult.endDate());
        persistDailyPlanAdjustment(path, saveResult, updateMode, payload);
        return getCurrentPath(path.getProfileId());
    }

    @Override
    public Map<String, Object> getCurrentPath(String profileId) {
        String userId = getCurrentUserId();

        LearningPath path = findCurrentPath(userId, profileId);
        if (path == null) {
            return emptyPathResult(profileId);
        }

        List<LearningPathMilestone> currentMilestones = milestoneMapper.selectList(
                new LambdaQueryWrapper<LearningPathMilestone>()
                        .eq(LearningPathMilestone::getPathId, path.getPathId())
                        .orderByAsc(LearningPathMilestone::getSortOrder)
        );
        List<LearningPath> lineage = resolvePathLineage(userId, path);
        LearningProfile archiveProfile = learningProfileMapper.selectById(path.getProfileId());
        LocalDateTime initialCreatedAt = archiveProfile == null ? null : archiveProfile.getCreateTime();
        LocalDateTime lastUpdatedAt = archiveProfile == null ? null : archiveProfile.getUpdateTime();
        for (LearningPath lineagePath : lineage) {
            if (lineagePath.getCreateTime() != null
                    && (initialCreatedAt == null || lineagePath.getCreateTime().isBefore(initialCreatedAt))) {
                initialCreatedAt = lineagePath.getCreateTime();
            }
            if (lineagePath.getUpdateTime() != null
                    && (lastUpdatedAt == null || lineagePath.getUpdateTime().isAfter(lastUpdatedAt))) {
                lastUpdatedAt = lineagePath.getUpdateTime();
            }
        }
        List<Map<String, Object>> planningEvents = buildPlanningEvents(lineage, path);
        List<LearningPathMilestone> milestones = buildVisibleLifecycleMilestones(lineage);

        List<DailyPlan> currentDailyPlans = dailyPlanMapper.selectList(
                new LambdaQueryWrapper<DailyPlan>()
                        .eq(DailyPlan::getPathId, path.getPathId())
                        .orderByAsc(DailyPlan::getPlanDate)
                        .orderByAsc(DailyPlan::getSortOrder)
        );
        List<DailyPlan> dailyPlans = buildVisibleLifecyclePlans(userId, lineage);

        Map<String, DailyPlanFeedback> feedbackByPlanId = findLatestFeedbackMap(dailyPlans, userId);
        DailyPlan todayPlan = dailyPlans.stream()
                .filter(plan -> LocalDate.now().equals(plan.getPlanDate()))
                .findFirst()
                .orElse(null);
        DailyPlanFeedback feedback = todayPlan == null
                ? null
                : feedbackByPlanId.get(todayPlan.getDailyPlanId());
        if (todayPlan != null && feedback == null) {
            feedback = findLatestFeedback(todayPlan.getDailyPlanId(), userId);
        }
        PathLifecycleProgress lifecycle = calculateLifecycleProgress(userId, path, lineage, dailyPlans);
        List<Map<String, Object>> milestoneTimeline = milestones.stream()
                .map(milestone -> toTimelineMilestoneMap(milestone, path))
                .toList();
        List<Map<String, Object>> dailyPlanTimeline = dailyPlans.stream()
                .map(plan -> toTimelineDailyPlanMap(
                        plan, feedbackByPlanId.get(plan.getDailyPlanId()), path
                ))
                .toList();
        for (int index = 0; index < dailyPlanTimeline.size(); index++) {
            applyLifecycleDayNumber(dailyPlanTimeline.get(index), index + 1);
        }
        Map<String, Object> todayPlanData = todayPlan == null
                ? null
                : toTimelineDailyPlanMap(todayPlan, feedback, path);
        applyLifecycleDayNumber(todayPlanData, dailyPlans.indexOf(todayPlan) + 1);
        Map<String, Object> timelineContract = buildTimelineContract(
                path, lineage, milestoneTimeline, dailyPlanTimeline
        );

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("pathId", path.getPathId());
        data.put("profileId", path.getProfileId());
        data.put("courseName", path.getCourseName());
        data.put("status", path.getStatus());
        data.put("overview", path.getOverview());
        data.put("startDate", toDateString(path.getStartDate()));
        data.put("endDate", toDateString(path.getEndDate()));
        data.put("plannedDays", path.getPlannedDays());
        data.put("version", path.getVersion());
        data.put("initialCreatedAt", toRevision(initialCreatedAt));
        data.put("lastUpdatedAt", toRevision(lastUpdatedAt));
        data.put("initialPathId", lineage.isEmpty() ? path.getPathId() : lineage.get(0).getPathId());
        data.put("planningEvents", planningEvents);
        data.put("milestones", milestoneTimeline);
        data.put("displayMilestones", milestoneTimeline);
        data.put("phases", buildPhaseSummaries(path, currentMilestones));
        data.put("dailyPlans", dailyPlanTimeline);
        data.put("displayDailyPlans", dailyPlanTimeline);
        data.put("dailyPlanStatus", currentDailyPlans.isEmpty() ? "pending" : "generated");
        data.put("todayPlan", todayPlanData);
        data.put("changeBoundaryDate", timelineContract.get("changeBoundaryDate"));
        data.put("timelineSegment", timelineContract.get("timelineSegment"));
        data.put("timelineSegments", timelineContract.get("timelineSegments"));
        data.put("displayTimeline", timelineContract.get("timelineSegment"));
        data.put("lifecycleStartDate", toDateString(lifecycle.startDate()));
        data.put("lifecycleEndDate", toDateString(lifecycle.endDate()));
        data.put("lifecyclePlannedDays", lifecycle.totalDays());
        data.put("completionProgress", lifecycle.completionProgress());
        data.put("scheduleProgress", lifecycle.scheduleProgress());
        data.put("completedPlanDays", lifecycle.completedPlanDays());

        return data;
    }

    @Override
    public Map<String, Object> getTodayPlan(String profileId) {
        String userId = getCurrentUserId();
        LearningPath path = findCurrentPath(userId, profileId);
        if (path == null) {
            return emptyTodayPlanResult();
        }

        List<LearningPath> lineage = resolvePathLineage(userId, path);
        List<DailyPlan> visiblePlans = buildVisibleLifecyclePlans(userId, lineage);
        DailyPlan todayPlan = visiblePlans.stream()
                .filter(plan -> LocalDate.now().equals(plan.getPlanDate()))
                .findFirst()
                .orElse(null);
        DailyPlanFeedback feedback = todayPlan == null
                ? null
                : findLatestFeedback(todayPlan.getDailyPlanId(), userId);

        List<LearningPathMilestone> milestones = milestoneMapper.selectList(
                new LambdaQueryWrapper<LearningPathMilestone>()
                        .eq(LearningPathMilestone::getPathId, path.getPathId())
                        .orderByAsc(LearningPathMilestone::getPlanDate)
        );

        LearningPathMilestone currentMilestone = null;
        LearningPathMilestone nextMilestone = null;
        for (LearningPathMilestone milestone : milestones) {
            if (milestone.getPlanDate() != null && !milestone.getPlanDate().isAfter(LocalDate.now())) {
                currentMilestone = milestone;
            } else if (nextMilestone == null) {
                nextMilestone = milestone;
            }
        }

        LearningProfile profile = learningProfileMapper.selectById(path.getProfileId());
        PathLifecycleProgress lifecycle = calculateLifecycleProgress(userId, path, lineage, visiblePlans);

        Map<String, Object> data = new LinkedHashMap<>();
        int totalPathDays = lifecycle.totalDays();
        int elapsedPathDays = calculateElapsedPathDays(
                lifecycle.startDate(), lifecycle.endDate(), LocalDate.now()
        );
        data.put("pathId", path.getPathId());
        data.put("profileId", path.getProfileId());
        data.put("courseName", profile == null ? "" : profile.getCourseName());
        data.put("overview", path.getOverview());
        data.put("pathStartDate", toDateString(lifecycle.startDate()));
        data.put("pathEndDate", toDateString(lifecycle.endDate()));
        data.put("pathElapsedDays", elapsedPathDays);
        data.put("pathTotalDays", totalPathDays);
        data.put("pathProgress", lifecycle.completionProgress());
        data.put("completionProgress", lifecycle.completionProgress());
        data.put("scheduleProgress", lifecycle.scheduleProgress());
        data.put("completedPlanDays", lifecycle.completedPlanDays());
        data.put("currentMilestone", toMilestoneSummary(currentMilestone));
        data.put("nextMilestone", toMilestoneSummary(nextMilestone));
        List<Map<String, Object>> phases = buildPhaseSummaries(path, milestones);
        data.put("currentPhase", findCurrentPhase(phases, LocalDate.now()));
        Map<String, Object> todayPlanData = todayPlan == null
                ? null
                : toTimelineDailyPlanMap(todayPlan, feedback, path);
        applyLifecycleDayNumber(todayPlanData, visiblePlans.indexOf(todayPlan) + 1);
        data.put("todayPlan", todayPlanData);
        return data;
    }

    private List<LearningPath> resolvePathLineage(String userId, LearningPath currentPath) {
        if (currentPath == null) {
            return List.of();
        }
        List<LearningPath> reverse = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        LearningPath cursor = currentPath;
        while (cursor != null
                && StringUtils.hasText(cursor.getPathId())
                && visited.add(cursor.getPathId())
                && reverse.size() < 50) {
            reverse.add(cursor);
            String predecessorId = predecessorPathId(cursor);
            if (!StringUtils.hasText(predecessorId)) {
                break;
            }
            LearningPath predecessor = learningPathMapper.selectById(predecessorId);
            if (predecessor == null
                    || !userId.equals(predecessor.getUserId())
                    || !currentPath.getProfileId().equals(predecessor.getProfileId())) {
                break;
            }
            cursor = predecessor;
        }
        java.util.Collections.reverse(reverse);
        return reverse;
    }

    private String predecessorPathId(LearningPath path) {
        Map<String, Object> audit = readPathAudit(path == null ? null : path.getRawAgentResult());
        return metadataText(mapValue(audit.get("adaptationMetadata")), "basePathId");
    }

    private Map<String, Object> readPathAudit(String rawJson) {
        if (!StringUtils.hasText(rawJson)) {
            return new LinkedHashMap<>();
        }
        try {
            return objectMapper.readValue(rawJson, new TypeReference<Map<String, Object>>() {});
        } catch (Exception ignored) {
            return new LinkedHashMap<>();
        }
    }

    private List<LearningPathMilestone> buildVisibleLifecycleMilestones(List<LearningPath> lineage) {
        return buildVisibleLifecycleMilestones(lineage, null);
    }

    private List<LearningPathMilestone> buildVisibleLifecycleMilestones(List<LearningPath> lineage,
                                                                        LocalDate terminalCutoff) {
        List<LearningPathMilestone> result = new ArrayList<>();
        if (lineage == null) {
            return result;
        }
        for (int i = 0; i < lineage.size(); i++) {
            LearningPath segment = lineage.get(i);
            LocalDate cutoff = i + 1 < lineage.size()
                    ? lineage.get(i + 1).getStartDate()
                    : terminalCutoff;
            List<LearningPathMilestone> segmentMilestones = milestoneMapper.selectList(
                    new LambdaQueryWrapper<LearningPathMilestone>()
                            .eq(LearningPathMilestone::getPathId, segment.getPathId())
                            .orderByAsc(LearningPathMilestone::getPlanDate)
                            .orderByAsc(LearningPathMilestone::getSortOrder)
            );
            for (LearningPathMilestone milestone : segmentMilestones) {
                if (milestone.getPlanDate() != null
                        && (cutoff == null || milestone.getPlanDate().isBefore(cutoff))) {
                    result.add(milestone);
                }
            }
        }
        result.sort(Comparator
                .comparing(LearningPathMilestone::getPlanDate, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(LearningPathMilestone::getSortOrder, Comparator.nullsLast(Integer::compareTo)));
        return result;
    }

    private List<DailyPlan> buildVisibleLifecyclePlans(String userId, List<LearningPath> lineage) {
        return buildVisibleLifecyclePlans(userId, lineage, null);
    }

    private List<DailyPlan> buildVisibleLifecyclePlans(String userId,
                                                       List<LearningPath> lineage,
                                                       LocalDate terminalCutoff) {
        List<DailyPlan> result = new ArrayList<>();
        if (lineage == null) {
            return result;
        }
        for (int i = 0; i < lineage.size(); i++) {
            LearningPath segment = lineage.get(i);
            LocalDate cutoff = i + 1 < lineage.size()
                    ? lineage.get(i + 1).getStartDate()
                    : terminalCutoff;
            List<DailyPlan> segmentPlans = dailyPlanMapper.selectList(
                    new LambdaQueryWrapper<DailyPlan>()
                            .eq(DailyPlan::getPathId, segment.getPathId())
                            .orderByAsc(DailyPlan::getPlanDate)
                            .orderByAsc(DailyPlan::getSortOrder)
            );
            for (DailyPlan plan : segmentPlans) {
                if (plan.getPlanDate() != null
                        && (cutoff == null || plan.getPlanDate().isBefore(cutoff))) {
                    result.add(plan);
                }
            }
        }
        result.sort(Comparator
                .comparing(DailyPlan::getPlanDate, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(DailyPlan::getSortOrder, Comparator.nullsLast(Integer::compareTo)));
        return result;
    }

    private Map<String, Object> toTimelineMilestoneMap(LearningPathMilestone milestone,
                                                       LearningPath currentPath) {
        String segmentType = "retained";
        if (currentPath != null && currentPath.getPathId().equals(milestone.getPathId())) {
            if (StringUtils.hasText(predecessorPathId(currentPath))) segmentType = "replanned";
            else if (!hasDailyPlanUpdateAudit(currentPath)) segmentType = "initial";
        }
        return toTimelineMilestoneMap(milestone, segmentType);
    }

    private boolean hasDailyPlanUpdateAudit(LearningPath path) {
        Map<String, Object> audit = readPathAudit(path == null ? null : path.getRawAgentResult());
        Map<String, Object> adjustment = mapValue(audit.get("lastDailyPlanAdjustment"));
        return "update".equals(String.valueOf(adjustment.get("operation")));
    }

    private Map<String, Object> toTimelineMilestoneMap(LearningPathMilestone milestone,
                                                       String segmentType) {
        Map<String, Object> data = toMilestoneMap(milestone);
        if ("replanned".equals(segmentType) && "start".equals(milestone.getType())) {
            data.put("title", "续学起点");
        }
        data.put("segmentType", segmentType);
        data.put("adjustmentStatus", segmentType);
        data.put("originPathId", milestone.getPathId());
        return data;
    }

    private Map<String, Object> toTimelineDailyPlanMap(DailyPlan plan,
                                                       DailyPlanFeedback feedback,
                                                       LearningPath currentPath) {
        String segmentType = dailyPlanSegmentType(plan, currentPath);
        Map<String, Object> data = toDailyPlanMap(plan, feedback);
        data.put("segmentType", segmentType);
        data.put("adjustmentStatus", segmentType);
        data.put("originPathId", plan.getPathId());
        data.put("locked", "retained".equals(segmentType));
        return data;
    }

    private void applyLifecycleDayNumber(Map<String, Object> dailyPlan, int dayIndex) {
        if (dailyPlan == null || dayIndex < 1) return;
        String titleBody = stripDayTitlePrefix(String.valueOf(dailyPlan.getOrDefault("title", "")));
        dailyPlan.put("title", "第 " + dayIndex + " 天：" + (StringUtils.hasText(titleBody) ? titleBody : "今日学习计划"));
    }

    private String dailyPlanSegmentType(DailyPlan plan, LearningPath currentPath) {
        if (currentPath == null || !currentPath.getPathId().equals(plan.getPathId())) {
            return "retained";
        }
        Map<String, Object> audit = readPathAudit(currentPath.getRawAgentResult());
        Map<String, Object> adjustment = mapValue(audit.get("lastDailyPlanAdjustment"));
        if (!"update".equals(adjustment.get("operation"))) {
            return StringUtils.hasText(predecessorPathId(currentPath)) ? "replanned" : "initial";
        }
        Set<String> retainedIds = stringSetValue(adjustment.get("retainedPlanIds"));
        return retainedIds.contains(plan.getDailyPlanId()) ? "retained" : "replanned";
    }

    private Set<String> stringSetValue(Object value) {
        if (!(value instanceof Collection<?> collection)) {
            return Set.of();
        }
        Set<String> result = new HashSet<>();
        for (Object item : collection) {
            if (item != null && StringUtils.hasText(String.valueOf(item))) {
                result.add(String.valueOf(item));
            }
        }
        return result;
    }

    private List<Map<String, Object>> buildPlanningEvents(List<LearningPath> lineage,
                                                          LearningPath currentPath) {
        if (lineage == null || lineage.size() < 2) {
            return List.of();
        }
        List<Map<String, Object>> events = new ArrayList<>();
        for (int index = 1; index < lineage.size(); index++) {
            LearningPath version = lineage.get(index);
            Map<String, Object> audit = readPathAudit(version.getRawAgentResult());
            Map<String, Object> metadata = mapValue(audit.get("adaptationMetadata"));
            LocalDate eventDate = version.getStartDate();
            String boundary = metadataText(metadata, "changeBoundaryDate");
            if (StringUtils.hasText(boundary)) {
                try {
                    eventDate = LocalDate.parse(boundary);
                } catch (Exception ignored) {
                    // The persisted path start remains the safe display boundary.
                }
            }

            Map<String, Object> event = new LinkedHashMap<>();
            event.put("sequence", index);
            event.put("date", toDateString(eventDate));
            event.put("pathId", version.getPathId());
            event.put("basePathId", metadataText(metadata, "basePathId"));
            event.put("profileVersionId", metadataText(metadata, "sourceProfileVersionId"));
            event.put("createdAt", toRevision(version.getCreateTime()));
            event.put("isLatest", currentPath != null
                    && currentPath.getPathId().equals(version.getPathId()));
            events.add(event);
        }
        events.sort(Comparator
                .<Map<String, Object>, String>comparing(item -> String.valueOf(item.get("date")))
                .thenComparingInt(item -> ((Number) item.get("sequence")).intValue()));
        return events;
    }

    private Map<String, Object> buildTimelineContract(LearningPath currentPath,
                                                      List<LearningPath> lineage,
                                                      List<Map<String, Object>> milestoneTimeline,
                                                      List<Map<String, Object>> dailyPlanTimeline) {
        List<Map<String, Object>> retainedMilestones = filterSegment(milestoneTimeline, "retained");
        List<Map<String, Object>> replannedMilestones = filterSegment(milestoneTimeline, "replanned");
        List<Map<String, Object>> retainedPlans = filterSegment(dailyPlanTimeline, "retained");
        List<Map<String, Object>> replannedPlans = filterSegment(dailyPlanTimeline, "replanned");
        Set<String> retainedPathIdSet = new java.util.LinkedHashSet<>();
        if (lineage != null) {
            lineage.stream()
                    .filter(path -> !currentPath.getPathId().equals(path.getPathId()))
                    .map(LearningPath::getPathId)
                    .forEach(retainedPathIdSet::add);
        }
        java.util.stream.Stream.concat(retainedMilestones.stream(), retainedPlans.stream())
                .map(item -> item.get("originPathId"))
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .filter(StringUtils::hasText)
                .forEach(retainedPathIdSet::add);
        List<String> retainedPathIds = new ArrayList<>(retainedPathIdSet);
        LocalDate lifecycleStart = lineage == null || lineage.isEmpty()
                ? currentPath.getStartDate()
                : lineage.get(0).getStartDate();
        LocalDate changeBoundaryDate = resolveTimelineBoundaryDate(currentPath);
        LocalDate retainedStart = earliestTimelineDate(retainedMilestones, retainedPlans);
        LocalDate retainedEnd = latestTimelineDate(retainedMilestones, retainedPlans);
        LocalDate replannedStart = earliestTimelineDate(replannedMilestones, replannedPlans);
        LocalDate replannedEnd = latestTimelineDate(replannedMilestones, replannedPlans);
        boolean hasReplanning = StringUtils.hasText(predecessorPathId(currentPath)) || hasDailyPlanUpdateAudit(currentPath);

        Map<String, Object> retained = new LinkedHashMap<>();
        retained.put("pathIds", retainedPathIds);
        retained.put("startDate", toDateString(retainedStart == null && !retainedPathIds.isEmpty()
                ? lifecycleStart : retainedStart));
        retained.put("endDate", toDateString(retainedEnd));
        retained.put("milestones", retainedMilestones);
        retained.put("dailyPlans", retainedPlans);

        Map<String, Object> replanned = new LinkedHashMap<>();
        replanned.put("pathId", hasReplanning ? currentPath.getPathId() : null);
        replanned.put("startDate", hasReplanning ? toDateString(replannedStart == null
                ? changeBoundaryDate : replannedStart) : null);
        replanned.put("endDate", hasReplanning ? toDateString(replannedEnd == null
                ? currentPath.getEndDate() : replannedEnd) : null);
        replanned.put("milestones", replannedMilestones);
        replanned.put("dailyPlans", replannedPlans);

        Map<String, Object> timelineSegment = new LinkedHashMap<>();
        timelineSegment.put("cutoverDate", toDateString(changeBoundaryDate));
        timelineSegment.put("retained", retained);
        timelineSegment.put("replanned", replanned);

        List<Map<String, Object>> segments = new ArrayList<>();
        segments.add(flattenTimelineSegment("retained", "已保留的历史学习", retained));
        segments.add(flattenTimelineSegment("replanned", "画像更新后的新规划", replanned));

        Map<String, Object> contract = new LinkedHashMap<>();
        contract.put("changeBoundaryDate", toDateString(changeBoundaryDate));
        contract.put("timelineSegment", timelineSegment);
        contract.put("timelineSegments", segments);
        return contract;
    }

    private LocalDate resolveTimelineBoundaryDate(LearningPath currentPath) {
        Map<String, Object> audit = readPathAudit(currentPath == null ? null : currentPath.getRawAgentResult());
        Map<String, Object> dailyAdjustment = mapValue(audit.get("lastDailyPlanAdjustment"));
        if ("update".equals(String.valueOf(dailyAdjustment.get("operation")))) {
            String boundary = metadataText(dailyAdjustment, "changeBoundaryDate");
            if (StringUtils.hasText(boundary)) {
                try {
                    return LocalDate.parse(boundary);
                } catch (Exception ignored) {
                    // Fall through to the path-segment boundary.
                }
            }
        }
        return currentPath == null ? null : currentPath.getStartDate();
    }

    private LocalDate earliestTimelineDate(List<Map<String, Object>> milestones,
                                           List<Map<String, Object>> dailyPlans) {
        return timelineDates(milestones, dailyPlans).stream().min(LocalDate::compareTo).orElse(null);
    }

    private LocalDate latestTimelineDate(List<Map<String, Object>> milestones,
                                         List<Map<String, Object>> dailyPlans) {
        return timelineDates(milestones, dailyPlans).stream().max(LocalDate::compareTo).orElse(null);
    }

    private List<LocalDate> timelineDates(List<Map<String, Object>> milestones,
                                         List<Map<String, Object>> dailyPlans) {
        List<LocalDate> dates = new ArrayList<>();
        for (Map<String, Object> item : milestones == null ? List.<Map<String, Object>>of() : milestones) {
            addTimelineDate(dates, item.get("planDate"));
        }
        for (Map<String, Object> item : dailyPlans == null ? List.<Map<String, Object>>of() : dailyPlans) {
            addTimelineDate(dates, item.get("date"));
            addTimelineDate(dates, item.get("planDate"));
        }
        return dates;
    }

    private void addTimelineDate(List<LocalDate> dates, Object value) {
        if (value == null || !StringUtils.hasText(String.valueOf(value))) {
            return;
        }
        try {
            dates.add(LocalDate.parse(String.valueOf(value)));
        } catch (Exception ignored) {
            // Malformed display metadata must not break the core path query.
        }
    }

    private List<Map<String, Object>> filterSegment(List<Map<String, Object>> items,
                                                    String segmentType) {
        if (items == null) {
            return List.of();
        }
        return items.stream()
                .filter(item -> segmentType.equals(String.valueOf(item.get("segmentType"))))
                .toList();
    }

    private Map<String, Object> flattenTimelineSegment(String segmentType,
                                                       String label,
                                                       Map<String, Object> content) {
        Map<String, Object> segment = new LinkedHashMap<>();
        segment.put("segmentType", segmentType);
        segment.put("label", label);
        segment.putAll(content);
        return segment;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mapValue(Object value) {
        if (!(value instanceof Map<?, ?> source)) {
            return new LinkedHashMap<>();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, item) -> result.put(String.valueOf(key), item));
        return result;
    }

    private PathLifecycleProgress calculateLifecycleProgress(String userId,
                                                             LearningPath currentPath,
                                                             List<LearningPath> lineage,
                                                             List<DailyPlan> visiblePlans) {
        List<LearningPath> versions = lineage == null || lineage.isEmpty()
                ? List.of(currentPath)
                : lineage;
        LocalDate lifecycleStart = versions.stream()
                .map(LearningPath::getStartDate)
                .filter(java.util.Objects::nonNull)
                .min(LocalDate::compareTo)
                .orElse(currentPath.getStartDate());
        LocalDate lifecycleEnd = currentPath.getEndDate();
        List<DailyPlan> allPlans = visiblePlans == null ? List.of() : visiblePlans;
        Map<String, DailyPlanFeedback> feedbackByPlanId = findLatestFeedbackMap(allPlans, userId);
        Map<LocalDate, Integer> completionByDate = new HashMap<>();
        for (DailyPlan plan : allPlans) {
            if (plan.getPlanDate() == null) {
                continue;
            }
            int completion = resolveCompletionRate(plan, feedbackByPlanId.get(plan.getDailyPlanId()));
            completionByDate.merge(plan.getPlanDate(), completion, Math::max);
        }
        int completionProgress = completionByDate.isEmpty() ? 0 : (int) Math.round(
                completionByDate.values().stream().mapToInt(Integer::intValue).average().orElse(0)
        );
        int completedPlanDays = (int) completionByDate.values().stream().filter(rate -> rate >= 100).count();
        int totalDays = calculateInclusiveDays(lifecycleStart, lifecycleEnd);
        int elapsedDays = calculateElapsedPathDays(lifecycleStart, lifecycleEnd, LocalDate.now());
        int scheduleProgress = totalDays == 0
                ? 0
                : (int) Math.round((double) elapsedDays / totalDays * 100);
        return new PathLifecycleProgress(
                lifecycleStart, lifecycleEnd, totalDays,
                Math.max(0, Math.min(100, completionProgress)),
                Math.max(0, Math.min(100, scheduleProgress)),
                completedPlanDays
        );
    }

    private record PathLifecycleProgress(LocalDate startDate,
                                         LocalDate endDate,
                                         int totalDays,
                                         int completionProgress,
                                         int scheduleProgress,
                                         int completedPlanDays) {
    }

    private int calculateInclusiveDays(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null || startDate.isAfter(endDate)) {
            return 0;
        }
        return (int) ChronoUnit.DAYS.between(startDate, endDate) + 1;
    }

    private int calculateElapsedPathDays(LocalDate startDate, LocalDate endDate, LocalDate date) {
        int totalDays = calculateInclusiveDays(startDate, endDate);
        if (totalDays == 0 || date.isBefore(startDate)) {
            return 0;
        }
        if (date.isAfter(endDate)) {
            return totalDays;
        }
        return (int) ChronoUnit.DAYS.between(startDate, date) + 1;
    }

    @Override
    @Transactional
    public Map<String, Object> submitDailyFeedback(DailyPlanFeedbackDTO feedbackDTO) {
        String userId = getCurrentUserId();
        validateFeedbackEnums(feedbackDTO);

        DailyPlan dailyPlan = dailyPlanMapper.selectOne(new LambdaQueryWrapper<DailyPlan>()
                .eq(DailyPlan::getDailyPlanId, feedbackDTO.getDailyPlanId()).last("FOR UPDATE"));
        if (dailyPlan == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "每日计划不存在");
        }

        LearningPath path = learningPathMapper.selectById(dailyPlan.getPathId());
        if (path == null || !userId.equals(path.getUserId())) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR.getCode(), "无权提交该每日计划");
        }

        DailyPlanFeedback feedback = findLatestFeedback(dailyPlan.getDailyPlanId(), userId);
        LocalDateTime now = LocalDateTime.now();
        if (feedback == null) {
            feedback = new DailyPlanFeedback();
            feedback.setFeedbackId(generateId("FB"));
            feedback.setDailyPlanId(dailyPlan.getDailyPlanId());
            feedback.setUserId(userId);
            feedback.setCreateTime(now);
        }

        feedback.setCompletionRate(feedbackDTO.getCompletionRate());
        if (feedbackDTO.getCompletedTaskIndexes() != null) {
            feedback.setCompletedTaskIndexes(toJson(normalizeCompletedTaskIndexes(
                    feedbackDTO.getCompletedTaskIndexes(), dailyPlan
            )));
        }
        if (feedbackDTO.getQuality() != null) {
            feedback.setQuality(nullToEmpty(feedbackDTO.getQuality()));
        }
        if (feedbackDTO.getDifficulty() != null) {
            feedback.setDifficulty(nullToEmpty(feedbackDTO.getDifficulty()));
        }
        if (feedbackDTO.getActualMinutes() != null) {
            feedback.setActualMinutes(feedbackDTO.getActualMinutes());
        }
        if (feedbackDTO.getFeedback() != null) {
            feedback.setFeedback(nullToEmpty(feedbackDTO.getFeedback()));
        }
        feedback.setCompletedAt(feedbackDTO.getCompletionRate() == 100 ? now : null);
        feedback.setUpdateTime(now);

        if (feedbackMapper.selectById(feedback.getFeedbackId()) == null) {
            feedbackMapper.insert(feedback);
        } else {
            feedbackMapper.updateById(feedback);
        }

        String status = resolvePlanStatus(feedbackDTO.getCompletionRate());
        dailyPlan.setStatus(status);
        dailyPlan.setUpdateTime(now);
        dailyPlanMapper.updateById(dailyPlan);

        Map<String, Object> data = toDailyPlanMap(dailyPlan, feedback);
        data.put("feedbackId", feedback.getFeedbackId());
        return data;
    }

    @Override
    public Map<String, Object> generateLearningAssessment(LearningAssessmentDTO assessmentDTO) {
        String userId = getCurrentUserId();
        DailyPlan dailyPlan = dailyPlanMapper.selectById(assessmentDTO.getDailyPlanId());
        if (dailyPlan == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "每日计划不存在");
        }

        LearningPath path = learningPathMapper.selectById(dailyPlan.getPathId());
        if (path == null || !userId.equals(path.getUserId())) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR.getCode(), "无权评估该每日计划");
        }

        LearningProfile profile = learningProfileMapper.selectById(path.getProfileId());
        DailyPlanFeedback feedback = findLatestFeedback(dailyPlan.getDailyPlanId(), userId);
        Integer completionRate = assessmentDTO.getCompletionRate() == null
                ? resolveCompletionRate(dailyPlan, feedback)
                : assessmentDTO.getCompletionRate();
        List<Integer> completedTaskIndexes = assessmentDTO.getCompletedTaskIndexes() == null
                ? (feedback == null ? new ArrayList<>() : parseCompletedTaskIndexes(feedback.getCompletedTaskIndexes()))
                : normalizeCompletedTaskIndexes(assessmentDTO.getCompletedTaskIndexes(), dailyPlan);

        String requestId = generateRequestId();
        Map<String, Object> agentInput = buildLearningAssessmentInput(
                requestId,
                path,
                profile,
                dailyPlan,
                feedback,
                completionRate,
                completedTaskIndexes,
                userId
        );
        Map<String, Object> assessment;
        try {
            assessment = learningAssessmentAgentClient.generate(
                    requestId,
                    agentInput,
                    resolveCourseName(path.getCourseName(), profile == null ? "" : profile.getCourseName())
            );
        } catch (BusinessException e) {
            assessment = buildLocalLearningAssessment(agentInput, e.getMessage());
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("assessment", assessment);
        data.put("requestId", requestId);
        return data;
    }

    private Map<String, Object> buildLearningAssessmentInput(
            String requestId,
            LearningPath path,
            LearningProfile profile,
            DailyPlan dailyPlan,
            DailyPlanFeedback feedback,
            Integer completionRate,
            List<Integer> completedTaskIndexes,
            String userId
    ) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("requestId", requestId);
        input.put("courseName", resolveCourseName(path.getCourseName(), profile == null ? "" : profile.getCourseName()));
        input.put("assessmentDate", LocalDate.now().toString());
        input.put("completionRate", completionRate);
        input.put("completedTaskIndexes", completedTaskIndexes);

        Map<String, Object> dailyPlanMap = toDailyPlanMap(dailyPlan, feedback);
        dailyPlanMap.put("completionRate", completionRate);
        dailyPlanMap.put("completedTaskIndexes", completedTaskIndexes);
        input.put("dailyPlan", dailyPlanMap);

        Map<String, Object> pathContext = new LinkedHashMap<>();
        pathContext.put("pathId", path.getPathId());
        pathContext.put("overview", path.getOverview());
        pathContext.put("startDate", toDateString(path.getStartDate()));
        pathContext.put("endDate", toDateString(path.getEndDate()));
        pathContext.put("plannedDays", path.getPlannedDays());
        input.put("learningPath", pathContext);

        if (profile != null) {
            Map<String, Object> profileContext = new LinkedHashMap<>();
            profileContext.put("profileId", profile.getProfileId());
            profileContext.put("learningGoal", profile.getLearningGoal());
            profileContext.put("foundationLevel", profile.getFoundationLevel());
            profileContext.put("weakPoints", profile.getWeakPoints());
            profileContext.put("cognitiveStyle", profile.getCognitiveStyle());
            profileContext.put("availableTime", profile.getAvailableTime());
            input.put("learningProfile", profileContext);
        }

        Map<String, Object> feedbackContext = new LinkedHashMap<>();
        feedbackContext.put("quality", feedback == null ? "" : nullToEmpty(feedback.getQuality()));
        feedbackContext.put("difficulty", feedback == null ? "" : nullToEmpty(feedback.getDifficulty()));
        feedbackContext.put("actualMinutes", feedback == null || feedback.getActualMinutes() == null
                ? 0
                : feedback.getActualMinutes());
        feedbackContext.put("feedback", feedback == null ? "" : nullToEmpty(feedback.getFeedback()));
        input.put("dailyFeedback", feedbackContext);

        List<Map<String, Object>> studyNotes = findStudyNotesForAssessment(dailyPlan, userId).stream()
                .map(this::toAssessmentNoteMap)
                .toList();
        List<Map<String, Object>> mistakeRecords = findMistakesForAssessment(dailyPlan, userId).stream()
                .map(this::toAssessmentMistakeMap)
                .toList();
        input.put("studyNotes", studyNotes);
        input.put("mistakeRecords", mistakeRecords);

        addLegacyLearningAssessmentFields(
                input,
                path,
                profile,
                dailyPlan,
                feedback,
                dailyPlanMap,
                completionRate,
                completedTaskIndexes,
                studyNotes,
                mistakeRecords
        );
        return input;
    }

    /**
     * Keep the established workflow contract while the backend exposes the richer assessment schema.
     * The deployed assessment workflow still reads these legacy field names.
     */
    private void addLegacyLearningAssessmentFields(
            Map<String, Object> input,
            LearningPath path,
            LearningProfile profile,
            DailyPlan dailyPlan,
            DailyPlanFeedback feedback,
            Map<String, Object> dailyPlanMap,
            Integer completionRate,
            List<Integer> completedTaskIndexes,
            List<Map<String, Object>> studyNotes,
            List<Map<String, Object>> mistakeRecords
    ) {
        input.put("dayIndex", resolveAssessmentDayIndex(path, dailyPlan));
        input.put("date", dailyPlan.getPlanDate() == null
                ? LocalDate.now().toString()
                : dailyPlan.getPlanDate().toString());
        input.put("learningNotes", studyNotes);
        input.put("wrongQuestions", mistakeRecords);
        input.put("studentProfile", profile == null ? new LinkedHashMap<>() : buildStudentProfile(profile));
        input.put("dailyPlanCompletion", buildLegacyDailyPlanCompletion(
                dailyPlanMap,
                feedback,
                completionRate,
                completedTaskIndexes
        ));
    }

    private Map<String, Object> buildLegacyDailyPlanCompletion(
            Map<String, Object> dailyPlanMap,
            DailyPlanFeedback feedback,
            Integer completionRate,
            List<Integer> completedTaskIndexes
    ) {
        List<?> tasks = dailyPlanMap.get("tasks") instanceof List<?> list ? list : List.of();
        Set<Integer> completedIndexSet = completedTaskIndexes == null
                ? Set.of()
                : new HashSet<>(completedTaskIndexes);
        List<String> completedTasks = new ArrayList<>();
        List<String> unfinishedTasks = new ArrayList<>();

        for (int index = 0; index < tasks.size(); index++) {
            String taskTitle = assessmentTaskTitle(tasks.get(index), index);
            if (completedIndexSet.contains(index)) {
                completedTasks.add(taskTitle);
            } else {
                unfinishedTasks.add(taskTitle);
            }
        }

        Map<String, Object> completion = new LinkedHashMap<>();
        completion.put("plannedTaskCount", tasks.size());
        completion.put("completedTaskCount", completedTasks.size());
        completion.put("plannedMinutes", parseInt(dailyPlanMap.get("estimatedMinutes"), 0));
        completion.put("actualMinutes", feedback == null || feedback.getActualMinutes() == null
                ? 0
                : feedback.getActualMinutes());
        completion.put("completionRate", completionRate == null ? 0 : completionRate);
        completion.put("completedTasks", completedTasks);
        completion.put("unfinishedTasks", unfinishedTasks);
        completion.put("selfRating", resolveAssessmentSelfRating(feedback));
        completion.put("difficultyFeedback", buildAssessmentDifficultyFeedback(feedback));
        return completion;
    }

    private int resolveAssessmentDayIndex(LearningPath path, DailyPlan dailyPlan) {
        if (dailyPlan.getSortOrder() != null) {
            return Math.max(1, dailyPlan.getSortOrder() + 1);
        }
        if (path != null && path.getStartDate() != null && dailyPlan.getPlanDate() != null) {
            return Math.max(1, (int) ChronoUnit.DAYS.between(path.getStartDate(), dailyPlan.getPlanDate()) + 1);
        }
        return 1;
    }

    private String assessmentTaskTitle(Object task, int index) {
        if (task instanceof Map<?, ?> taskMap) {
            String title = toSafeString(taskMap.get("title"));
            if (StringUtils.hasText(title)) {
                return title;
            }
        }
        String title = toSafeString(task);
        return StringUtils.hasText(title) ? title : "任务" + (index + 1);
    }

    private int resolveAssessmentSelfRating(DailyPlanFeedback feedback) {
        String quality = feedback == null ? "" : nullToEmpty(feedback.getQuality());
        return switch (quality) {
            case "great" -> 5;
            case "normal" -> 3;
            case "rough" -> 2;
            default -> 0;
        };
    }

    private String buildAssessmentDifficultyFeedback(DailyPlanFeedback feedback) {
        if (feedback == null) {
            return "";
        }
        String difficulty = nullToEmpty(feedback.getDifficulty());
        String reflection = nullToEmpty(feedback.getFeedback());
        if (!StringUtils.hasText(difficulty)) {
            return reflection;
        }
        if (!StringUtils.hasText(reflection)) {
            return difficulty;
        }
        return "难度：" + difficulty + "；学习反馈：" + reflection;
    }

    private List<StudyNote> findStudyNotesForAssessment(DailyPlan dailyPlan, String userId) {
        List<StudyNote> notes = studyNoteMapper.selectList(
                new LambdaQueryWrapper<StudyNote>()
                        .eq(StudyNote::getUserId, userId)
                        .eq(StudyNote::getDailyPlanId, dailyPlan.getDailyPlanId())
                        .orderByDesc(StudyNote::getCreateTime)
                        .last("LIMIT 10")
        );
        if (!notes.isEmpty() || dailyPlan.getPlanDate() == null) {
            return notes;
        }
        return studyNoteMapper.selectList(
                new LambdaQueryWrapper<StudyNote>()
                        .eq(StudyNote::getUserId, userId)
                        .eq(StudyNote::getRecordDate, dailyPlan.getPlanDate())
                        .orderByDesc(StudyNote::getCreateTime)
                        .last("LIMIT 10")
        );
    }

    private List<MistakeRecord> findMistakesForAssessment(DailyPlan dailyPlan, String userId) {
        List<MistakeRecord> mistakes = mistakeRecordMapper.selectList(
                new LambdaQueryWrapper<MistakeRecord>()
                        .eq(MistakeRecord::getUserId, userId)
                        .eq(MistakeRecord::getDailyPlanId, dailyPlan.getDailyPlanId())
                        .orderByDesc(MistakeRecord::getCreateTime)
                        .last("LIMIT 10")
        );
        if (!mistakes.isEmpty() || dailyPlan.getPlanDate() == null) {
            return mistakes;
        }
        return mistakeRecordMapper.selectList(
                new LambdaQueryWrapper<MistakeRecord>()
                        .eq(MistakeRecord::getUserId, userId)
                        .eq(MistakeRecord::getRecordDate, dailyPlan.getPlanDate())
                        .orderByDesc(MistakeRecord::getCreateTime)
                        .last("LIMIT 10")
        );
    }

    private Map<String, Object> toAssessmentNoteMap(StudyNote note) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("title", note.getTitle());
        data.put("content", note.getContent());
        data.put("recordDate", note.getRecordDate() == null ? "" : note.getRecordDate().toString());
        return data;
    }

    private Map<String, Object> toAssessmentMistakeMap(MistakeRecord mistake) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("knowledgePoint", mistake.getKnowledgePoint());
        data.put("errorPoint", mistake.getErrorPoint());
        data.put("question", mistake.getQuestion());
        data.put("analysis", mistake.getAnalysis());
        data.put("recordDate", mistake.getRecordDate() == null ? "" : mistake.getRecordDate().toString());
        return data;
    }

    private Map<String, Object> buildLocalLearningAssessment(Map<String, Object> input, String fallbackReason) {
        int completionRate = parseInt(input.get("completionRate"), 0);
        List<?> notes = input.get("studyNotes") instanceof List<?> list ? list : List.of();
        List<?> mistakes = input.get("mistakeRecords") instanceof List<?> list ? list : List.of();
        Map<?, ?> dailyPlan = input.get("dailyPlan") instanceof Map<?, ?> map ? map : Map.of();
        String knowledgePoint = toSafeString(dailyPlan.get("knowledgePoint"));

        int score = Math.max(35, Math.min(95,
                completionRate
                        + (notes.isEmpty() ? -8 : 8)
                        + (mistakes.isEmpty() ? 0 : 4)
        ));
        String level = score >= 85 ? "状态很好" : score >= 70 ? "稳步推进" : score >= 55 ? "需巩固" : "需要重点补强";

        List<String> strengths = new ArrayList<>();
        if (completionRate >= 80) {
            strengths.add("今日任务完成度较高，学习执行力值得肯定");
        }
        if (!notes.isEmpty()) {
            strengths.add("已有学习笔记记录，便于后续复盘和查漏补缺");
        }
        if (!mistakes.isEmpty()) {
            strengths.add("已记录错题或薄弱点，能为后续针对性练习提供依据");
        }
        if (strengths.isEmpty()) {
            strengths.add("已经开始关注今日学习状态，这是形成稳定学习闭环的第一步");
        }

        List<String> problems = new ArrayList<>();
        if (completionRate < 60) {
            problems.add("今日计划完成度偏低，计划和行动之间仍存在脱节");
        }
        if (notes.isEmpty()) {
            problems.add("缺少学习笔记，难以沉淀核心知识点和理解过程");
        }
        if (mistakes.isEmpty()) {
            problems.add("暂未记录错题或疑问，薄弱点定位依据还不充分");
        }
        if (problems.isEmpty()) {
            problems.add("整体推进正常，后续重点是保持记录质量和复盘节奏");
        }

        List<String> suggestions = new ArrayList<>();
        suggestions.add("围绕" + (StringUtils.hasText(knowledgePoint) ? "「" + knowledgePoint + "」" : "今日知识点")
                + "整理一个核心概念、一个易错点和一个待解决问题");
        suggestions.add("学习结束后用 5 分钟补充笔记，记录真实用时和卡住的位置");
        suggestions.add("如果有错题，优先写清楚错误原因，再做同类题巩固");

        Map<String, Object> assessment = new LinkedHashMap<>();
        assessment.put("resultType", "learningEvaluation");
        assessment.put("overallScore", score);
        assessment.put("level", level);
        assessment.put("teacherComment", buildTeacherComment(score, completionRate, notes, mistakes));
        assessment.put("todayAnalysis", "本次评估基于今日计划完成情况、学习笔记和错题记录生成。");
        assessment.put("strengths", strengths);
        assessment.put("problems", problems);
        assessment.put("suggestions", suggestions);
        assessment.put("encouragement", "先把今天的学习闭环跑完整，明天的推进会轻松很多。");
        assessment.put("source", "localFallback");
        assessment.put("fallbackReason", fallbackReason);
        return assessment;
    }

    private String buildTeacherComment(int score, int completionRate, List<?> notes, List<?> mistakes) {
        if (score >= 85) {
            return "今日学习推进扎实，任务完成度和记录意识都比较好，继续保持当前节奏。";
        }
        if (score >= 70) {
            return "今天整体推进不错，但还可以通过补充笔记和错题复盘进一步提高学习质量。";
        }
        if (completionRate < 60) {
            return "今天任务推进不足，建议先降低单次任务颗粒度，把基础任务稳定完成。";
        }
        if (notes.isEmpty() && mistakes.isEmpty()) {
            return "任务有推进，但学习证据不足，建议及时记录笔记或错题，方便准确评估掌握情况。";
        }
        return "今天有一定推进，但仍需要围绕薄弱点做更明确的复盘和巩固。";
    }

    private int parseInt(Object value, int defaultValue) {
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (Exception e) {
            return defaultValue;
        }
    }

    private String toSafeString(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private LearningProfile findProfileForGenerate(String userId, String profileId) {
        LambdaQueryWrapper<LearningProfile> wrapper = new LambdaQueryWrapper<LearningProfile>()
                .eq(LearningProfile::getUserId, userId)
                .orderByDesc(LearningProfile::getIsCurrent)
                .orderByDesc(LearningProfile::getUpdateTime)
                .last("LIMIT 1");

        if (StringUtils.hasText(profileId)) {
            wrapper.eq(LearningProfile::getProfileId, profileId);
        } else {
            wrapper.eq(LearningProfile::getIsCurrent, 1);
        }

        LearningProfile profile = learningProfileMapper.selectOne(wrapper);
        if (profile == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "请先构建学习画像");
        }
        return profile;
    }

    private String resolveCourseName(String requestCourseName, String profileCourseName) {
        if (StringUtils.hasText(requestCourseName)) {
            return requestCourseName.trim();
        }
        if (StringUtils.hasText(profileCourseName)) {
            return profileCourseName.trim();
        }
        throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "课程名称不能为空");
    }

    private CourseKnowledgeGraph findCurrentCourseKnowledge(String courseName) {
        CourseKnowledgeGraph graph = courseKnowledgeGraphMapper.selectOne(
                new LambdaQueryWrapper<CourseKnowledgeGraph>()
                        .eq(CourseKnowledgeGraph::getCourseName, courseName)
                        .eq(CourseKnowledgeGraph::getIsCurrent, 1)
                        .orderByDesc(CourseKnowledgeGraph::getUpdatedAt)
                        .last("LIMIT 1")
        );
        if (graph == null || !StringUtils.hasText(graph.getGraphJson())) {
            graph = courseKnowledgeGraphMapper.selectOne(
                    new LambdaQueryWrapper<CourseKnowledgeGraph>()
                            .eq(CourseKnowledgeGraph::getCourseName, courseName)
                            .isNotNull(CourseKnowledgeGraph::getGraphJson)
                            .ne(CourseKnowledgeGraph::getGraphJson, "")
                            .orderByDesc(CourseKnowledgeGraph::getIsCurrent)
                            .orderByDesc(CourseKnowledgeGraph::getUpdatedAt)
                            .last("LIMIT 1")
            );
        }
        if (graph == null || !StringUtils.hasText(graph.getGraphJson())) {
            List<CourseKnowledgeGraph> availableGraphs = courseKnowledgeGraphMapper.selectList(
                    new LambdaQueryWrapper<CourseKnowledgeGraph>()
                            .isNotNull(CourseKnowledgeGraph::getGraphJson)
                            .ne(CourseKnowledgeGraph::getGraphJson, "")
                            .orderByDesc(CourseKnowledgeGraph::getIsCurrent)
                            .orderByDesc(CourseKnowledgeGraph::getUpdatedAt)
                            .last("LIMIT 2")
            );
            if (availableGraphs != null && availableGraphs.size() == 1) {
                return availableGraphs.get(0);
            }
        }
        if (graph == null || !StringUtils.hasText(graph.getGraphJson())) {
            throw new BusinessException(
                    ErrorCode.NOT_FOUND_ERROR.getCode(),
                    "课程知识图谱不存在：当前任务课程为「" + nullToEmpty(courseName)
                            + "」，请先初始化该课程，或把画像课程名改为已初始化课程"
            );
        }
        return graph;
    }

    private String resolveCourseNameFromGraph(String requestedCourseName, CourseKnowledgeGraph graph) {
        if (graph != null && StringUtils.hasText(graph.getCourseName())) {
            return graph.getCourseName().trim();
        }
        return requestedCourseName;
    }

    private void syncTaskCourseName(StageTask task, LearningProfile profile, String courseName) {
        if (!StringUtils.hasText(courseName)) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        if (profile != null && !courseName.equals(profile.getCourseName())) {
            profile.setCourseName(courseName);
            profile.setUpdateTime(now);
            learningProfileMapper.updateById(profile);
        }
        if (task != null && !courseName.equals(task.getCourseName())) {
            task.setCourseName(courseName);
            task.setTitle(courseName);
            task.setUpdateTime(now);
            stageTaskMapper.updateById(task);
        }
    }

    private Map<String, Object> parseCourseKnowledge(String graphJson) {
        try {
            Map<String, Object> graph = objectMapper.readValue(graphJson, new TypeReference<Map<String, Object>>() {});
            Object courseKnowledge = graph.get("courseKnowledge");
            if (courseKnowledge instanceof Map<?, ?> nested) {
                Map<String, Object> nestedMap = new LinkedHashMap<>();
                nested.forEach((key, value) -> nestedMap.put(String.valueOf(key), value));
                ensureCourseKnowledgeNotEmpty(nestedMap);
                return nestedMap;
            }

            ensureCourseKnowledgeNotEmpty(graph);
            return graph;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "课程知识图谱 JSON 解析失败");
        }
    }

    private void ensureCourseKnowledgeNotEmpty(Map<String, Object> courseKnowledge) {
        Object chapters = courseKnowledge.get("chapters");
        if (!(chapters instanceof List<?> chapterList) || chapterList.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.NOT_FOUND_ERROR.getCode(),
                    "课程知识图谱缺少 chapters，请先完成课程初始化"
            );
        }
    }

    private Map<String, Object> buildPathAgentInput(String requestId,
                                                    String courseName,
                                                    LocalDate startDate,
                                                    int plannedDays,
                                                    LearningProfile profile,
                                                    Map<String, Object> courseKnowledge) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("requestId", requestId);
        input.put("currentDate", LocalDate.now().toString());
        input.put("courseName", courseName);
        input.put("requestedStartDate", startDate.toString());
        input.put("requestedDays", plannedDays);
        input.put("studentProfile", buildStudentProfile(profile));
        input.put("courseKnowledge", courseKnowledge);
        input.put("hasKnowledge", true);
        input.put("hasCourseKnowledge", true);
        input.put("knowledgeSource", "admin_uploaded");
        input.put("generationRequirements", buildGenerationRequirements());
        return input;
    }

    private Map<String, Object> buildStudentProfile(LearningProfile profile) {
        Map<String, Object> studentProfile = new LinkedHashMap<>();
        studentProfile.put("learningGoal", nullToEmpty(profile.getLearningGoal()));
        studentProfile.put("foundationLevel", nullToEmpty(profile.getFoundationLevel()));
        studentProfile.put("learningHistory", nullToEmpty(profile.getLearningHistory()));
        studentProfile.put("weakPoints", parseStringList(profile.getWeakPoints()));
        studentProfile.put("cognitiveStyle", nullToEmpty(profile.getCognitiveStyle()));
        studentProfile.put("errorPreference", parseStringList(profile.getErrorPreference()));
        studentProfile.put("resourcePreference", parseStringList(profile.getResourcePreference()));
        studentProfile.put("availableTime", nullToEmpty(profile.getAvailableTime()));
        return studentProfile;
    }

    private Map<String, Object> buildGenerationRequirements() {
        Map<String, Object> requirements = new LinkedHashMap<>();
        requirements.put("language", "zh-CN");
        requirements.put("includeStartMilestone", true);
        requirements.put("includeFinishMilestone", true);
        requirements.put("minimumMilestones", 4);
        requirements.put("maximumMilestones", 8);
        requirements.put("includeDailyPlans", false);
        requirements.put("dailyPlansGeneratedBySeparateAgent", true);
        requirements.put("requireDetailedMilestoneTarget", true);
        requirements.put("milestoneTargetMinimumLength", 24);
        requirements.put(
                "milestoneContentRule",
                "每个阶段 target 应具体说明知识范围、学习动作和可验证成果，避免只复述阶段标题；建议 24 至 60 个汉字"
        );
        return requirements;
    }

    private Map<String, Object> buildDailyPlanAgentInput(String requestId,
                                                         StageTask task,
                                                         LearningPath path,
                                                         LearningProfile profile,
                                                         List<LearningPathMilestone> milestones,
                                                         Map<String, Object> courseKnowledge) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("requestId", requestId);
        input.put("currentDate", LocalDate.now().toString());
        input.put("courseName", path.getCourseName());
        input.put("startDate", path.getStartDate().toString());
        input.put("endDate", path.getEndDate().toString());
        input.put("plannedDays", path.getPlannedDays());
        LocalDate lifecycleStart = task != null && task.getPathStartDate() != null
                ? task.getPathStartDate()
                : path.getStartDate();
        int firstDayNumber = Math.max(
                1,
                (int) ChronoUnit.DAYS.between(lifecycleStart, path.getStartDate()) + 1
        );
        input.put("lifecycleStartDate", lifecycleStart.toString());
        input.put("firstDayNumber", firstDayNumber);
        input.put("studentProfile", buildStudentProfile(profile));
        input.put("courseKnowledge", courseKnowledge);
        input.put("hasKnowledge", true);
        input.put("hasCourseKnowledge", true);
        input.put("knowledgeSource", "admin_uploaded");

        Map<String, Object> learningPath = new LinkedHashMap<>();
        learningPath.put("pathId", path.getPathId());
        learningPath.put("overview", path.getOverview());
        learningPath.put("startDate", path.getStartDate().toString());
        learningPath.put("endDate", path.getEndDate().toString());
        learningPath.put("milestones", milestones.stream().map(milestone -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("clientKey", milestone.getClientKey());
            item.put("type", milestone.getType());
            item.put("title", milestone.getTitle());
            item.put("target", milestone.getTarget());
            item.put("planDate", milestone.getPlanDate().toString());
            return item;
        }).toList());
        input.put("learningPath", learningPath);

        Map<String, Object> requirements = new LinkedHashMap<>();
        requirements.put("language", "zh-CN");
        requirements.put("onePlanPerDay", true);
        requirements.put("minimumTasksPerDay", MIN_TASKS_PER_DAY);
        requirements.put("maximumTasksPerDay", MAX_TASKS_PER_DAY);
        requirements.put("requireDailySpecificExpectedOutcome", true);
        requirements.put("requireDistinctDailyTaskContent", true);
        requirements.put("requireDistinctDailyTitles", true);
        requirements.put("requireDistinctDailyKnowledgePoints", true);
        requirements.put("firstDayNumber", firstDayNumber);
        requirements.put(
                "titleDayNumberRule",
                "每日 title 中的第几天必须从 firstDayNumber 开始，按日期逐日递增，不得因重新规划而从第 1 天重新计数"
        );
        requirements.put(
                "dailyContentRule",
                "每天必须生成 2 至 4 条相互独立、可执行的任务；相邻日期不得复用相同的知识点与任务组合，"
                        + "所有日期的 title、knowledgePoint 和任务清单均应体现不同的学习焦点，不得仅修改日期或第几天；"
                        + "应按基础理解、巩固训练、综合应用、阶段复盘逐步推进；expectedOutcome 必须结合当天知识点单独生成，不得跨日复用"
        );
        requirements.put("resourceSuggestionPerDay", 1);
        requirements.put("requireContinuousDates", true);
        input.put("generationRequirements", requirements);
        return input;
    }

    private void updateProfileCourseName(LearningProfile profile, String courseName) {
        if (courseName.equals(profile.getCourseName())) {
            return;
        }
        profile.setCourseName(courseName);
        profile.setUpdateTime(LocalDateTime.now());
        learningProfileMapper.updateById(profile);
    }

    private LearningPath saveGeneratedPath(String userId,
                                           String profileId,
                                           String courseName,
                                           PathAgentResultVO result,
                                           String rawAgentResult) {
        PathAgentResultVO.LearningPathData pathData = result.getLearningPath();
        LocalDateTime now = LocalDateTime.now();

        learningPathMapper.update(
                null,
                new LambdaUpdateWrapper<LearningPath>()
                        .eq(LearningPath::getUserId, userId)
                        .eq(LearningPath::getProfileId, profileId)
                        .eq(LearningPath::getIsCurrent, 1)
                        .set(LearningPath::getIsCurrent, 0)
                        .set(LearningPath::getStatus, "archived")
                        .set(LearningPath::getUpdateTime, now)
        );

        LearningPath path = new LearningPath();
        path.setPathId(generateId("PATH"));
        path.setProfileId(profileId);
        path.setUserId(userId);
        path.setCourseName(courseName);
        path.setStatus("active");
        path.setOverview(pathData.getOverview());
        path.setStartDate(pathData.getStartDate());
        path.setEndDate(pathData.getEndDate());
        path.setPlannedDays(result.getPhaseGoal().getPlannedDays());
        path.setVersion(nextPathVersion(userId, profileId));
        path.setSource("agent");
        path.setIsCurrent(1);
        path.setRawAgentResult(rawAgentResult);
        path.setCreateTime(now);
        path.setUpdateTime(now);
        learningPathMapper.insert(path);

        List<PathAgentResultVO.Milestone> milestones = new ArrayList<>(pathData.getMilestones());
        milestones.sort(Comparator.comparing(PathAgentResultVO.Milestone::getPlanDate));
        for (int i = 0; i < milestones.size(); i++) {
            PathAgentResultVO.Milestone item = milestones.get(i);
            LearningPathMilestone milestone = new LearningPathMilestone();
            milestone.setMilestoneId(generateId("MS"));
            milestone.setPathId(path.getPathId());
            milestone.setClientKey(item.getClientKey());
            milestone.setType(item.getType());
            milestone.setTitle(item.getTitle());
            milestone.setTarget(item.getTarget());
            milestone.setDetailsJson(item.getDetail() == null ? null : toJson(item.getDetail()));
            milestone.setPlanDate(item.getPlanDate());
            milestone.setColor(resolveMilestoneColor(item.getType(), i));
            milestone.setSortOrder(i);
            milestone.setStatus(i == 0 ? "doing" : "todo");
            milestone.setCreateTime(now);
            milestone.setUpdateTime(now);
            milestoneMapper.insert(milestone);
        }

        return path;
    }

    private int nextPathVersion(String userId, String profileId) {
        List<LearningPath> oldPaths = learningPathMapper.selectList(
                new LambdaQueryWrapper<LearningPath>()
                        .eq(LearningPath::getUserId, userId)
                        .eq(LearningPath::getProfileId, profileId)
        );
        return oldPaths.stream()
                .map(LearningPath::getVersion)
                .filter(version -> version != null)
                .max(Integer::compareTo)
                .orElse(0) + 1;
    }

    private String resolveMilestoneColor(String type, int index) {
        if ("start".equals(type)) {
            return "#111827";
        }
        if ("finish".equals(type)) {
            return "#16a34a";
        }
        return index % 2 == 0 ? "#2563eb" : "#7c3aed";
    }

    private void validatePathAgentResult(PathAgentResultVO result, LocalDate requestedStartDate, int requestedDays) {
        if (result == null) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "学习路径智能体结果为空");
        }
        if (Boolean.FALSE.equals(result.getIsValid())) {
            String message = StringUtils.hasText(result.getMessage())
                    ? result.getMessage()
                    : "学习路径智能体校验失败";
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), message);
        }
        if (result.getPhaseGoal() == null || result.getLearningPath() == null) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "学习路径智能体缺少 phaseGoal 或 learningPath");
        }

        PathAgentResultVO.PhaseGoal phaseGoal = result.getPhaseGoal();
        PathAgentResultVO.LearningPathData pathData = result.getLearningPath();
        requireText(phaseGoal.getCourseName(), "课程名称不能为空");
        requireText(phaseGoal.getTitle(), "阶段目标标题不能为空");
        requireText(phaseGoal.getGoal(), "阶段目标不能为空");
        requireText(pathData.getOverview(), "学习路径摘要不能为空");

        LocalDate startDate = pathData.getStartDate();
        LocalDate endDate = pathData.getEndDate();
        if (startDate == null || endDate == null || startDate.isAfter(endDate)) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "学习路径起止日期不合法");
        }
        if (!requestedStartDate.equals(startDate)) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "学习路径开始日期与请求不一致");
        }

        long naturalDays = ChronoUnit.DAYS.between(startDate, endDate) + 1;
        if (naturalDays <= 0 || naturalDays > 90) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "学习路径计划天数不合法");
        }
        if (naturalDays != requestedDays) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "学习路径计划天数与请求不一致");
        }
        if (phaseGoal.getPlannedDays() == null || phaseGoal.getPlannedDays() != naturalDays) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "阶段目标 plannedDays 与日期范围不一致");
        }

        validateMilestones(pathData.getMilestones(), startDate, endDate);
    }

    private Map<String, Object> emptyPathResult(String profileId) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("pathId", null);
        data.put("profileId", nullToEmpty(profileId));
        data.put("status", "empty");
        data.put("overview", "");
        data.put("startDate", "");
        data.put("endDate", "");
        data.put("plannedDays", 0);
        data.put("version", 0);
        data.put("initialCreatedAt", "");
        data.put("lastUpdatedAt", "");
        data.put("initialPathId", null);
        data.put("planningEvents", new ArrayList<>());
        data.put("milestones", new ArrayList<>());
        data.put("dailyPlans", new ArrayList<>());
        data.put("dailyPlanStatus", "not_available");
        data.put("todayPlan", null);
        return data;
    }

    private Map<String, Object> emptyTodayPlanResult() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("pathId", null);
        data.put("profileId", null);
        data.put("courseName", "");
        data.put("overview", "");
        data.put("pathProgress", 0);
        data.put("dailyPlanStatus", "not_available");
        data.put("currentMilestone", null);
        data.put("nextMilestone", null);
        data.put("todayPlan", null);
        return data;
    }

    private void validateMilestones(List<PathAgentResultVO.Milestone> milestones,
                                    LocalDate startDate,
                                    LocalDate endDate) {
        if (milestones == null || milestones.isEmpty()) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "学习路径缺少里程碑");
        }

        PathAgentResultVO.Milestone first = milestones.get(0);
        PathAgentResultVO.Milestone last = milestones.get(milestones.size() - 1);
        if (!"start".equals(first.getType())) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "第一个里程碑必须是 start");
        }
        if (!"finish".equals(last.getType())) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "最后一个里程碑必须是 finish");
        }

        LocalDate previousDate = null;
        Set<String> clientKeys = new HashSet<>();
        for (PathAgentResultVO.Milestone milestone : milestones) {
            requireText(milestone.getClientKey(), "里程碑 clientKey 不能为空");
            requireText(milestone.getType(), "里程碑 type 不能为空");
            requireText(milestone.getTitle(), "里程碑 title 不能为空");
            requireText(milestone.getTarget(), "里程碑 target 不能为空");

            if (!MILESTONE_TYPES.contains(milestone.getType())) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "里程碑类型不合法");
            }
            if (!clientKeys.add(milestone.getClientKey())) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "里程碑 clientKey 重复");
            }
            if (milestone.getPlanDate() == null
                    || milestone.getPlanDate().isBefore(startDate)
                    || milestone.getPlanDate().isAfter(endDate)) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "里程碑日期不在路径范围内");
            }
            if (previousDate != null && milestone.getPlanDate().isBefore(previousDate)) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "里程碑日期必须递增");
            }
            previousDate = milestone.getPlanDate();
        }
    }

    private void validateDailyPlans(List<PathAgentResultVO.DailyPlanItem> dailyPlans,
                                    List<PathAgentResultVO.Milestone> milestones,
                                    LocalDate startDate,
                                    LocalDate endDate,
                                    Set<LocalDate> restDates) {
        var expectedDates = startDate.datesUntil(endDate.plusDays(1)).filter(date -> !restDates.contains(date)).toList();
        if (dailyPlans == null || dailyPlans.isEmpty() || dailyPlans.size() != expectedDates.size()) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "每日计划数量与计划天数不一致");
        }

        Set<String> milestoneKeys = new HashSet<>();
        for (PathAgentResultVO.Milestone milestone : milestones) {
            milestoneKeys.add(milestone.getClientKey());
        }

        for (PathAgentResultVO.DailyPlanItem dailyPlan : dailyPlans) {
            if (dailyPlan.getDate() == null) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "每日计划日期不能为空");
            }
        }

        List<PathAgentResultVO.DailyPlanItem> sortedDailyPlans = new ArrayList<>(dailyPlans);
        sortedDailyPlans.sort(Comparator.comparing(PathAgentResultVO.DailyPlanItem::getDate));

        Set<LocalDate> dates = new HashSet<>();
        Map<String, LocalDate> contentDates = new HashMap<>();
        for (int i = 0; i < sortedDailyPlans.size(); i++) {
            PathAgentResultVO.DailyPlanItem dailyPlan = sortedDailyPlans.get(i);
            validateDailyPlanItem(dailyPlan, milestoneKeys, startDate, endDate);

            LocalDate expectedDate = expectedDates.get(i);
            if (!expectedDate.equals(dailyPlan.getDate())) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "每日计划日期不连续");
            }
            if (!dates.add(dailyPlan.getDate())) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "每日计划日期重复");
            }
            String contentSignature = dailyPlanContentSignature(dailyPlan);
            LocalDate duplicateDate = contentDates.putIfAbsent(contentSignature, dailyPlan.getDate());
            if (duplicateDate != null) {
                throw new BusinessException(
                        ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                        "每日计划存在跨日重复任务：" + duplicateDate + " 与 " + dailyPlan.getDate()
                );
            }
        }
    }

    private void validateDailyPlanItem(PathAgentResultVO.DailyPlanItem dailyPlan,
                                       Set<String> milestoneKeys,
                                       LocalDate startDate,
                                       LocalDate endDate) {
        if (dailyPlan.getDate() == null
                || dailyPlan.getDate().isBefore(startDate)
                || dailyPlan.getDate().isAfter(endDate)) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "每日计划日期不在路径范围内");
        }
        if (StringUtils.hasText(dailyPlan.getMilestoneKey())
                && !milestoneKeys.contains(dailyPlan.getMilestoneKey())) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "每日计划 milestoneKey 无法匹配里程碑");
        }

        requireText(dailyPlan.getTitle(), "每日计划标题不能为空");
        requireText(dailyPlan.getKnowledgePoint(), "每日计划知识点不能为空");
        requireText(dailyPlan.getExpectedOutcome(), "每日计划预期成果不能为空");

        if (dailyPlan.getTasks() == null || dailyPlan.getTasks().isEmpty()) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "每日计划任务不能为空");
        }

        int totalMinutes = 0;
        Set<String> taskSignatures = new HashSet<>();
        for (PathAgentResultVO.Task task : dailyPlan.getTasks()) {
            requireText(task.getType(), "任务类型不能为空");
            requireText(task.getTitle(), "任务标题不能为空");
            requireText(task.getDescription(), "任务描述不能为空");
            if (!TASK_TYPES.contains(task.getType())) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "任务类型不合法");
            }
            if (task.getEstimatedMinutes() == null || task.getEstimatedMinutes() <= 0) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "任务预计用时不合法");
            }
            if (!taskSignatures.add(dailyTaskSignature(task))) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "同一天内存在重复任务");
            }
            totalMinutes += task.getEstimatedMinutes();
        }

        if (totalMinutes <= 0) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "每日计划预计用时不合法");
        }
        dailyPlan.setEstimatedMinutes(totalMinutes);

        if (dailyPlan.getResourceSuggestions() == null) {
            dailyPlan.setResourceSuggestions(new ArrayList<>());
        }
        for (PathAgentResultVO.ResourceSuggestion resourceSuggestion : dailyPlan.getResourceSuggestions()) {
            requireText(resourceSuggestion.getType(), "资源建议类型不能为空");
            requireText(resourceSuggestion.getTopic(), "资源建议主题不能为空");
            if (!RESOURCE_TYPES.contains(resourceSuggestion.getType())) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "资源建议类型不合法");
            }
        }
    }

    private String dailyPlanContentSignature(PathAgentResultVO.DailyPlanItem dailyPlan) {
        List<String> tasks = dailyPlan.getTasks().stream()
                .filter(Objects::nonNull)
                .map(this::dailyTaskSignature)
                .sorted()
                .toList();
        return normalizePlanContent(dailyPlan.getKnowledgePoint()) + "::" + String.join("||", tasks);
    }

    private String dailyTaskSignature(PathAgentResultVO.Task task) {
        return normalizePlanContent(task.getType())
                + "|" + normalizePlanContent(task.getTitle())
                + "|" + normalizePlanContent(task.getDescription());
    }

    private String normalizePlanContent(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
    }

    private void requireText(String value, String message) {
        if (!StringUtils.hasText(value)) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), message);
        }
    }

    private LearningPath findCurrentPath(String userId, String profileId) {
        if (!StringUtils.hasText(profileId)) {
            archiveExpiredTasks(userId);
            var selected=learningProfileMapper.selectOne(new LambdaQueryWrapper<LearningProfile>()
                    .eq(LearningProfile::getUserId,userId).eq(LearningProfile::getIsCurrent,1).last("LIMIT 1"));
            if(selected!=null) {
                var selectedTask=stageTaskMapper.selectOne(new LambdaQueryWrapper<StageTask>()
                        .eq(StageTask::getUserId,userId).eq(StageTask::getProfileId,selected.getProfileId())
                        .eq(StageTask::getStatus,"active").last("LIMIT 1"));
                if(selectedTask!=null) return selectedTask.getPathId()==null ? null : learningPathMapper.selectOne(
                        new LambdaQueryWrapper<LearningPath>().eq(LearningPath::getPathId,selectedTask.getPathId())
                                .eq(LearningPath::getUserId,userId).eq(LearningPath::getIsCurrent,1).last("LIMIT 1"));
            }
            StageTask activeTask = stageTaskMapper.selectOne(
                    new LambdaQueryWrapper<StageTask>()
                            .eq(StageTask::getUserId, userId)
                            .eq(StageTask::getStatus, "active")
                            .and(wrapper -> wrapper
                                    .isNull(StageTask::getPathEndDate)
                                    .or()
                                    .ge(StageTask::getPathEndDate, LocalDate.now()))
                            .orderByDesc(StageTask::getUpdateTime)
                            .last("LIMIT 1")
            );
            if (activeTask == null || activeTask.getPathId()==null) {
                return null;
            }
            return learningPathMapper.selectOne(
                    new LambdaQueryWrapper<LearningPath>()
                            .eq(LearningPath::getPathId, activeTask.getPathId())
                            .eq(LearningPath::getUserId, userId)
                            .eq(LearningPath::getIsCurrent, 1)
                            .last("LIMIT 1")
            );
        }

        LambdaQueryWrapper<LearningPath> wrapper = new LambdaQueryWrapper<LearningPath>()
                .eq(LearningPath::getUserId, userId)
                .eq(LearningPath::getIsCurrent, 1)
                .orderByDesc(LearningPath::getUpdateTime)
                .last("LIMIT 1");

        if (StringUtils.hasText(profileId)) {
            wrapper.eq(LearningPath::getProfileId, profileId);
        }

        return learningPathMapper.selectOne(wrapper);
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

    private DailyPlanAgentResultVO callDailyPlanAgent(StageTask task,
                                                       LearningPath path,
                                                       String adjustmentInstruction,
                                                       boolean updateMode) {
        LearningProfile profile = learningProfileMapper.selectById(path.getProfileId());
        if (profile == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "每日计划所需学习画像不存在");
        }
        CourseKnowledgeGraph graph = findCurrentCourseKnowledge(path.getCourseName());
        Map<String, Object> courseKnowledge = parseCourseKnowledge(graph.getGraphJson());
        String courseVersion = StringUtils.hasText(graph.getCourseVersion()) ? graph.getCourseVersion() : "v1";
        List<LearningPathMilestone> milestones = milestoneMapper.selectList(
                new LambdaQueryWrapper<LearningPathMilestone>()
                        .eq(LearningPathMilestone::getPathId, path.getPathId())
                        .orderByAsc(LearningPathMilestone::getSortOrder)
        );
        List<LearningPath> lineage = resolvePathLineage(path.getUserId(), path);
        List<DailyPlan> previousLifecyclePlans = buildVisibleLifecyclePlans(
                path.getUserId(), lineage, path.getStartDate()
        );

        String requestId = generateRequestId();
        Map<String, Object> agentInput = buildDailyPlanAgentInput(
                requestId, task, path, profile, milestones, courseKnowledge
        );
        if (!previousLifecyclePlans.isEmpty()) {
            agentInput.put("previousDailyPlans", previousLifecyclePlans.stream()
                    .map(plan -> toDailyPlanMap(plan, null))
                    .toList());
            agentInput.put(
                    "previousContentRule",
                    "新规划不得复用 previousDailyPlans 中已出现的 title、knowledgePoint 或任务清单，必须承接既有进度继续推进"
            );
        }
        List<DailyPlan> existingPlans = List.of();
        Map<String, DailyPlanFeedback> feedbackByPlanId = Map.of();
        Set<LocalDate> lockedPlanDates = new HashSet<>();
        if (updateMode) {
            existingPlans = dailyPlanMapper.selectList(
                    new LambdaQueryWrapper<DailyPlan>()
                            .eq(DailyPlan::getPathId, path.getPathId())
                            .orderByAsc(DailyPlan::getPlanDate)
            );
            feedbackByPlanId = findLatestFeedbackMap(existingPlans, path.getUserId());
            Map<String, DailyPlanFeedback> effectiveFeedbackByPlanId = feedbackByPlanId;
            List<Map<String, Object>> currentPlanContext = existingPlans.stream()
                    .map(plan -> toDailyPlanMap(plan, effectiveFeedbackByPlanId.get(plan.getDailyPlanId())))
                    .toList();
            List<String> lockedDates = existingPlans.stream()
                    .filter(plan -> shouldPreserveDailyPlan(
                            plan, effectiveFeedbackByPlanId.get(plan.getDailyPlanId())
                    ))
                    .map(plan -> toDateString(plan.getPlanDate()))
                    .toList();
            lockedDates.stream()
                    .filter(StringUtils::hasText)
                    .map(LocalDate::parse)
                    .forEach(lockedPlanDates::add);
            agentInput.put("operationType", "update");
            agentInput.put("adjustmentInstruction", nullToEmpty(adjustmentInstruction));
            agentInput.put("currentDailyPlans", currentPlanContext);
            agentInput.put("lockedDates", lockedDates);
            LocalDate lifecycleStart = task.getPathStartDate() == null
                    ? path.getStartDate()
                    : task.getPathStartDate();
            LocalDate maximumEndDate = lifecycleStart.plusDays(89);
            agentInput.put("allowEndDateAdjustment", true);
            agentInput.put("maximumEndDate", maximumEndDate.toString());
            agentInput.put("maximumTotalDays", 90);
            Map<String, Object> generationRequirements = mapValue(agentInput.get("generationRequirements"));
            generationRequirements.put("allowEndDateAdjustment", true);
            generationRequirements.put("returnEndDate", true);
            generationRequirements.put("maximumEndDate", maximumEndDate.toString());
            generationRequirements.put("maximumTotalDays", 90);
            generationRequirements.put(
                    "scheduleAdjustmentRule",
                    "若用户要求延期，可延长 endDate，并为 startDate 至新 endDate 的每一天返回且仅返回一条计划"
            );
            agentInput.put("generationRequirements", generationRequirements);
            agentInput.put("preservationRules", List.of(
                    "lockedDates 对应的计划不得修改",
                    "保留已完成进度、反馈、笔记和错题",
                    "只调整尚未开始的计划，日期必须连续且覆盖 startDate 至本次返回的 endDate",
                    "总周期不得超过 90 天，且 endDate 不得晚于 maximumEndDate"
            ));
        }
        try {
            DailyPlanAgentResultVO result = dailyPlanAgentClient.generate(
                    requestId,
                    agentInput,
                    path.getCourseName(),
                    courseVersion
            );
            if (updateMode) {
                mergePreservedPlansIntoAgentResult(result, existingPlans, feedbackByPlanId);
            }
            ensureGeneratedDailyPlanQuality(
                    task, path, milestones, result, previousLifecyclePlans, lockedPlanDates
            );
            validateDailyPlanAgentResult(task, path, milestones, result, updateMode);
            if (updateMode && requestsDeadlineExtension(adjustmentInstruction)
                    && !result.getEndDate().isAfter(path.getEndDate())) {
                throw new BusinessException(
                        ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                        "每日计划智能体未按延期诉求给出更晚的结束日期"
                );
            }
            return result;
        } catch (BusinessException e) {
            if (e.getCode() != ErrorCode.AGENT_RESPONSE_ERROR.getCode()) {
                throw e;
            }
            if (updateMode && requestsDeadlineExtension(adjustmentInstruction)) {
                throw new BusinessException(
                        ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                        "延期后的每日计划生成失败，请重新调整延期天数后再试：" + e.getMessage()
                );
            }
            log.warn("每日计划智能体结果未通过校验，切换保底计划：requestId={}, reason={}", requestId, e.getMessage());
            DailyPlanAgentResultVO fallback = buildFallbackDailyPlanResult(task, path, milestones);
            if (updateMode) {
                mergePreservedPlansIntoAgentResult(fallback, existingPlans, feedbackByPlanId);
            }
            ensureGeneratedDailyPlanQuality(
                    task, path, milestones, fallback, previousLifecyclePlans, lockedPlanDates
            );
            validateDailyPlanAgentResult(task, path, milestones, fallback, updateMode);
            return fallback;
        }
    }

    private void mergePreservedPlansIntoAgentResult(
            DailyPlanAgentResultVO result,
            List<DailyPlan> existingPlans,
            Map<String, DailyPlanFeedback> feedbackByPlanId
    ) {
        if (result == null) {
            return;
        }
        Map<LocalDate, PathAgentResultVO.DailyPlanItem> byDate = new LinkedHashMap<>();
        if (result.getDailyPlans() != null) {
            for (PathAgentResultVO.DailyPlanItem item : result.getDailyPlans()) {
                if (item != null && item.getDate() != null) {
                    byDate.put(item.getDate(), item);
                }
            }
        }
        for (DailyPlan existing : existingPlans) {
            DailyPlanFeedback feedback = feedbackByPlanId.get(existing.getDailyPlanId());
            if (!shouldPreserveDailyPlan(existing, feedback) || existing.getPlanDate() == null) {
                continue;
            }
            PathAgentResultVO.DailyPlanItem retained = objectMapper.convertValue(
                    toDailyPlanMap(existing, feedback),
                    PathAgentResultVO.DailyPlanItem.class
            );
            byDate.put(existing.getPlanDate(), retained);
        }
        result.setDailyPlans(byDate.values().stream()
                .sorted(Comparator.comparing(PathAgentResultVO.DailyPlanItem::getDate))
                .toList());
    }

    private DailyPlanAgentResultVO buildFallbackDailyPlanResult(
            StageTask task,
            LearningPath path,
            List<LearningPathMilestone> milestones
    ) {
        List<LearningPathMilestone> sortedMilestones = new ArrayList<>(milestones == null ? List.of() : milestones);
        sortedMilestones.sort(Comparator.comparing(LearningPathMilestone::getPlanDate));

        List<PathAgentResultVO.DailyPlanItem> plans = new ArrayList<>();
        LocalDate lifecycleStart = task != null && task.getPathStartDate() != null
                ? task.getPathStartDate()
                : path.getStartDate();
        LocalDate date = path.getStartDate();
        while (!date.isAfter(path.getEndDate())) {
            LearningPathMilestone milestone = findMilestoneForDate(sortedMilestones, date);
            int milestoneIndex = milestone == null ? -1 : sortedMilestones.indexOf(milestone);
            LocalDate phaseStartDate = milestoneIndex > 0
                    ? sortedMilestones.get(milestoneIndex - 1).getPlanDate().plusDays(1)
                    : path.getStartDate();
            LocalDate phaseEndDate = milestone != null && milestone.getPlanDate() != null
                    ? milestone.getPlanDate()
                    : path.getEndDate();
            int phaseDay = Math.max(1, (int) ChronoUnit.DAYS.between(phaseStartDate, date) + 1);
            int phaseDays = Math.max(phaseDay, (int) ChronoUnit.DAYS.between(phaseStartDate, phaseEndDate) + 1);
            int lifecycleDayIndex = Math.max(
                    1,
                    (int) ChronoUnit.DAYS.between(lifecycleStart, date) + 1
            );
            plans.add(buildFallbackDailyPlanItem(
                    date,
                    milestone,
                    lifecycleDayIndex,
                    phaseDay,
                    phaseDays
            ));
            date = date.plusDays(1);
        }

        DailyPlanAgentResultVO result = new DailyPlanAgentResultVO();
        result.setSchemaVersion("fallback-v2");
        result.setIsValid(true);
        result.setMessage("每日计划智能体输出为空，已根据学习路径自动生成保底计划");
        result.setGenerationSummary("根据学习路径里程碑按理解、巩固、应用、复盘递进生成每日计划");
        result.setDailyPlans(plans);
        return result;
    }

    /**
     * 工作流配置可能仍按旧约束只返回一条任务，或跨日复用同一预期成果。
     * 在进入草稿和持久化前补齐最低内容质量，避免更新模式发生信息降级。
     */
    private void ensureGeneratedDailyPlanQuality(StageTask task,
                                                 LearningPath path,
                                                 List<LearningPathMilestone> milestones,
                                                 DailyPlanAgentResultVO result,
                                                 List<DailyPlan> previousLifecyclePlans,
                                                 Set<LocalDate> lockedPlanDates) {
        if (result == null || result.getDailyPlans() == null) {
            return;
        }
        LocalDate lifecycleStart = task != null && task.getPathStartDate() != null
                ? task.getPathStartDate()
                : path.getStartDate();
        Set<String> seenTitleBodies = new HashSet<>();
        Set<String> seenKnowledgePoints = new HashSet<>();
        Set<String> seenTaskLists = new HashSet<>();
        Set<String> seenOutcomes = new HashSet<>();
        for (DailyPlan previous : previousLifecyclePlans == null ? List.<DailyPlan>of() : previousLifecyclePlans) {
            PathAgentResultVO.DailyPlanItem item = objectMapper.convertValue(
                    toDailyPlanMap(previous, null), PathAgentResultVO.DailyPlanItem.class
            );
            registerDailyPlanSignatures(
                    item, seenTitleBodies, seenKnowledgePoints, seenTaskLists, seenOutcomes
            );
        }
        List<PathAgentResultVO.DailyPlanItem> plans = result.getDailyPlans().stream()
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(
                        PathAgentResultVO.DailyPlanItem::getDate,
                        Comparator.nullsLast(Comparator.naturalOrder())
                ))
                .toList();
        for (int index = 0; index < plans.size(); index++) {
            PathAgentResultVO.DailyPlanItem item = plans.get(index);
            int dayIndex = item.getDate() == null
                    ? index + 1
                    : Math.max(1, (int) ChronoUnit.DAYS.between(lifecycleStart, item.getDate()) + 1);
            String dailyFocus = dailyFocusLabel(dayIndex);
            boolean locked = item.getDate() != null
                    && lockedPlanDates != null
                    && lockedPlanDates.contains(item.getDate());
            if (locked) {
                registerDailyPlanSignatures(
                        item, seenTitleBodies, seenKnowledgePoints, seenTaskLists, seenOutcomes
                );
                continue;
            }

            String topic = StringUtils.hasText(item.getKnowledgePoint())
                    ? item.getKnowledgePoint().trim()
                    : StringUtils.hasText(item.getTitle())
                            ? stripDayTitlePrefix(item.getTitle())
                            : "当天知识点";
            if (!seenKnowledgePoints.add(normalizePlanContent(topic))) {
                topic = topic + " · " + dailyFocus;
                int suffix = 2;
                while (!seenKnowledgePoints.add(normalizePlanContent(topic))) {
                    topic = stripDailyFocusSuffix(topic) + " · " + dailyFocus + " " + suffix++;
                }
            }
            item.setKnowledgePoint(topic);

            String titleBody = stripDayTitlePrefix(item.getTitle());
            if (!StringUtils.hasText(titleBody)) {
                titleBody = topic;
            }
            if (!seenTitleBodies.add(normalizePlanContent(titleBody))) {
                titleBody = titleBody + " · " + dailyFocus;
                int suffix = 2;
                while (!seenTitleBodies.add(normalizePlanContent(titleBody))) {
                    titleBody = stripDailyFocusSuffix(titleBody) + " · " + dailyFocus + " " + suffix++;
                }
            }
            item.setTitle("第 " + dayIndex + " 天：" + titleBody);

            List<PathAgentResultVO.Task> tasks = new ArrayList<>(
                    item.getTasks() == null ? List.of() : item.getTasks().stream()
                            .filter(Objects::nonNull)
                            .toList()
            );
            while (tasks.size() < MIN_TASKS_PER_DAY) {
                PathAgentResultVO.Task supplemental = new PathAgentResultVO.Task();
                if (tasks.isEmpty()) {
                    supplemental.setType("exercise");
                    supplemental.setTitle("完成针对性练习：" + topic);
                    supplemental.setDescription("通过对应练习检验当天理解，记录错误原因和待加强步骤");
                    supplemental.setEstimatedMinutes(25);
                } else {
                    supplemental.setType("reflection");
                    supplemental.setTitle("复盘并输出：" + topic);
                    supplemental.setDescription("整理当天关键结论、易错点和下一步练习方向，形成可复用的学习记录");
                    supplemental.setEstimatedMinutes(15);
                }
                tasks.add(supplemental);
            }
            String taskListSignature = dailyTaskListSignature(tasks);
            if (!seenTaskLists.add(taskListSignature)) {
                for (PathAgentResultVO.Task dailyTask : tasks) {
                    dailyTask.setTitle(dailyFocus + "：" + dailyTask.getTitle());
                    dailyTask.setDescription(
                            dailyTask.getDescription() + "；本日重点聚焦“" + dailyFocus + "”并形成独立学习记录"
                    );
                }
                taskListSignature = dailyTaskListSignature(tasks);
                seenTaskLists.add(taskListSignature);
            }
            item.setTasks(tasks);

            String outcome = StringUtils.hasText(item.getExpectedOutcome())
                    ? item.getExpectedOutcome().trim()
                    : "";
            if (!StringUtils.hasText(outcome) || !seenOutcomes.add(outcome)) {
                outcome = "第 " + dayIndex + " 天完成「" + topic
                        + "」后，能够独立梳理核心要点并完成对应练习";
                item.setExpectedOutcome(outcome);
                seenOutcomes.add(outcome);
            } else if (outcome.matches("^第\\s*\\d+\\s*天.*")) {
                item.setExpectedOutcome(outcome.replaceFirst(
                        "^第\\s*\\d+\\s*天", "第 " + dayIndex + " 天"
                ));
            }
        }
    }

    private void registerDailyPlanSignatures(PathAgentResultVO.DailyPlanItem item,
                                             Set<String> titleBodies,
                                             Set<String> knowledgePoints,
                                             Set<String> taskLists,
                                             Set<String> outcomes) {
        if (item == null) {
            return;
        }
        titleBodies.add(normalizePlanContent(stripDayTitlePrefix(item.getTitle())));
        knowledgePoints.add(normalizePlanContent(item.getKnowledgePoint()));
        taskLists.add(dailyTaskListSignature(item.getTasks()));
        if (StringUtils.hasText(item.getExpectedOutcome())) {
            outcomes.add(item.getExpectedOutcome().trim());
        }
    }

    private String stripDayTitlePrefix(String title) {
        String value = nullToEmpty(title).trim();
        return value.replaceFirst("^第\\s*\\d+\\s*天\\s*[：:·\\-—]?\\s*", "").trim();
    }

    private String stripDailyFocusSuffix(String value) {
        return nullToEmpty(value).replaceFirst("\\s*·\\s*[^·]+$", "").trim();
    }

    private String dailyTaskListSignature(List<PathAgentResultVO.Task> tasks) {
        if (tasks == null) {
            return "";
        }
        return tasks.stream()
                .filter(Objects::nonNull)
                .map(this::dailyTaskSignature)
                .sorted()
                .collect(Collectors.joining("||"));
    }

    private String dailyFocusLabel(int dayIndex) {
        int normalizedIndex = Math.max(1, dayIndex) - 1;
        String label = DAILY_FOCUS_LABELS.get(normalizedIndex % DAILY_FOCUS_LABELS.size());
        int round = normalizedIndex / DAILY_FOCUS_LABELS.size() + 1;
        return round == 1 ? label : label + "·第" + round + "轮";
    }

    private LearningPathMilestone findMilestoneForDate(
            List<LearningPathMilestone> milestones,
            LocalDate date
    ) {
        if (milestones == null || milestones.isEmpty()) {
            return null;
        }
        for (LearningPathMilestone milestone : milestones) {
            if (milestone.getPlanDate() != null && !milestone.getPlanDate().isBefore(date)) {
                return milestone;
            }
        }
        return milestones.get(milestones.size() - 1);
    }

    private PathAgentResultVO.DailyPlanItem buildFallbackDailyPlanItem(
            LocalDate date,
            LearningPathMilestone milestone,
            int dayIndex,
            int phaseDay,
            int phaseDays
    ) {
        String topic = milestone == null || !StringUtils.hasText(milestone.getTitle())
                ? "阶段知识点"
                : milestone.getTitle();
        String target = milestone == null || !StringUtils.hasText(milestone.getTarget())
                ? "完成当天学习任务并整理关键知识"
                : milestone.getTarget();
        int progressionStage = fallbackProgressionStage(phaseDay, phaseDays);
        String dailyFocus = dailyFocusLabel(dayIndex);
        String focusTopic = topic + " · " + dailyFocus;
        String phasePosition = "阶段第 " + phaseDay + "/" + phaseDays + " 天";
        String stageName;
        List<PathAgentResultVO.Task> tasks;
        String resourceType;
        switch (progressionStage) {
            case 0 -> {
                stageName = "基础理解";
                resourceType = "mindmap";
                tasks = List.of(
                        fallbackTask("reading", "梳理知识框架：" + focusTopic,
                                phasePosition + "，提取核心概念、前置条件与知识关系", 25),
                        fallbackTask("lecture", "辨析概念边界：" + focusTopic,
                                "用正例与反例区分易混概念，写出各自的适用条件", 20),
                        fallbackTask("exercise", "完成基础检验：" + focusTopic,
                                "完成基础题并标记仍不确定的概念，为下一天训练确定重点", 15)
                );
            }
            case 1 -> {
                stageName = "巩固训练";
                resourceType = "question";
                tasks = List.of(
                        fallbackTask("review", "定位薄弱环节：" + focusTopic,
                                phasePosition + "，回顾前序记录并确定本轮训练重点", 15),
                        fallbackTask("exercise", "完成专项训练：" + focusTopic,
                                "围绕薄弱点完成分层练习，记录每类题目的关键步骤", 30),
                        fallbackTask("reflection", "整理错因与方法：" + focusTopic,
                                "归纳本轮练习的错误类型，并形成可复用的解题检查表", 15)
                );
            }
            case 2 -> {
                stageName = "综合应用";
                resourceType = "case";
                tasks = List.of(
                        fallbackTask("project", "解决综合情境：" + focusTopic,
                                phasePosition + "，把多个知识点组合用于一个完整问题", 25),
                        fallbackTask("exercise", "完成变式训练：" + focusTopic,
                                "改变条件或问题形式，验证方法在不同情境下是否仍然适用", 25),
                        fallbackTask("reflection", "讲解迁移思路：" + focusTopic,
                                "用自己的语言说明解题依据、关键步骤和可迁移的方法", 10)
                );
            }
            default -> {
                stageName = "阶段复盘";
                resourceType = "doc";
                tasks = List.of(
                        fallbackTask("review", "回顾阶段知识：" + focusTopic,
                                phasePosition + "，串联本阶段概念、方法与典型问题", 20),
                        fallbackTask("exercise", "完成阶段测验：" + focusTopic,
                                "在不查看资料的情况下完成综合检测并核对薄弱项", 25),
                        fallbackTask("reflection", "输出阶段复盘：" + focusTopic,
                                "总结已掌握内容、遗留问题及下一阶段需要优先改进的事项", 15)
                );
            }
        }

        PathAgentResultVO.ResourceSuggestion resource = new PathAgentResultVO.ResourceSuggestion();
        resource.setType(resourceType);
        resource.setTopic(stageName + "：" + focusTopic);

        PathAgentResultVO.DailyPlanItem item = new PathAgentResultVO.DailyPlanItem();
        item.setDate(date);
        item.setMilestoneKey(milestone == null ? null : milestone.getClientKey());
        item.setTitle("第 " + dayIndex + " 天：" + focusTopic + " · " + stageName);
        item.setKnowledgePoint(focusTopic);
        item.setTasks(tasks);
        item.setExpectedOutcome(
                "第 " + dayIndex + " 天完成「" + focusTopic + "」的" + stageName + "后，能够" + target
        );
        item.setResourceSuggestions(List.of(resource));
        return item;
    }

    private int fallbackProgressionStage(int phaseDay, int phaseDays) {
        if (phaseDays <= 1) {
            return 0;
        }
        double progress = (double) (phaseDay - 1) / (phaseDays - 1);
        if (progress < 0.25) {
            return 0;
        }
        if (progress < 0.6) {
            return 1;
        }
        if (progress < 0.85) {
            return 2;
        }
        return 3;
    }

    private PathAgentResultVO.Task fallbackTask(
            String type,
            String title,
            String description,
            int estimatedMinutes
    ) {
        PathAgentResultVO.Task task = new PathAgentResultVO.Task();
        task.setType(type);
        task.setTitle(title);
        task.setDescription(description);
        task.setEstimatedMinutes(estimatedMinutes);
        return task;
    }

    private DailyPlanSaveResult validateAndSaveDailyPlans(StageTask task,
                                                          LearningPath path,
                                                          List<LearningPathMilestone> milestones,
                                                          DailyPlanAgentResultVO result,
                                                          boolean updateMode) {
        LocalDate endDate = validateDailyPlanAgentResult(task, path, milestones, result, updateMode);
        return saveDailyPlans(path, milestones, result.getDailyPlans(), updateMode, endDate);
    }

    private LocalDate resolveDailyPlanEndDate(StageTask task,
                                              LearningPath path,
                                              DailyPlanAgentResultVO result,
                                              boolean updateMode, Set<LocalDate> restDates) {
        if (result == null || result.getDailyPlans() == null || result.getDailyPlans().isEmpty()) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "每日计划不能为空");
        }
        LocalDate inferredEndDate = result.getDailyPlans().stream()
                .filter(Objects::nonNull)
                .map(PathAgentResultVO.DailyPlanItem::getDate)
                .filter(Objects::nonNull)
                .max(LocalDate::compareTo)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "每日计划缺少有效日期"
                ));
        LocalDate endDate = result.getEndDate() == null ? inferredEndDate : result.getEndDate();
        if (endDate.isBefore(inferredEndDate) || inferredEndDate.plusDays(1).datesUntil(endDate.plusDays(1))
                .anyMatch(date -> !restDates.contains(date))) {
            throw new BusinessException(
                    ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                    "每日计划 endDate 必须与最后一天计划日期一致"
            );
        }
        if (!updateMode && !endDate.equals(path.getEndDate())) {
            throw new BusinessException(
                    ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                    "首次生成每日计划时不能修改学习路径周期"
            );
        }
        if (inferredEndDate.isBefore(path.getStartDate())) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "每日计划结束日期不能早于开始日期");
        }

        LocalDate lifecycleStart = task != null && task.getPathStartDate() != null
                ? task.getPathStartDate()
                : path.getStartDate();
        int lifecycleDays = calculateInclusiveDays(lifecycleStart, endDate);
        if (lifecycleDays < 1 || lifecycleDays > 90) {
            throw new BusinessException(
                    ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                    "调整后的学习周期必须在 1 至 90 天内"
            );
        }

        result.setEndDate(endDate);
        result.setPlannedDays(calculateInclusiveDays(path.getStartDate(), endDate));
        return endDate;
    }

    private void applyDailyPlanScheduleChange(StageTask task,
                                              LearningPath path,
                                              List<LearningPathMilestone> milestones,
                                              LocalDate endDate) {
        if (endDate == null || endDate.equals(path.getEndDate())) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        path.setEndDate(endDate);
        path.setPlannedDays(calculateInclusiveDays(path.getStartDate(), endDate));
        path.setUpdateTime(now);
        learningPathMapper.updateById(path);

        if (milestones != null) {
            for (LearningPathMilestone milestone : milestones) {
                if (!"finish".equals(milestone.getType())) {
                    continue;
                }
                milestone.setPlanDate(endDate);
                milestone.setUpdateTime(now);
                milestoneMapper.updateById(milestone);
            }
        }

        LocalDate lifecycleStart = task.getPathStartDate() == null
                ? path.getStartDate()
                : task.getPathStartDate();
        task.setPathEndDate(endDate);
        task.setPlannedDays(calculateInclusiveDays(lifecycleStart, endDate));
        task.setUpdateTime(now);
        stageTaskMapper.updateById(task);
    }

    private boolean requestsDeadlineExtension(String instruction) {
        if (!StringUtils.hasText(instruction)) {
            return false;
        }
        String normalized = instruction.replaceAll("\\s+", "");
        return normalized.contains("延期")
                || normalized.contains("延长")
                || normalized.contains("顺延")
                || normalized.contains("推迟")
                || normalized.contains("推后")
                || normalized.matches(".*(?:增加|加|多)[0-9一二三四五六七八九十两]+天.*");
    }

    private LocalDate validateDailyPlanAgentResult(StageTask task,
                                                   LearningPath path,
                                                   List<LearningPathMilestone> milestones,
                                                   DailyPlanAgentResultVO result,
                                                   boolean updateMode) {
        return validateDailyPlanAgentResult(task, path, milestones, result, updateMode, Set.of());
    }

    private LocalDate validateDailyPlanAgentResult(StageTask task, LearningPath path,
                                                   List<LearningPathMilestone> milestones, DailyPlanAgentResultVO result,
                                                   boolean updateMode, Set<LocalDate> restDates) {
        if (result == null) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "每日计划智能体结果为空");
        }
        if (Boolean.FALSE.equals(result.getIsValid())) {
            throw new BusinessException(
                    ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                    StringUtils.hasText(result.getMessage()) ? result.getMessage() : "每日计划智能体校验失败"
            );
        }

        List<PathAgentResultVO.Milestone> validationMilestones = milestones.stream().map(milestone -> {
            PathAgentResultVO.Milestone item = new PathAgentResultVO.Milestone();
            item.setClientKey(milestone.getClientKey());
            item.setType(milestone.getType());
            item.setTitle(milestone.getTitle());
            item.setTarget(milestone.getTarget());
            item.setPlanDate(milestone.getPlanDate());
            return item;
        }).toList();
        LocalDate endDate = resolveDailyPlanEndDate(task, path, result, updateMode, restDates);
        validateDailyPlans(
                result.getDailyPlans(),
                validationMilestones,
                path.getStartDate(),
                endDate,
                restDates
        );
        return endDate;
    }

    private DailyPlanSaveResult saveDailyPlans(LearningPath path,
                                               List<LearningPathMilestone> milestones,
                                               List<PathAgentResultVO.DailyPlanItem> plans,
                                               boolean updateMode,
                                               LocalDate endDate) {
        List<DailyPlan> oldPlans = dailyPlanMapper.selectList(
                new LambdaQueryWrapper<DailyPlan>().eq(DailyPlan::getPathId, path.getPathId())
        );
        Map<LocalDate, DailyPlan> oldPlanByDate = new HashMap<>();
        for (DailyPlan oldPlan : oldPlans) {
            if (oldPlan.getPlanDate() != null) {
                oldPlanByDate.put(oldPlan.getPlanDate(), oldPlan);
            }
        }
        Map<String, DailyPlanFeedback> feedbackByPlanId = updateMode
                ? findLatestFeedbackMap(oldPlans, path.getUserId())
                : Map.of();
        if (!updateMode) {
            List<String> oldPlanIds = oldPlans.stream().map(DailyPlan::getDailyPlanId).toList();
            if (!oldPlanIds.isEmpty()) {
                feedbackMapper.delete(
                        new LambdaQueryWrapper<DailyPlanFeedback>()
                                .in(DailyPlanFeedback::getDailyPlanId, oldPlanIds)
                );
            }
            dailyPlanMapper.delete(
                    new LambdaQueryWrapper<DailyPlan>().eq(DailyPlan::getPathId, path.getPathId())
            );
            oldPlanByDate.clear();
        }
        Map<String, String> milestoneIdByClientKey = new HashMap<>();
        for (LearningPathMilestone milestone : milestones) {
            milestoneIdByClientKey.put(milestone.getClientKey(), milestone.getMilestoneId());
        }

        List<PathAgentResultVO.DailyPlanItem> sortedPlans = new ArrayList<>(plans);
        sortedPlans.sort(Comparator.comparing(PathAgentResultVO.DailyPlanItem::getDate));
        Set<LocalDate> plannedDates = sortedPlans.stream()
                .map(PathAgentResultVO.DailyPlanItem::getDate)
                .collect(Collectors.toSet());
        LocalDateTime now = LocalDateTime.now();
        List<String> retainedPlanIds = new ArrayList<>();
        List<String> replannedPlanIds = new ArrayList<>();
        for (int i = 0; i < sortedPlans.size(); i++) {
            PathAgentResultVO.DailyPlanItem item = sortedPlans.get(i);
            DailyPlan plan = oldPlanByDate.get(item.getDate());
            String milestoneId = milestoneIdByClientKey.get(item.getMilestoneKey());
            if (updateMode && plan != null && shouldPreserveDailyPlan(
                    plan, feedbackByPlanId.get(plan.getDailyPlanId())
            )) {
                retainedPlanIds.add(plan.getDailyPlanId());
                continue;
            }
            String tasksJson = toJson(item.getTasks());
            String resourcesJson = toJson(item.getResourceSuggestions());
            String detailsJson = item.getDayDetail() == null ? null : toJson(item.getDayDetail());
            if (updateMode && plan != null && sameDailyPlan(plan, item, milestoneId, i, tasksJson, resourcesJson)
                    && samePlanJson(plan.getDetailsJson(), detailsJson)) {
                retainedPlanIds.add(plan.getDailyPlanId());
                continue;
            }
            boolean isNewPlan = plan == null;
            if (isNewPlan) {
                plan = new DailyPlan();
                plan.setDailyPlanId(generateId("DAY"));
                plan.setPathId(path.getPathId());
                plan.setCreateTime(now);
            }
            plan.setMilestoneId(milestoneId);
            plan.setPlanDate(item.getDate());
            plan.setTitle(item.getTitle());
            plan.setKnowledgePoint(item.getKnowledgePoint());
            plan.setTasks(tasksJson);
            plan.setEstimatedMinutes(item.getEstimatedMinutes());
            plan.setExpectedOutcome(item.getExpectedOutcome());
            plan.setResourceSuggestions(resourcesJson);
            plan.setDetailsJson(detailsJson);
            plan.setStatus("todo");
            plan.setSortOrder(i);
            plan.setUpdateTime(now);
            if (isNewPlan) {
                dailyPlanMapper.insert(plan);
            } else {
                dailyPlanMapper.updateById(plan);
            }
            replannedPlanIds.add(plan.getDailyPlanId());
        }
        if (updateMode) {
            for (DailyPlan oldPlan : oldPlans) {
                if (oldPlan.getPlanDate() == null || plannedDates.contains(oldPlan.getPlanDate())) {
                    continue;
                }
                DailyPlanFeedback feedback = feedbackByPlanId.get(oldPlan.getDailyPlanId());
                if (shouldPreserveDailyPlan(oldPlan, feedback)) {
                    throw new BusinessException(
                            ErrorCode.OPERATION_ERROR.getCode(),
                            "调整草稿遗漏了已开始或已有反馈的计划，请重新生成"
                    );
                }
                feedbackMapper.delete(
                        new LambdaQueryWrapper<DailyPlanFeedback>()
                                .eq(DailyPlanFeedback::getDailyPlanId, oldPlan.getDailyPlanId())
                );
                dailyPlanMapper.deleteById(oldPlan.getDailyPlanId());
            }
        }
        return new DailyPlanSaveResult(retainedPlanIds, replannedPlanIds, endDate);
    }

    private boolean sameDailyPlan(DailyPlan old, PathAgentResultVO.DailyPlanItem proposed, String milestoneId,
                                  int sortOrder, String tasksJson, String resourcesJson) {
        return "todo".equals(old.getStatus()) && Objects.equals(old.getSortOrder(), sortOrder)
                && Objects.equals(old.getMilestoneId(), milestoneId) && Objects.equals(old.getTitle(), proposed.getTitle())
                && Objects.equals(old.getKnowledgePoint(), proposed.getKnowledgePoint())
                && Objects.equals(old.getExpectedOutcome(), proposed.getExpectedOutcome())
                && Objects.equals(old.getEstimatedMinutes(), proposed.getEstimatedMinutes())
                && samePlanJson(old.getTasks(), tasksJson) && samePlanJson(old.getResourceSuggestions(), resourcesJson);
    }

    private boolean samePlanJson(String previous, String next) {
        if (Objects.equals(previous, next)) return true;
        if (previous == null || next == null) return false;
        try {
            return objectMapper.readTree(previous).equals(objectMapper.readTree(next));
        } catch (JsonProcessingException malformed) {
            return false;
        }
    }

    private void persistDailyPlanAdjustment(LearningPath path,
                                            DailyPlanSaveResult saveResult,
                                            boolean updateMode,
                                            Map<String, Object> sourcePayload) {
        Map<String, Object> audit = readPathAudit(path.getRawAgentResult());
        if (audit.isEmpty() && StringUtils.hasText(path.getRawAgentResult())) {
            audit.put("legacyAgentResult", path.getRawAgentResult());
        }
        Map<String, Object> adjustment = new LinkedHashMap<>();
        adjustment.put("operation", updateMode ? "update" : "build");
        adjustment.put("changeBoundaryDate", LocalDate.now().toString());
        adjustment.put("retainedPlanIds", saveResult.retainedPlanIds());
        adjustment.put("replannedPlanIds", saveResult.replannedPlanIds());
        adjustment.put("endDate", toDateString(saveResult.endDate()));
        if (sourcePayload != null) {
            for (String key : List.of(
                    "adjustmentInstruction", "profileLinkedAdjustment", "sourceProfileVersionId",
                    "generationSource", "modelEnhancement"
            )) {
                if (sourcePayload.containsKey(key)) {
                    adjustment.put(key, sourcePayload.get(key));
                }
            }
        }
        adjustment.put("recordedAt", LocalDateTime.now().toString());
        audit.put("lastDailyPlanAdjustment", adjustment);
        path.setRawAgentResult(toJson(audit));
        path.setUpdateTime(LocalDateTime.now());
        learningPathMapper.updateById(path);
    }

    private record DailyPlanSaveResult(List<String> retainedPlanIds,
                                       List<String> replannedPlanIds,
                                       LocalDate endDate) {
    }

    private boolean shouldPreserveDailyPlan(DailyPlan plan, DailyPlanFeedback feedback) {
        return DailyPlanProtection.mustPreserve(plan, feedback, DailyPlanProtection.today());
    }

    private StageTask findOwnedTask(String taskId, String userId) {
        if (!StringUtils.hasText(taskId)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请选择阶段任务");
        }
        StageTask task = stageTaskMapper.selectOne(
                new LambdaQueryWrapper<StageTask>()
                        .eq(StageTask::getTaskId, taskId)
                        .eq(StageTask::getUserId, userId)
                        .last("LIMIT 1")
        );
        if (task == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "阶段任务不存在");
        }
        return task;
    }

    private StageTask findOwnedTaskForUpdate(String taskId, String userId) {
        if (!StringUtils.hasText(taskId)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请选择阶段任务");
        }
        StageTask task = stageTaskMapper.selectOne(
                new LambdaQueryWrapper<StageTask>()
                        .eq(StageTask::getTaskId, taskId)
                        .eq(StageTask::getUserId, userId)
                        .last("LIMIT 1 FOR UPDATE")
        );
        if (task == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "阶段任务不存在");
        }
        return task;
    }

    private void requireActiveTask(StageTask task) {
        if (task == null || !"active".equals(task.getStatus())
                || (task.getPathEndDate() != null && task.getPathEndDate().isBefore(LocalDate.now()))) {
            throw new BusinessException(
                    ErrorCode.OPERATION_ERROR.getCode(),
                    "历史或已结束的阶段任务不能调整，请新建阶段任务"
            );
        }
    }

    private String metadataText(Map<String, Object> payload, String key) {
        if (payload == null || !payload.containsKey(key) || payload.get(key) == null) {
            return "";
        }
        return String.valueOf(payload.get(key)).trim();
    }

    private String toRevision(LocalDateTime time) {
        return time == null ? "" : time.toString();
    }

    private DailyPlanFeedback findLatestFeedback(String dailyPlanId, String userId) {
        return feedbackMapper.selectOne(
                new LambdaQueryWrapper<DailyPlanFeedback>()
                        .eq(DailyPlanFeedback::getDailyPlanId, dailyPlanId)
                        .eq(DailyPlanFeedback::getUserId, userId)
                        .orderByDesc(DailyPlanFeedback::getUpdateTime)
                        .last("LIMIT 1")
        );
    }

    private Map<String, DailyPlanFeedback> findLatestFeedbackMap(List<DailyPlan> dailyPlans, String userId) {
        Map<String, DailyPlanFeedback> result = new HashMap<>();
        if (dailyPlans == null || dailyPlans.isEmpty()) {
            return result;
        }

        List<String> planIds = dailyPlans.stream().map(DailyPlan::getDailyPlanId).toList();
        List<DailyPlanFeedback> feedbackList = feedbackMapper.selectList(
                new LambdaQueryWrapper<DailyPlanFeedback>()
                        .eq(DailyPlanFeedback::getUserId, userId)
                        .in(DailyPlanFeedback::getDailyPlanId, planIds)
                        .orderByDesc(DailyPlanFeedback::getUpdateTime)
        );

        if (feedbackList == null) {
            return result;
        }

        for (DailyPlanFeedback feedback : feedbackList) {
            result.putIfAbsent(feedback.getDailyPlanId(), feedback);
        }
        return result;
    }

    private Map<String, Object> toMilestoneMap(LearningPathMilestone milestone) {
        Map<String, Object> data = new LinkedHashMap<>();

        data.put("milestoneId", milestone.getMilestoneId());
        data.put("type", milestone.getType());
        data.put("title", milestone.getTitle());
        data.put("target", milestone.getTarget());
        if (milestone.getDetailsJson() != null) data.put("detail", readPathAudit(milestone.getDetailsJson()));
        data.put("planDate", toDateString(milestone.getPlanDate()));
        data.put("color", milestone.getColor());
        data.put("sortOrder", milestone.getSortOrder());
        data.put("status", milestone.getStatus());

        return data;
    }

    private Map<String, Object> toDailyPlanMap(DailyPlan dailyPlan, DailyPlanFeedback feedback) {
        Map<String, Object> data = new LinkedHashMap<>();

        if (dailyPlan == null) {
            data.put("dailyPlanId", null);
            data.put("date", "");
            data.put("title", "暂无每日计划");
            data.put("knowledgePoint", "");
            data.put("tasks", new ArrayList<>());
            data.put("estimatedMinutes", 0);
            data.put("expectedOutcome", "");
            data.put("resourceSuggestions", new ArrayList<>());
            data.put("status", "todo");
            data.put("completionRate", 0);
            data.put("completedTaskIndexes", new ArrayList<>());
            data.put("quality", "");
            data.put("difficulty", "");
            data.put("actualMinutes", 0);
            data.put("feedback", "");
            data.put("completedAt", null);
            data.put("feedbackId", null);
            return data;
        }

        data.put("dailyPlanId", dailyPlan.getDailyPlanId());
        data.put("milestoneId", dailyPlan.getMilestoneId());
        data.put("date", toDateString(dailyPlan.getPlanDate()));
        data.put("title", dailyPlan.getTitle());
        data.put("knowledgePoint", dailyPlan.getKnowledgePoint());
        data.put("tasks", parseTasks(dailyPlan.getTasks()));
        data.put("estimatedMinutes", dailyPlan.getEstimatedMinutes());
        data.put("expectedOutcome", nullToEmpty(dailyPlan.getExpectedOutcome()));
        data.put("resourceSuggestions", parseJsonArray(dailyPlan.getResourceSuggestions()));
        if (dailyPlan.getDetailsJson() != null) {
            var detail = new LinkedHashMap<>(readPathAudit(dailyPlan.getDetailsJson()));
            if (detail.remove("studyGuide") != null) detail.put("studyGuideReady", true);
            data.put("dayDetail", detail);
        }
        data.put("status", dailyPlan.getStatus());
        data.put("completionRate", resolveCompletionRate(dailyPlan, feedback));
        data.put("completedTaskIndexes", feedback == null
                ? new ArrayList<>()
                : parseCompletedTaskIndexes(feedback.getCompletedTaskIndexes()));
        data.put("quality", feedback == null ? "" : nullToEmpty(feedback.getQuality()));
        data.put("difficulty", feedback == null ? "" : nullToEmpty(feedback.getDifficulty()));
        data.put("actualMinutes", feedback == null || feedback.getActualMinutes() == null
                ? 0
                : feedback.getActualMinutes());
        data.put("feedback", feedback == null ? "" : nullToEmpty(feedback.getFeedback()));
        data.put("completedAt", feedback == null || feedback.getCompletedAt() == null
                ? null
                : feedback.getCompletedAt().toString().replace("T", " "));
        data.put("feedbackId", feedback == null ? null : feedback.getFeedbackId());

        return data;
    }

    private Integer resolveCompletionRate(DailyPlan dailyPlan, DailyPlanFeedback feedback) {
        if (feedback != null && feedback.getCompletionRate() != null) {
            return feedback.getCompletionRate();
        }
        if ("done".equals(dailyPlan.getStatus())) {
            return 100;
        }
        return 0;
    }

    private List<Object> parseTasks(String tasksJson) {
        return parseJsonArray(tasksJson);
    }

    private List<Object> parseJsonArray(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<>();
        }

        try {
            return objectMapper.readValue(json, new TypeReference<List<Object>>() {});
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private List<String> parseStringList(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<>();
        }

        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private List<Integer> parseCompletedTaskIndexes(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<>();
        }

        try {
            return normalizeCompletedTaskIndexes(
                    objectMapper.readValue(json, new TypeReference<List<Integer>>() {}),
                    null
            );
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private List<Integer> normalizeCompletedTaskIndexes(List<Integer> indexes, DailyPlan dailyPlan) {
        if (indexes == null || indexes.isEmpty()) {
            return new ArrayList<>();
        }

        int taskCount = dailyPlan == null ? Integer.MAX_VALUE : parseTasks(dailyPlan.getTasks()).size();
        Set<Integer> seen = new HashSet<>();
        List<Integer> normalized = new ArrayList<>();
        for (Integer index : indexes) {
            if (index == null || index < 0 || index >= taskCount || !seen.add(index)) {
                continue;
            }
            normalized.add(index);
        }
        normalized.sort(Integer::compareTo);
        return normalized;
    }

    private String toJson(Object value) {
        try {
            if (value == null) {
                return "[]";
            }
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "学习路径数据序列化失败");
        }
    }

    private Map<String, Object> toMilestoneSummary(LearningPathMilestone milestone) {
        if (milestone == null) {
            return null;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("milestoneId", milestone.getMilestoneId());
        data.put("title", milestone.getTitle());
        data.put("target", milestone.getTarget());
        if (milestone.getDetailsJson() != null) data.put("detail", readPathAudit(milestone.getDetailsJson()));
        return data;
    }

    private List<Map<String, Object>> buildPhaseSummaries(
            LearningPath path,
            List<LearningPathMilestone> milestones
    ) {
        if (path == null || milestones == null || milestones.size() < 2) {
            return new ArrayList<>();
        }
        List<LearningPathMilestone> sorted = new ArrayList<>(milestones);
        sorted.sort(Comparator.comparing(LearningPathMilestone::getPlanDate));
        List<Map<String, Object>> phases = new ArrayList<>();
        for (int index = 1; index < sorted.size(); index++) {
            LearningPathMilestone previous = sorted.get(index - 1);
            LearningPathMilestone endpoint = sorted.get(index);
            LocalDate startDate = index == 1
                    ? path.getStartDate()
                    : previous.getPlanDate().plusDays(1);
            LocalDate endDate = endpoint.getPlanDate();
            if (startDate == null || endDate == null || startDate.isAfter(endDate)) {
                continue;
            }

            Map<String, Object> phase = new LinkedHashMap<>();
            phase.put("phaseNumber", index);
            phase.put("startDate", toDateString(startDate));
            phase.put("endDate", toDateString(endDate));
            phase.put("title", endpoint.getTitle());
            phase.put("target", endpoint.getTarget());
            phase.put("color", endpoint.getColor());
            phase.put("milestoneId", endpoint.getMilestoneId());
            phases.add(phase);
        }
        return phases;
    }

    private Map<String, Object> findCurrentPhase(List<Map<String, Object>> phases, LocalDate date) {
        if (phases == null || phases.isEmpty()) {
            return null;
        }
        for (Map<String, Object> phase : phases) {
            LocalDate startDate = LocalDate.parse(String.valueOf(phase.get("startDate")));
            LocalDate endDate = LocalDate.parse(String.valueOf(phase.get("endDate")));
            if (!date.isBefore(startDate) && !date.isAfter(endDate)) {
                return phase;
            }
        }
        return date.isBefore(LocalDate.parse(String.valueOf(phases.get(0).get("startDate"))))
                ? phases.get(0)
                : phases.get(phases.size() - 1);
    }

    private void validateFeedbackEnums(DailyPlanFeedbackDTO feedbackDTO) {
        Set<String> qualities = Set.of("", "great", "normal", "rough");
        Set<String> difficulties = Set.of("", "easy", "normal", "hard");
        if (!qualities.contains(nullToEmpty(feedbackDTO.getQuality()))) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "完成质量参数错误");
        }
        if (!difficulties.contains(nullToEmpty(feedbackDTO.getDifficulty()))) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "主观难度参数错误");
        }
    }

    private String resolvePlanStatus(Integer completionRate) {
        if (completionRate == null || completionRate <= 0) {
            return "todo";
        }
        if (completionRate >= 100) {
            return "done";
        }
        return "doing";
    }

    private String generateId(String prefix) {
        return prefix + UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 16)
                .toUpperCase();
    }

    private String generateRequestId() {
        return "REQ" + UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 16)
                .toUpperCase();
    }

    private String getCurrentUserId() {
        Map<String, Object> userMap = ThreadLocalUtil.get();
        if (userMap == null || userMap.get("id") == null) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "用户未登录");
        }
        return userMap.get("id").toString();
    }

    private String toDateString(LocalDate date) {
        return date == null ? "" : date.toString();
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
