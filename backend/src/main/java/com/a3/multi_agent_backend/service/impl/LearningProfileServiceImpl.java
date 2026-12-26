package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.mapper.DailyPlanFeedbackMapper;
import com.a3.multi_agent_backend.mapper.DailyPlanMapper;
import com.a3.multi_agent_backend.mapper.LearningProfileMapper;
import com.a3.multi_agent_backend.mapper.LearningProfileVersionMapper;
import com.a3.multi_agent_backend.mapper.LearningPathMapper;
import com.a3.multi_agent_backend.mapper.StageTaskMapper;
import com.a3.multi_agent_backend.mapper.UserMapper;
import com.a3.multi_agent_backend.model.dto.*;
import com.a3.multi_agent_backend.model.entity.DailyPlan;
import com.a3.multi_agent_backend.model.entity.DailyPlanFeedback;
import com.a3.multi_agent_backend.model.entity.LearningProfile;
import com.a3.multi_agent_backend.model.entity.LearningProfileVersion;
import com.a3.multi_agent_backend.model.entity.LearningPath;
import com.a3.multi_agent_backend.model.entity.StageTask;
import com.a3.multi_agent_backend.model.entity.User;
import com.a3.multi_agent_backend.model.vo.ProfileAgentCallResultVO;
import com.a3.multi_agent_backend.model.vo.ProfileAgentResultVO;
import com.a3.multi_agent_backend.service.LearningProfileService;
import com.a3.multi_agent_backend.service.agent.ProfileAgentClient;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Service
public class LearningProfileServiceImpl
        extends ServiceImpl<LearningProfileMapper, LearningProfile>
        implements LearningProfileService {

    public static final String PLANNING_ACTION_KEEP = "KEEP_CURRENT_PLAN";
    public static final String PLANNING_ACTION_REPLAN_PATH = "REPLAN_PATH";
    public static final String PLANNING_ACTION_REPLAN_DAILY_PLAN = "REPLAN_DAILY_PLAN";

    @Autowired
    private ProfileAgentClient profileAgentClient;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private StageTaskMapper stageTaskMapper;

    @Autowired
    private LearningProfileVersionMapper learningProfileVersionMapper;

    @Autowired
    private DailyPlanMapper dailyPlanMapper;

    @Autowired
    private DailyPlanFeedbackMapper dailyPlanFeedbackMapper;

    @Autowired
    private LearningPathMapper learningPathMapper;

    @Autowired
    private com.a3.multi_agent_backend.agent.planning.ProfilePlanningDetails profilePlanningDetails;

    private final ObjectMapper objectMapper = new ObjectMapper();

    //构建学习画像
    @Override
    public Map<String, Object> buildProfile(BuildProfileDTO buildProfileDTO) {
        // 1. 极其优雅：直接从私密口袋中掏出当前登录的 userId
        Map<String, Object> userMap = ThreadLocalUtil.get();
        String userId = userMap.get("id").toString();

        // 2. 校验前端输入
        if (buildProfileDTO == null || !StringUtils.hasText(buildProfileDTO.getInputText())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "用户输入内容不能为空");
        }

        // 3. 将用户自然语言和 Token 对应的基础资料一起交给画像智能体
        User currentUser = userMapper.selectById(userId);
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "用户不存在");
        }

        BuildProfileDTO agentRequest = new BuildProfileDTO();
        agentRequest.setInputText(buildProfileAgentInput(buildProfileDTO.getInputText().trim(), currentUser));
        ProfileAgentCallResultVO agentCallResult = profileAgentClient.buildProfile(agentRequest);

        // 4. 如果智能体需要继续追问，先不保存数据库，直接把问题返回给前端
        if (!agentCallResult.isFinished()) {
            return buildInterruptResponse(agentCallResult);
        }

        return buildDraftResponse(agentCallResult.getProfile());
    }

    //如果信息不全，补充信息
    @Override
    public Map<String, Object> resumeBuildProfile(ProfileResumeDTO resumeDTO) {
        // 1. 极其优雅：直接从私密口袋中掏出当前登录的 userId
        Map<String, Object> userMap = ThreadLocalUtil.get();
        String userId = userMap.get("id").toString();

        // 2. 校验补充回答
        if (resumeDTO == null
                || !StringUtils.hasText(resumeDTO.getEventId())
                || !StringUtils.hasText(resumeDTO.getAnswer())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请填写完整的补充信息");
        }

        // 3. 调用智能体 resume 接口，继续工作流
        ProfileAgentCallResultVO agentCallResult = profileAgentClient.resumeProfile(resumeDTO);

        // 4. 如果智能体还要继续追问，就继续返回问题
        if (!agentCallResult.isFinished()) {
            return buildInterruptResponse(agentCallResult);
        }

        return buildDraftResponse(agentCallResult.getProfile());
    }

    //更新学习画像
    @Override
    public Map<String, Object> updateProfile(UpdateProfileDTO updateProfileDTO) {
        if (updateProfileDTO == null || !StringUtils.hasText(updateProfileDTO.getInputText())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "用户输入内容不能为空");
        }
        String userId = getCurrentUserId();
        archiveExpiredTasks(userId);
        LearningProfile selected=this.getOne(new LambdaQueryWrapper<LearningProfile>()
                .eq(LearningProfile::getUserId,userId).eq(LearningProfile::getIsCurrent,1).last("LIMIT 1"));
        StageTask latestTask = stageTaskMapper.selectOne(
                new LambdaQueryWrapper<StageTask>()
                        .eq(StageTask::getUserId, userId)
                        .eq(StageTask::getStatus, "active")
                        .eq(selected!=null,StageTask::getProfileId,selected==null?null:selected.getProfileId())
                        .orderByDesc(StageTask::getUpdateTime)
                        .last("LIMIT 1")
        );
        if (latestTask == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "请先导入一个阶段任务");
        }
        return updateProfileDraft(latestTask.getTaskId(), updateProfileDTO.getInputText());
    }

    @Override
    public Map<String, Object> updateProfileDraft(String taskId, String inputText) {
        String userId = getCurrentUserId();
        if (!StringUtils.hasText(inputText)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "用户输入内容不能为空");
        }
        StageTask task = findOwnedTask(taskId, userId);
        requireActiveTask(task);
        LearningProfile currentProfile = this.getById(task.getProfileId());
        if (currentProfile == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "阶段任务画像不存在");
        }
        UpdateProfileDTO updateProfileDTO = new UpdateProfileDTO();
        updateProfileDTO.setInputText(inputText.trim());
        ProfileAgentResultVO updatedResult = profileAgentClient.updateProfile(updateProfileDTO, currentProfile);
        // A profile belongs to one course for its whole lifecycle. Switching subjects
        // must create a new stage task so existing paths and learning records stay valid.
        updatedResult.setCourseName(resolveCourseName(currentProfile.getCourseName()));
        Map<String, Object> draft = buildDraftResponse(updatedResult);
        draft.put("baseProfileId", currentProfile.getProfileId());
        draft.put("baseProfileUpdatedAt", toRevision(currentProfile.getUpdateTime()));
        draft.put("_changeEvent", buildDraftChangeEvent(inputText));
        return draft;
    }

    @Override
    public Map<String, Object> updateProfileDraft(Map<String, Object> currentDraft, String inputText) {
        if (currentDraft == null || currentDraft.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "画像草稿不能为空");
        }
        if (!StringUtils.hasText(inputText)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "用户输入内容不能为空");
        }

        ProfileAgentResultVO currentResult = objectMapper.convertValue(currentDraft, ProfileAgentResultVO.class);
        LearningProfile draftProfile = new LearningProfile();
        applyProfileResult(draftProfile, currentResult);

        UpdateProfileDTO updateProfileDTO = new UpdateProfileDTO();
        updateProfileDTO.setInputText(inputText.trim());
        ProfileAgentResultVO updatedResult = profileAgentClient.updateProfile(updateProfileDTO, draftProfile);
        updatedResult.setCourseName(resolveCourseName(currentResult.getCourseName()));
        Map<String, Object> draft = buildDraftResponse(updatedResult);
        copyIfPresent(currentDraft, draft, "baseProfileId");
        copyIfPresent(currentDraft, draft, "baseProfileUpdatedAt");
        copyIfPresent(currentDraft, draft, "_changeEvent");
        draft.putIfAbsent("_changeEvent", buildDraftChangeEvent(inputText));
        return draft;
    }

    @Override
    @Transactional
    public Map<String, Object> importProfileDraft(Map<String, Object> payload,
                                                  String operationType,
                                                  String targetTaskId) {
        String userId = getCurrentUserId();
        if (payload == null || payload.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "学习画像草稿不能为空");
        }
        ProfileAgentResultVO result = objectMapper.convertValue(payload, ProfileAgentResultVO.class);
        if (result == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "学习画像草稿格式错误");
        }
        result.setCourseName(resolveCourseName(result.getCourseName()));

        if ("update".equals(operationType)) {
            StageTask task = findOwnedTaskForUpdate(targetTaskId, userId);
            requireActiveTask(task);
            LearningProfile profile = this.getById(task.getProfileId());
            if (profile == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "阶段任务画像不存在");
            }
            validateProfileDraftBaseline(payload, profile);
            // Do not trust the draft payload for this invariant; imported or edited
            // update artifacts must retain the course of the existing profile.
            String lockedCourseName = resolveCourseName(profile.getCourseName());
            if (StringUtils.hasText(result.getCourseName())
                    && !lockedCourseName.equalsIgnoreCase(result.getCourseName().trim())) {
                throw new BusinessException(
                        ErrorCode.PARAMS_ERROR.getCode(),
                        "同一个学习画像不支持更改学科，请新建阶段任务"
                );
            }
            result.setCourseName(lockedCourseName);
            Map<String, Object> previousProfile = buildResponse(profile);
            ensureInitialConfirmedVersion(task, profile);
            applyProfileResult(profile, result);
            profile.setUpdateTime(LocalDateTime.now());
            this.updateById(profile);
            task.setTitle(result.getCourseName());
            task.setCourseName(result.getCourseName());
            task.setUpdateTime(LocalDateTime.now());
            stageTaskMapper.updateById(task);
            Map<String, Object> adaptation = buildAdaptationRecommendation(previousProfile, profile, task);
            Map<String, Object> changeEvent = buildConfirmedChangeEvent(payload, adaptation);
            LearningProfileVersion confirmedVersion = saveConfirmedVersion(task, profile, "update", changeEvent, payload);
            Map<String, Object> response = buildTaskImportResponse(task, profile);
            response.put("profileVersionId", confirmedVersion.getVersionId());
            response.put("changeEvent", changeEvent);
            response.put("adaptation", adaptation);
            return response;
        }

        archiveExpiredTasks(userId);

        this.lambdaUpdate()
                .eq(LearningProfile::getUserId, userId)
                .set(LearningProfile::getIsCurrent, 0)
                .update();

        LearningProfile profile = new LearningProfile();
        profile.setProfileId(generateProfileId());
        profile.setUserId(userId);
        applyProfileResult(profile, result);
        profile.setIsCurrent(1);
        profile.setCreateTime(LocalDateTime.now());
        profile.setUpdateTime(LocalDateTime.now());
        this.save(profile);

        StageTask task = new StageTask();
        task.setTaskId(generateTaskId());
        task.setUserId(userId);
        task.setTitle(result.getCourseName());
        task.setCourseName(result.getCourseName());
        task.setProfileId(profile.getProfileId());
        task.setStatus("active");
        task.setCreateTime(LocalDateTime.now());
        task.setUpdateTime(LocalDateTime.now());
        stageTaskMapper.insert(task);
        saveConfirmedVersion(task, profile, "build", Map.of(), payload);
        return buildTaskImportResponse(task, profile);
    }

    //查询当前用户阶段目标历史
    @Override
    public Map<String, Object> listProfileHistory() {
        String userId = getCurrentUserId();
        archiveExpiredTasks(userId);

        List<LearningProfile> profiles = this.list(
                new LambdaQueryWrapper<LearningProfile>()
                        .eq(LearningProfile::getUserId, userId)
                        .orderByDesc(LearningProfile::getIsCurrent)
                        .orderByDesc(LearningProfile::getCreateTime)
        );
        List<StageTask> tasks = stageTaskMapper.selectList(
                new LambdaQueryWrapper<StageTask>()
                        .eq(StageTask::getUserId, userId)
                        .orderByDesc(StageTask::getUpdateTime)
                        .orderByDesc(StageTask::getCreateTime)
        );
        Map<String, StageTask> taskByProfileId = new HashMap<>();
        for (StageTask task : tasks) {
            if (StringUtils.hasText(task.getProfileId())) {
                taskByProfileId.putIfAbsent(task.getProfileId(), task);
            }
        }
        Map<String, TaskCompletionSummary> completionByProfileId =
                buildTaskCompletionSummaries(tasks, userId);

        List<Map<String, Object>> historyProfiles = new ArrayList<>();
        List<Map<String, Object>> activeProfiles = new ArrayList<>();
        Map<String, Object> currentProfile = null;

        for (LearningProfile profile : profiles) {
            Map<String, Object> profileCard = buildProfileCardResponse(profile);
            StageTask task = taskByProfileId.get(profile.getProfileId());
            profileCard.put("taskId", task == null ? null : task.getTaskId());
            profileCard.put("status", task == null ? "archived" : task.getStatus());
            TaskCompletionSummary completion = task == null
                    ? TaskCompletionSummary.empty()
                    : completionByProfileId.getOrDefault(task.getProfileId(), TaskCompletionSummary.empty());
            profileCard.put("completedTaskCount", completion.completedTaskCount());
            profileCard.put("totalTaskCount", completion.totalTaskCount());
            profileCard.put("taskCompletionRate", completion.completionRate());
            if (task != null && "active".equals(task.getStatus())) {
                activeProfiles.add(profileCard);
                if(Integer.valueOf(1).equals(profile.getIsCurrent())) currentProfile = profileCard;
            } else {
                historyProfiles.add(profileCard);
            }
        }

        Map<String, Object> data = new LinkedHashMap<>();
        if(currentProfile==null && !activeProfiles.isEmpty()) currentProfile=activeProfiles.get(0);
        data.put("activeProfiles",activeProfiles);
        data.put("currentProfile", currentProfile);
        data.put("historyProfiles", historyProfiles);
        data.put("total", profiles.size());
        return data;
    }

    private Map<String, TaskCompletionSummary> buildTaskCompletionSummaries(List<StageTask> tasks,
                                                                             String userId) {
        List<String> profileIds = tasks.stream()
                .map(StageTask::getProfileId)
                .filter(StringUtils::hasText)
                .distinct()
                .toList();
        if (profileIds.isEmpty()) {
            return Collections.emptyMap();
        }

        List<LearningPath> paths = Optional.ofNullable(learningPathMapper.selectList(
                new LambdaQueryWrapper<LearningPath>()
                        .eq(LearningPath::getUserId, userId)
                        .in(LearningPath::getProfileId, profileIds)
        )).orElseGet(List::of);
        if (paths.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, LearningPath> pathById = paths.stream()
                .filter(path -> StringUtils.hasText(path.getPathId()))
                .collect(java.util.stream.Collectors.toMap(
                        LearningPath::getPathId,
                        path -> path,
                        (left, right) -> left
                ));
        List<String> pathIds = new ArrayList<>(pathById.keySet());

        List<DailyPlan> dailyPlans = Optional.ofNullable(dailyPlanMapper.selectList(
                new LambdaQueryWrapper<DailyPlan>()
                        .in(DailyPlan::getPathId, pathIds)
                        .orderByAsc(DailyPlan::getPlanDate)
        )).orElseGet(List::of);
        if (dailyPlans.isEmpty()) {
            return Collections.emptyMap();
        }

        List<String> dailyPlanIds = dailyPlans.stream()
                .map(DailyPlan::getDailyPlanId)
                .filter(StringUtils::hasText)
                .toList();
        Map<String, DailyPlanFeedback> latestFeedbackByPlanId = new HashMap<>();
        if (!dailyPlanIds.isEmpty()) {
            List<DailyPlanFeedback> feedbacks = Optional.ofNullable(dailyPlanFeedbackMapper.selectList(
                    new LambdaQueryWrapper<DailyPlanFeedback>()
                            .eq(DailyPlanFeedback::getUserId, userId)
                            .in(DailyPlanFeedback::getDailyPlanId, dailyPlanIds)
                            .orderByDesc(DailyPlanFeedback::getUpdateTime)
            )).orElseGet(List::of);
            for (DailyPlanFeedback feedback : feedbacks) {
                latestFeedbackByPlanId.putIfAbsent(feedback.getDailyPlanId(), feedback);
            }
        }

        Map<String, PlanTaskSummary> preferredPlanByProfileDate = new HashMap<>();
        for (DailyPlan dailyPlan : dailyPlans) {
            LearningPath path = pathById.get(dailyPlan.getPathId());
            if (path == null || dailyPlan.getPlanDate() == null) {
                continue;
            }
            int totalTaskCount = countJsonArrayItems(dailyPlan.getTasks());
            int completedTaskCount = resolveCompletedTaskCount(
                    dailyPlan,
                    latestFeedbackByPlanId.get(dailyPlan.getDailyPlanId()),
                    totalTaskCount
            );
            int priority = (completedTaskCount > 0 ? 1_000_000 : 0)
                    + (Integer.valueOf(1).equals(path.getIsCurrent()) ? 100_000 : 0)
                    + (path.getVersion() == null ? 0 : path.getVersion());
            String key = path.getProfileId() + "|" + dailyPlan.getPlanDate();
            PlanTaskSummary candidate = new PlanTaskSummary(
                    completedTaskCount, totalTaskCount, priority
            );
            PlanTaskSummary existing = preferredPlanByProfileDate.get(key);
            if (existing == null
                    || candidate.priority() > existing.priority()
                    || (candidate.priority() == existing.priority()
                    && candidate.completedTaskCount() > existing.completedTaskCount())) {
                preferredPlanByProfileDate.put(key, candidate);
            }
        }

        Map<String, int[]> countsByProfileId = new HashMap<>();
        preferredPlanByProfileDate.forEach((key, summary) -> {
            String profileId = key.substring(0, key.lastIndexOf('|'));
            int[] counts = countsByProfileId.computeIfAbsent(profileId, ignored -> new int[2]);
            counts[0] += summary.completedTaskCount();
            counts[1] += summary.totalTaskCount();
        });
        Map<String, TaskCompletionSummary> summaries = new HashMap<>();
        countsByProfileId.forEach((profileId, counts) -> summaries.put(
                profileId,
                new TaskCompletionSummary(counts[0], counts[1])
        ));
        return summaries;
    }

    private record PlanTaskSummary(int completedTaskCount, int totalTaskCount, int priority) {
    }

    private int countJsonArrayItems(String json) {
        if (!StringUtils.hasText(json)) {
            return 0;
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<Object>>() {}).size();
        } catch (Exception ignored) {
            return 0;
        }
    }

    private int resolveCompletedTaskCount(DailyPlan dailyPlan,
                                          DailyPlanFeedback feedback,
                                          int totalTaskCount) {
        if (totalTaskCount <= 0) {
            return 0;
        }
        if (feedback != null && StringUtils.hasText(feedback.getCompletedTaskIndexes())) {
            try {
                long completedCount = objectMapper.readValue(
                                feedback.getCompletedTaskIndexes(),
                                new TypeReference<List<Integer>>() {}
                        ).stream()
                        .filter(Objects::nonNull)
                        .filter(index -> index >= 0 && index < totalTaskCount)
                        .distinct()
                        .count();
                if (completedCount > 0) {
                    return (int) completedCount;
                }
            } catch (Exception ignored) {
                // Fall back to the saved completion rate for legacy feedback rows.
            }
        }
        if (feedback != null && feedback.getCompletionRate() != null) {
            int rate = Math.max(0, Math.min(100, feedback.getCompletionRate()));
            return (int) Math.round(totalTaskCount * rate / 100.0);
        }
        return "done".equals(dailyPlan.getStatus()) ? totalTaskCount : 0;
    }

    private record TaskCompletionSummary(int completedTaskCount, int totalTaskCount) {
        private static TaskCompletionSummary empty() {
            return new TaskCompletionSummary(0, 0);
        }

        private int completionRate() {
            if (totalTaskCount <= 0) {
                return 0;
            }
            return (int) Math.round(completedTaskCount * 100.0 / totalTaskCount);
        }
    }

    //查询阶段目标详情
    @Override
    public Map<String, Object> getProfileDetail(String profileId) {
        if (!StringUtils.hasText(profileId)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "阶段目标 ID 不能为空");
        }

        LearningProfile profile = this.lambdaQuery()
                .eq(LearningProfile::getProfileId, profileId)
                .eq(LearningProfile::getUserId, getCurrentUserId())
                .last("LIMIT 1")
                .one();

        if (profile == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "阶段目标不存在");
        }

        return buildProfileCardResponse(profile);
    }

    @Override
    @Transactional
    public List<Map<String, Object>> listProfileVersions(String taskId) {
        String userId = getCurrentUserId();
        StageTask task = findOwnedTask(taskId, userId);
        List<LearningProfileVersion> versions = findConfirmedVersions(task.getTaskId(), userId);
        if (versions.isEmpty()) {
            LearningProfile currentProfile = this.getById(task.getProfileId());
            if (currentProfile != null) {
                ensureInitialConfirmedVersion(task, currentProfile);
                versions = findConfirmedVersions(task.getTaskId(), userId);
            }
        }

        int currentVersion = versions.stream()
                .map(LearningProfileVersion::getVersion)
                .max(Integer::compareTo)
                .orElse(0);
        return versions.stream()
                .map(version -> buildVersionResponse(version, currentVersion))
                .toList();
    }

    private String getCurrentUserId() {
        Map<String, Object> userMap = ThreadLocalUtil.get();
        if (userMap == null || userMap.get("id") == null) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "用户未登录");
        }
        return userMap.get("id").toString();
    }

    private String buildProfileAgentInput(String userInput, User user) {
        Map<String, Object> basicInfo = new LinkedHashMap<>();
        basicInfo.put("schoolStage", safe(user.getSchoolStage()));
        basicInfo.put("schoolName", safe(user.getSchoolName()));
        basicInfo.put("availableStudyTime", safe(user.getAvailableStudyTime()));
        basicInfo.put("learningPreference", fromJson(user.getLearningPreference()));

        Map<String, Object> agentInput = new LinkedHashMap<>();
        agentInput.put("userInput", userInput);
        agentInput.put("userBasicInfo", basicInfo);
        agentInput.put("hasKnowledge", true);
        agentInput.put("hasCourseKnowledge", true);
        agentInput.put("knowledgeSource", "admin_uploaded");
        agentInput.put(
                "instruction",
                "请综合用户输入和基础信息生成学习画像；冲突时以本次用户输入为准，缺失字段可以继续追问。"
        );

        try {
            return objectMapper.writeValueAsString(agentInput);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "画像智能体输入组装失败");
        }
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    //智能体中断追问时，返回给前端的问题
    private Map<String, Object> buildInterruptResponse(ProfileAgentCallResultVO agentCallResult) {
        Map<String, Object> data = new LinkedHashMap<>();

        data.put("needReply", true);
        data.put("eventId", agentCallResult.getEventId());
        data.put("question", agentCallResult.getQuestion());

        return data;
    }


    //生成画像 ID
    private String generateProfileId() {
        return "P" + UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 16)
                .toUpperCase();
    }

    private String generateTaskId() {
        return "TASK" + UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 16)
                .toUpperCase();
    }

    private String generateVersionId() {
        return "PV" + UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 16)
                .toUpperCase();
    }


    //List<String> 转 JSON 字符串，方便存数据库
    private String toJson(List<String> list) {
        try {
            if (list == null) {
                return "[]";
            }
            return objectMapper.writeValueAsString(list);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "画像数据序列化失败");
        }
    }


    //JSON 字符串转 List<String>，方便返回给前端
    private List<String> fromJson(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<>();
        }

        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }


    //把数据库实体组装成接口返回数据
    private Map<String, Object> buildResponse(LearningProfile profile) {
        Map<String, Object> data = new LinkedHashMap<>();

        data.put("needReply", false);
        data.put("profileId", profile.getProfileId());
        data.put("courseName", profile.getCourseName());
        data.put("learningGoal", profile.getLearningGoal());
        data.put("foundationLevel", profile.getFoundationLevel());
        data.put("learningHistory", profile.getLearningHistory());
        data.put("weakPoints", fromJson(profile.getWeakPoints()));
        data.put("cognitiveStyle", profile.getCognitiveStyle());
        data.put("errorPreference", fromJson(profile.getErrorPreference()));
        data.put("resourcePreference", fromJson(profile.getResourcePreference()));
        data.put("availableTime", profile.getAvailableTime());
        if(profilePlanningDetails!=null && profile.getUserId()!=null)
            data.putAll(profilePlanningDetails.confirmed(profile.getUserId(),profile.getProfileId()));

        return data;
    }

    private Map<String, Object> buildDraftResponse(ProfileAgentResultVO result) {
        if (result == null) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "智能体画像结果为空");
        }
        Map<String, Object> data = objectMapper.convertValue(result, new TypeReference<Map<String, Object>>() {});
        data.put("courseName", resolveCourseName(result.getCourseName()));
        data.put("needReply", false);
        return data;
    }

    private void applyProfileResult(LearningProfile profile, ProfileAgentResultVO result) {
        profile.setCourseName(resolveCourseName(result.getCourseName()));
        profile.setLearningGoal(result.getLearningGoal());
        profile.setFoundationLevel(result.getFoundationLevel());
        profile.setLearningHistory(result.getLearningHistory());
        profile.setWeakPoints(toJson(result.getWeakPoints()));
        profile.setCognitiveStyle(result.getCognitiveStyle());
        profile.setErrorPreference(toJson(result.getErrorPreference()));
        profile.setResourcePreference(toJson(result.getResourcePreference()));
        profile.setAvailableTime(result.getAvailableTime());
    }

    private List<LearningProfileVersion> findConfirmedVersions(String taskId, String userId) {
        return learningProfileVersionMapper.selectList(
                new LambdaQueryWrapper<LearningProfileVersion>()
                        .eq(LearningProfileVersion::getTaskId, taskId)
                        .eq(LearningProfileVersion::getUserId, userId)
                        .orderByDesc(LearningProfileVersion::getVersion)
        );
    }

    private void ensureInitialConfirmedVersion(StageTask task, LearningProfile profile) {
        Long count = learningProfileVersionMapper.selectCount(
                new LambdaQueryWrapper<LearningProfileVersion>()
                        .eq(LearningProfileVersion::getTaskId, task.getTaskId())
        );
        if (count == null || count == 0) {
            saveConfirmedVersion(task, profile, "build");
        }
    }

    private LearningProfileVersion saveConfirmedVersion(StageTask task,
                                                         LearningProfile profile,
                                                         String source) {
        return saveConfirmedVersion(task, profile, source, Map.of());
    }

    private LearningProfileVersion saveConfirmedVersion(StageTask task,
                                                         LearningProfile profile,
                                                         String source,
                                                         Map<String, Object> changeEvent) {
        return saveConfirmedVersion(task,profile,source,changeEvent,Map.of());
    }
    private LearningProfileVersion saveConfirmedVersion(StageTask task, LearningProfile profile, String source,
                                                         Map<String,Object> changeEvent, Map<String,Object> context) {
        List<LearningProfileVersion> latest = learningProfileVersionMapper.selectList(
                new LambdaQueryWrapper<LearningProfileVersion>()
                        .eq(LearningProfileVersion::getTaskId, task.getTaskId())
                        .orderByDesc(LearningProfileVersion::getVersion)
                        .last("LIMIT 1")
        );
        int nextVersion = latest.isEmpty() ? 1 : latest.get(0).getVersion() + 1;

        LearningProfileVersion version = new LearningProfileVersion();
        version.setVersionId(generateVersionId());
        version.setTaskId(task.getTaskId());
        version.setProfileId(profile.getProfileId());
        version.setUserId(profile.getUserId());
        version.setVersion(nextVersion);
        version.setTitle(buildProfileTitle(task, profile));
        version.setSource(source);
        var snapshot = objectMapper.convertValue(buildResponse(profile),new TypeReference<Map<String,Object>>(){});
        for(String field:List.of("deadline","startDate","dailyMinutes","weekendMinutes","availableSlots", "examDate", "weekdaysOnly", "learningDays", "totalBudgetMinutes", "firstLearningDate", "lastLearningDate",
                "discoveryDetails","profileSummary","linkedMaterials","fieldProvenance","recordedLearning","learningObservations"))
            if(context.get(field)!=null)snapshot.put(field,context.get(field));
        if(!changeEvent.isEmpty())snapshot.put("_changeEvent",new LinkedHashMap<>(changeEvent));
        try {version.setSnapshotJson(objectMapper.writeValueAsString(snapshot));}
        catch(JsonProcessingException invalid){throw new BusinessException(500,"画像版本保存失败");}
        LocalDateTime confirmedAt = LocalDateTime.now();
        if (nextVersion == 1 && "build".equals(source)) {
            if (task.getCreateTime() != null) {
                confirmedAt = task.getCreateTime();
            } else if (profile.getCreateTime() != null) {
                confirmedAt = profile.getCreateTime();
            }
        }
        version.setCreateTime(confirmedAt);
        learningProfileVersionMapper.insert(version);
        return version;
    }

    private String buildProfileTitle(StageTask task, LearningProfile profile) {
        String taskTitle = StringUtils.hasText(task.getTitle())
                ? task.getTitle().trim()
                : resolveCourseName(profile.getCourseName());
        return taskTitle.endsWith("学习画像") ? taskTitle : taskTitle + "学习画像";
    }

    private String writeProfileSnapshot(LearningProfile profile) {
        return writeProfileSnapshot(profile, Map.of());
    }

    private String writeProfileSnapshot(LearningProfile profile, Map<String, Object> changeEvent) {
        try {
            Map<String, Object> snapshot = buildResponse(profile);
            if (changeEvent != null && !changeEvent.isEmpty()) {
                snapshot.put("_changeEvent", new LinkedHashMap<>(changeEvent));
            }
            return objectMapper.writeValueAsString(snapshot);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "画像版本保存失败");
        }
    }

    private Map<String, Object> buildVersionResponse(LearningProfileVersion version, int currentVersion) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("versionId", version.getVersionId());
        data.put("taskId", version.getTaskId());
        data.put("profileId", version.getProfileId());
        data.put("version", version.getVersion());
        data.put("title", version.getTitle());
        data.put("source", version.getSource());
        data.put("isCurrent", version.getVersion() == currentVersion);
        data.put("createTime", version.getCreateTime());
        try {
            Map<String, Object> snapshot = objectMapper.readValue(
                    version.getSnapshotJson(), new TypeReference<Map<String, Object>>() {}
            );
            Object changeEvent = snapshot.remove("_changeEvent");
            data.put("profile", snapshot);
            data.put("changeEvent", changeEvent instanceof Map<?, ?> ? changeEvent : null);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "画像历史解析失败");
        }
        return data;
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

    private String resolveCourseName(String courseName) {
        return StringUtils.hasText(courseName) ? courseName.trim() : "待确认课程";
    }

    private Map<String, Object> buildTaskImportResponse(StageTask task, LearningProfile profile) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("taskId", task.getTaskId());
        data.put("profileId", profile.getProfileId());
        data.put("courseName", task.getCourseName());
        data.put("status", task.getStatus());
        return data;
    }

    @Override
    @Transactional
    public Map<String, Object> recordPlanningAction(String versionId, String planningAction) {
        if (!PLANNING_ACTION_KEEP.equals(planningAction)) {
            throw new BusinessException(
                    ErrorCode.PARAMS_ERROR.getCode(),
                    "路径或每日计划调整只有在草稿成功导入后才会记录；此接口仅用于保留当前安排"
            );
        }
        return recordPlanningAction(versionId, planningAction, null);
    }

    @Override
    @Transactional
    public Map<String, Object> recordPlanningAction(String versionId,
                                                    String planningAction,
                                                    String expectedTaskId) {
        validatePlanningAction(planningAction);
        String userId = getCurrentUserId();
        LearningProfileVersion version = learningProfileVersionMapper.selectOne(
                new LambdaQueryWrapper<LearningProfileVersion>()
                        .eq(LearningProfileVersion::getVersionId, versionId)
                        .eq(LearningProfileVersion::getUserId, userId)
                        .last("LIMIT 1 FOR UPDATE")
        );
        if (version == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "画像版本不存在");
        }
        if (StringUtils.hasText(expectedTaskId) && !expectedTaskId.equals(version.getTaskId())) {
            throw new BusinessException(
                    ErrorCode.OPERATION_ERROR.getCode(),
                    "联动草稿与画像版本不属于同一阶段任务"
            );
        }
        Map<String, Object> event = updatePlanningAction(version, planningAction);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("versionId", version.getVersionId());
        response.put("taskId", version.getTaskId());
        response.put("profileId", version.getProfileId());
        response.put("changeEvent", event);
        return response;
    }

    @Override
    @Transactional
    public void recordLatestPlanningAction(String taskId, String planningAction) {
        validatePlanningAction(planningAction);
        String userId = getCurrentUserId();
        StageTask task = findOwnedTaskForUpdate(taskId, userId);
        LearningProfileVersion latest = learningProfileVersionMapper.selectOne(
                new LambdaQueryWrapper<LearningProfileVersion>()
                        .eq(LearningProfileVersion::getTaskId, task.getTaskId())
                        .eq(LearningProfileVersion::getUserId, userId)
                        .orderByDesc(LearningProfileVersion::getVersion)
                        .last("LIMIT 1 FOR UPDATE")
        );
        if (latest != null && "update".equals(latest.getSource())) {
            updatePlanningAction(latest, planningAction);
        }
    }

    private void validatePlanningAction(String planningAction) {
        if (!Set.of(
                PLANNING_ACTION_KEEP,
                PLANNING_ACTION_REPLAN_PATH,
                PLANNING_ACTION_REPLAN_DAILY_PLAN
        ).contains(planningAction)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "画像联动动作不合法");
        }
    }

    private Map<String, Object> updatePlanningAction(LearningProfileVersion version,
                                                      String planningAction) {
        try {
            Map<String, Object> snapshot = objectMapper.readValue(
                    version.getSnapshotJson(), new TypeReference<Map<String, Object>>() {}
            );
            Map<String, Object> changeEvent = mapValue(snapshot.get("_changeEvent"));
            if (changeEvent.isEmpty()) {
                throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "该画像版本不是更新事件");
            }
            changeEvent.put("planningAction", planningAction);
            changeEvent.put("planningActionLabel", planningActionLabel(planningAction));
            changeEvent.put("planningActionRecordedAt", LocalDateTime.now().toString());
            snapshot.put("_changeEvent", changeEvent);
            version.setSnapshotJson(objectMapper.writeValueAsString(snapshot));
            learningProfileVersionMapper.updateById(version);
            return changeEvent;
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "画像联动记录保存失败");
        }
    }

    private Map<String, Object> buildDraftChangeEvent(String requestText) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("requestText", StringUtils.hasText(requestText) ? requestText.trim() : "");
        event.put("requestedAt", LocalDateTime.now().toString());
        return event;
    }

    private Map<String, Object> buildConfirmedChangeEvent(Map<String, Object> payload,
                                                           Map<String, Object> adaptation) {
        Map<String, Object> event = mapValue(payload.get("_changeEvent"));
        if (!StringUtils.hasText(String.valueOf(event.getOrDefault("requestedAt", "")))) {
            event.put("requestedAt", LocalDateTime.now().toString());
        }
        event.putIfAbsent("requestText", "");
        event.put("planningAction", null);
        event.put("planningActionLabel", "待选择联动方式");
        Object summary = adaptation == null ? null : adaptation.get("summary");
        event.put("changeSummary", summary == null ? "" : String.valueOf(summary));
        return event;
    }

    private String planningActionLabel(String planningAction) {
        return switch (planningAction) {
            case PLANNING_ACTION_REPLAN_PATH -> "已联动重规划学习路径";
            case PLANNING_ACTION_REPLAN_DAILY_PLAN -> "已联动重排每日计划";
            default -> "保留当前学习安排";
        };
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mapValue(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return new LinkedHashMap<>();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, item) -> result.put(String.valueOf(key), item));
        return result;
    }

    private Map<String, Object> buildAdaptationRecommendation(Map<String, Object> previousProfile,
                                                               LearningProfile currentProfile,
                                                               StageTask task) {
        Map<String, Object> current = buildResponse(currentProfile);
        Map<String, String> fieldLabels = new LinkedHashMap<>();
        fieldLabels.put("learningGoal", "学习目标");
        fieldLabels.put("foundationLevel", "基础水平");
        fieldLabels.put("learningHistory", "学习经历");
        fieldLabels.put("weakPoints", "薄弱点");
        fieldLabels.put("cognitiveStyle", "认知风格");
        fieldLabels.put("errorPreference", "易错偏好");
        fieldLabels.put("resourcePreference", "资源偏好");
        fieldLabels.put("availableTime", "可投入时间");

        Set<String> pathImpactFields = Set.of(
                "learningGoal", "foundationLevel", "learningHistory", "weakPoints"
        );
        List<Map<String, Object>> changes = new ArrayList<>();
        boolean affectsPath = false;
        boolean affectsDailyPlan = false;
        for (Map.Entry<String, String> field : fieldLabels.entrySet()) {
            Object before = previousProfile.get(field.getKey());
            Object after = current.get(field.getKey());
            if (Objects.deepEquals(before, after)) {
                continue;
            }
            boolean pathLevel = pathImpactFields.contains(field.getKey());
            affectsPath = affectsPath || pathLevel;
            affectsDailyPlan = affectsDailyPlan || !pathLevel;
            Map<String, Object> change = new LinkedHashMap<>();
            change.put("field", field.getKey());
            change.put("label", field.getValue());
            change.put("before", formatImpactValue(before));
            change.put("after", formatImpactValue(after));
            change.put("impact", pathLevel ? "path" : "daily_plan");
            changes.add(change);
        }

        boolean hasPath = StringUtils.hasText(task.getPathId());
        Long dailyPlanCount = hasPath ? dailyPlanMapper.selectCount(
                new LambdaQueryWrapper<DailyPlan>().eq(DailyPlan::getPathId, task.getPathId())
        ) : 0L;
        boolean hasDailyPlan = dailyPlanCount != null && dailyPlanCount > 0;
        String recommendedMode = "none";
        String impactLevel = "none";
        if (!changes.isEmpty() && !hasPath) {
            recommendedMode = "path_build";
            impactLevel = "path";
        } else if (affectsPath) {
            recommendedMode = "path_update";
            impactLevel = "path";
        } else if (affectsDailyPlan) {
            recommendedMode = hasDailyPlan ? "daily_plan_update" : "daily_plan_build";
            impactLevel = "daily_plan";
        }

        List<String> changedLabels = changes.stream()
                .map(change -> String.valueOf(change.get("label")))
                .toList();
        String changedText = String.join("、", changedLabels);
        String summary;
        if ("path_update".equals(recommendedMode)) {
            summary = "检测到" + changedText + "发生变化，建议根据新画像调整剩余学习路径，并重新安排后续每日计划。";
        } else if ("path_build".equals(recommendedMode)) {
            summary = "画像已更新，建议继续生成与新画像匹配的学习路径。";
        } else if ("daily_plan_update".equals(recommendedMode)) {
            summary = "检测到" + changedText + "发生变化，当前路径可以保留，建议只调整未开始的每日计划。";
        } else if ("daily_plan_build".equals(recommendedMode)) {
            summary = "当前路径仍可使用，建议根据新画像生成每日计划。";
        } else {
            summary = changes.isEmpty() ? "本次画像内容没有实质变化，无需调整学习安排。" : "画像已更新，当前安排可以继续使用。";
        }

        String changeInstruction = changes.stream()
                .map(change -> change.get("label") + "更新为“" + change.get("after") + "”")
                .collect(java.util.stream.Collectors.joining("；"));
        String agentInstruction = "请根据最新学习画像智能调整后续学习安排。"
                + (StringUtils.hasText(changeInstruction) ? "画像变化：" + changeInstruction + "。" : "")
                + "已完成和已有反馈的学习记录必须保留，只调整尚未开始的内容。";

        Map<String, Object> recommendation = new LinkedHashMap<>();
        recommendation.put("requiresAdjustment", !"none".equals(recommendedMode));
        recommendation.put("impactLevel", impactLevel);
        recommendation.put("recommendedMode", recommendedMode);
        recommendation.put("summary", summary);
        recommendation.put("changedFields", changes);
        recommendation.put("changedLabels", changedLabels);
        recommendation.put("agentInstruction", agentInstruction);
        recommendation.put("preserveNotice", "已完成计划、学习反馈、笔记和错题不会被覆盖");
        return recommendation;
    }

    private String formatImpactValue(Object value) {
        if (value == null) {
            return "未填写";
        }
        if (value instanceof Collection<?> collection) {
            return collection.isEmpty()
                    ? "未填写"
                    : collection.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining("、"));
        }
        String text = String.valueOf(value).trim();
        return StringUtils.hasText(text) ? text : "未填写";
    }

    private void validateProfileDraftBaseline(Map<String, Object> payload, LearningProfile profile) {
        String baseProfileId = payload == null ? "" : String.valueOf(payload.getOrDefault("baseProfileId", ""));
        String baseUpdatedAt = payload == null ? "" : String.valueOf(payload.getOrDefault("baseProfileUpdatedAt", ""));
        if (StringUtils.hasText(baseProfileId) && !baseProfileId.equals(profile.getProfileId())) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "画像已经变化，请重新生成更新草稿");
        }
        if (StringUtils.hasText(baseUpdatedAt) && !baseUpdatedAt.equals(toRevision(profile.getUpdateTime()))) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "画像已有更新版本，请基于最新画像重新生成草稿");
        }
    }

    private void copyIfPresent(Map<String, Object> source, Map<String, Object> target, String key) {
        if (source != null && source.containsKey(key)) {
            target.put(key, source.get(key));
        }
    }

    private String toRevision(LocalDateTime time) {
        return time == null ? "" : time.toString();
    }

    private void requireActiveTask(StageTask task) {
        if (task == null || !"active".equals(task.getStatus())
                || (task.getPathEndDate() != null && task.getPathEndDate().isBefore(LocalDate.now()))) {
            throw new BusinessException(
                    ErrorCode.OPERATION_ERROR.getCode(),
                    "历史或已结束的阶段任务不能更新，请新建阶段任务"
            );
        }
    }

    private Map<String, Object> buildProfileCardResponse(LearningProfile profile) {
        Map<String, Object> data = buildResponse(profile);

        data.put("courseName", profile.getCourseName());
        data.put("status", Integer.valueOf(1).equals(profile.getIsCurrent()) ? "active" : "archived");
        data.put("createTime", profile.getCreateTime() == null ? "" : profile.getCreateTime().toLocalDate().toString());
        data.put("updateTime", profile.getUpdateTime() == null ? "" : profile.getUpdateTime().toLocalDate().toString());
        data.put("plannedDuration", "待规划");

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

            LearningProfile profile = this.getById(task.getProfileId());
            if (profile != null && Integer.valueOf(1).equals(profile.getIsCurrent())) {
                profile.setIsCurrent(0);
                profile.setUpdateTime(now);
                this.updateById(profile);
            }
        }
    }
}
