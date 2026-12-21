package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.mapper.CourseChapterMapper;
import com.a3.multi_agent_backend.mapper.CourseInitTaskMapper;
import com.a3.multi_agent_backend.mapper.CourseKnowledgeGraphMapper;
import com.a3.multi_agent_backend.mapper.CourseKnowledgePointMapper;
import com.a3.multi_agent_backend.mapper.KnowledgePrerequisiteMapper;
import com.a3.multi_agent_backend.mapper.QuestionBankMapper;
import com.a3.multi_agent_backend.mapper.QuestionKnowledgeMappingMapper;
import com.a3.multi_agent_backend.model.dto.CourseInitDTO;
import com.a3.multi_agent_backend.model.dto.CourseKnowledgeImportDTO;
import com.a3.multi_agent_backend.model.entity.CourseChapter;
import com.a3.multi_agent_backend.model.entity.CourseInitTask;
import com.a3.multi_agent_backend.model.entity.CourseKnowledgeGraph;
import com.a3.multi_agent_backend.model.entity.CourseKnowledgePoint;
import com.a3.multi_agent_backend.model.entity.KnowledgePrerequisite;
import com.a3.multi_agent_backend.model.entity.QuestionBank;
import com.a3.multi_agent_backend.model.entity.QuestionKnowledgeMapping;
import com.a3.multi_agent_backend.model.vo.CourseKnowledgeResultVO;
import com.a3.multi_agent_backend.model.vo.QuestionMappingResultVO;
import com.a3.multi_agent_backend.service.CourseInitializationService;
import com.a3.multi_agent_backend.service.agent.CourseKnowledgeAgentClient;
import com.a3.multi_agent_backend.service.agent.QuestionMappingAgentClient;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

@Slf4j
@Service
public class CourseInitializationServiceImpl implements CourseInitializationService {

    private static final String DEFAULT_COURSE_VERSION = "v1";
    private static final List<Integer> FULL_CHAPTER_RANGE = List.of(1, 2, 3, 4, 5, 6, 7, 8);
    private static final int AGENT_RATE_LIMIT_MAX_RETRIES = 4;
    private static final long AGENT_GLOBAL_INTERVAL_MS = 75_000L;
    private static final long AGENT_CHAPTER_INTERVAL_MS = 5_000L;
    private static final long AGENT_RATE_LIMIT_BASE_DELAY_MS = 90_000L;
    private static final ReentrantLock COURSE_INIT_LOCK = new ReentrantLock();
    private static final ReentrantLock AGENT_CALL_LOCK = new ReentrantLock();
    private static final AtomicLong LAST_AGENT_CALL_FINISHED_AT = new AtomicLong(0L);

    private final CourseKnowledgeAgentClient courseKnowledgeAgentClient;
    private final QuestionMappingAgentClient questionMappingAgentClient;
    private final CourseKnowledgeGraphMapper courseKnowledgeGraphMapper;
    private final CourseChapterMapper courseChapterMapper;
    private final CourseKnowledgePointMapper courseKnowledgePointMapper;
    private final KnowledgePrerequisiteMapper knowledgePrerequisiteMapper;
    private final QuestionBankMapper questionBankMapper;
    private final QuestionKnowledgeMappingMapper questionKnowledgeMappingMapper;
    private final CourseInitTaskMapper courseInitTaskMapper;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper()
            .findAndRegisterModules()
            .configure(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY, true)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public CourseInitializationServiceImpl(CourseKnowledgeAgentClient courseKnowledgeAgentClient,
                                           QuestionMappingAgentClient questionMappingAgentClient,
                                           CourseKnowledgeGraphMapper courseKnowledgeGraphMapper,
                                           CourseChapterMapper courseChapterMapper,
                                           CourseKnowledgePointMapper courseKnowledgePointMapper,
                                           KnowledgePrerequisiteMapper knowledgePrerequisiteMapper,
                                           QuestionBankMapper questionBankMapper,
                                           QuestionKnowledgeMappingMapper questionKnowledgeMappingMapper,
                                           CourseInitTaskMapper courseInitTaskMapper,
                                           TransactionTemplate transactionTemplate) {
        this.courseKnowledgeAgentClient = courseKnowledgeAgentClient;
        this.questionMappingAgentClient = questionMappingAgentClient;
        this.courseKnowledgeGraphMapper = courseKnowledgeGraphMapper;
        this.courseChapterMapper = courseChapterMapper;
        this.courseKnowledgePointMapper = courseKnowledgePointMapper;
        this.knowledgePrerequisiteMapper = knowledgePrerequisiteMapper;
        this.questionBankMapper = questionBankMapper;
        this.questionKnowledgeMappingMapper = questionKnowledgeMappingMapper;
        this.courseInitTaskMapper = courseInitTaskMapper;
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public Map<String, Object> initializeCourse(CourseInitDTO courseInitDTO) {
        if (!COURSE_INIT_LOCK.tryLock()) {
            return buildAlreadyRunningResponse(courseInitDTO);
        }
        try {
            return doInitializeCourse(courseInitDTO);
        } finally {
            COURSE_INIT_LOCK.unlock();
        }
    }

    private Map<String, Object> doInitializeCourse(CourseInitDTO courseInitDTO) {
        if (courseInitDTO == null || !StringUtils.hasText(courseInitDTO.getCourseName())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "课程名称不能为空");
        }

        String courseName = courseInitDTO.getCourseName().trim();
        String courseVersion = resolveCourseVersion(courseInitDTO.getCourseVersion());
        boolean forceRebuild = Boolean.TRUE.equals(courseInitDTO.getForceRebuild());
        List<Integer> chapterRange = resolveChapterRange();

        CourseInitTask existingTask = findTask(courseName, courseVersion);
        if (existingTask != null
                && "success".equals(existingTask.getStatus())
                && !forceRebuild
                && hasCompleteCourseKnowledge(courseName, courseVersion, chapterRange)) {
            Map<String, Object> data = buildTaskResponse(existingTask);
            data.put("skipped", true);
            data.put("chapterRange", chapterRange);
            data.put("reason", "该课程版本已完成初始化");
            return data;
        }

        updateTaskRunning(courseName, courseVersion, "start");

        try {
            updateTaskStep(courseName, courseVersion, "course_knowledge_agent_running");
            CourseKnowledgeSaveResult courseSaveResult = buildAndSaveFullCourseKnowledge(
                    courseName,
                    courseVersion,
                    chapterRange
            );

            CourseInitTask task = updateTaskSuccess(courseName, courseVersion);
            Map<String, Object> data = buildTaskResponse(task);
            data.put("chapterRange", chapterRange);
            data.put("chapterCount", courseSaveResult.getChapterCount());
            data.put("knowledgePointCount", courseSaveResult.getKnowledgePointCount());
            data.put("questionCount", 0);
            data.put("questionMappingSkipped", true);
            data.put("skipped", false);
            return data;
        } catch (CourseInitPausedException e) {
            CourseInitTask task = updateTaskPaused(courseName, courseVersion, e.getStep(), e.getMessage());
            Map<String, Object> data = buildTaskResponse(task);
            appendCourseKnowledgeProgress(data, courseName, courseVersion, chapterRange);
            data.put("paused", true);
            data.put("skipped", false);
            data.put("questionCount", 0);
            data.put("questionMappingSkipped", true);
            return data;
        } catch (BusinessException e) {
            updateTaskFailed(courseName, courseVersion, e.getMessage());
            throw e;
        } catch (Exception e) {
            updateTaskFailed(courseName, courseVersion, e.getMessage());
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "课程初始化失败：" + e.getMessage());
        }
    }

    private Map<String, Object> buildAlreadyRunningResponse(CourseInitDTO courseInitDTO) {
        if (courseInitDTO == null || !StringUtils.hasText(courseInitDTO.getCourseName())) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "课程初始化任务正在执行，请稍后查询状态");
        }

        String courseName = courseInitDTO.getCourseName().trim();
        String courseVersion = resolveCourseVersion(courseInitDTO.getCourseVersion());
        CourseInitTask task = findTask(courseName, courseVersion);
        Map<String, Object> data = task == null ? new LinkedHashMap<>() : buildTaskResponse(task);
        if (task == null) {
            data.put("courseName", courseName);
            data.put("courseVersion", courseVersion);
            data.put("status", "running");
            data.put("currentStep", "course_init_running");
            data.put("errorMessage", "");
            data.put("startedAt", null);
            data.put("finishedAt", null);
        }
        data.put("skipped", true);
        data.put("reason", "课程初始化任务正在执行，请使用 /admin/course/init/status 查询进度");
        return data;
    }

    @Override
    public Map<String, Object> getInitStatus(String courseName, String courseVersion) {
        if (!StringUtils.hasText(courseName)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "课程名称不能为空");
        }

        CourseInitTask task = findTask(courseName.trim(), resolveCourseVersion(courseVersion));
        if (task == null) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("courseName", courseName.trim());
            data.put("courseVersion", resolveCourseVersion(courseVersion));
            data.put("status", "not_started");
            data.put("currentStep", "");
            data.put("errorMessage", "");
            data.put("startedAt", null);
            data.put("finishedAt", null);
            return data;
        }
        return buildTaskResponse(task);
    }

    @Override
    public Map<String, Object> importCourseKnowledge(CourseKnowledgeImportDTO importDTO) {
        if (importDTO == null || !StringUtils.hasText(importDTO.getCourseName())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "courseName is required");
        }
        String courseName = importDTO.getCourseName().trim();
        String courseVersion = resolveCourseVersion(importDTO.getCourseVersion());
        List<Integer> chapterRange = resolveChapterRange();

        CourseKnowledgeResultVO importedResult = parseCourseKnowledgeResult(resolveImportGraphJson(importDTO));
        if (!StringUtils.hasText(importedResult.getCourseName())) {
            importedResult.setCourseName(courseName);
        }
        if (!StringUtils.hasText(importedResult.getCourseVersion())) {
            importedResult.setCourseVersion(courseVersion);
        }
        normalizeAndValidateImportedCourseKnowledge(importedResult);

        CourseKnowledgeSaveResult importedSaveResult = saveCourseKnowledgeGraph(
                courseName,
                courseVersion,
                toJson(importedResult),
                collectChapterNos(importedResult)
        );

        Map<Integer, CourseKnowledgeResultVO.Chapter> chapterByNo = loadExistingCompleteChapters(
                courseName,
                courseVersion,
                chapterRange
        );
        CourseKnowledgeResultVO mergedResult = buildMergedCourseKnowledgeResult(
                courseName,
                courseVersion,
                chapterRange,
                chapterByNo
        );
        saveCourseKnowledgeGraph(
                courseName,
                courseVersion,
                toJson(mergedResult),
                new ArrayList<>(chapterByNo.keySet())
        );

        CourseInitTask task = chapterByNo.keySet().containsAll(chapterRange)
                ? updateTaskSuccess(courseName, courseVersion)
                : updateTaskPaused(
                        courseName,
                        courseVersion,
                        "manual_import_waiting_next_chapter",
                        "Manual import saved. Missing chapters can be imported or initialized later."
                );
        Map<String, Object> data = buildTaskResponse(task);
        appendCourseKnowledgeProgress(data, courseName, courseVersion, chapterRange);
        data.put("importedChapterCount", importedSaveResult.getChapterCount());
        data.put("importedKnowledgePointCount", importedSaveResult.getKnowledgePointCount());
        data.put("manualImport", true);
        data.put("questionCount", 0);
        data.put("questionMappingSkipped", true);
        return data;
    }

    private CourseKnowledgeSaveResult buildAndSaveFullCourseKnowledge(String courseName,
                                                                      String courseVersion,
                                                                      List<Integer> chapterRange) {
        Map<Integer, CourseKnowledgeResultVO.Chapter> chapterByNo = loadExistingCompleteChapters(
                courseName,
                courseVersion,
                chapterRange
        );
        CourseKnowledgeSaveResult saveResult = emptyCourseKnowledgeSaveResult();

        for (Integer chapterNo : chapterRange) {
            if (chapterByNo.containsKey(chapterNo)) {
                updateTaskStep(courseName, courseVersion, "course_knowledge_agent_skipped_existing_chapter_" + chapterNo);
                continue;
            }

            updateTaskStep(courseName, courseVersion, "course_knowledge_agent_running_chapter_" + chapterNo);
            String requestId = generateRequestId("CK" + chapterNo);
            String chapterJson = runCourseKnowledgeAgentWithRetry(
                    courseName,
                    courseVersion,
                    chapterRange,
                    chapterNo,
                    requestId
            );
            CourseKnowledgeResultVO chapterResult = parseCourseKnowledgeResult(chapterJson);
            CourseKnowledgeResultVO.Chapter chapter = findChapter(chapterResult, chapterNo);
            normalizeChapter(chapter, chapterNo);
            validateCourseChapter(chapter);
            chapterByNo.put(chapterNo, chapter);

            CourseKnowledgeResultVO partialResult = buildMergedCourseKnowledgeResult(
                    courseName,
                    courseVersion,
                    chapterRange,
                    chapterByNo
            );
            updateTaskStep(courseName, courseVersion, "saving_course_knowledge_chapter_" + chapterNo);
            saveResult = saveCourseKnowledgeGraph(
                    courseName,
                    courseVersion,
                    toJson(partialResult),
                    new ArrayList<>(chapterByNo.keySet())
            );
            waitBeforeNextAgentCall("course_knowledge", chapterRange, chapterNo);
        }

        CourseKnowledgeResultVO mergedResult = buildMergedCourseKnowledgeResult(
                courseName,
                courseVersion,
                chapterRange,
                chapterByNo
        );
        validateCourseKnowledgeResult(mergedResult, chapterRange);
        updateTaskStep(courseName, courseVersion, "saving_course_knowledge_finished");
        return saveCourseKnowledgeGraph(
                courseName,
                courseVersion,
                toJson(mergedResult),
                chapterRange
        );
    }

    private CourseKnowledgeResultVO buildMergedCourseKnowledgeResult(String courseName,
                                                                     String courseVersion,
                                                                     List<Integer> chapterRange,
                                                                     Map<Integer, CourseKnowledgeResultVO.Chapter> chapterByNo) {
        CourseKnowledgeResultVO mergedResult = new CourseKnowledgeResultVO();
        mergedResult.setCourseName(courseName);
        mergedResult.setCourseVersion(courseVersion);
        mergedResult.setChapters(new ArrayList<>());
        for (Integer chapterNo : chapterRange) {
            CourseKnowledgeResultVO.Chapter chapter = chapterByNo.get(chapterNo);
            if (chapter != null) {
                mergedResult.getChapters().add(chapter);
            }
        }
        return mergedResult;
    }

    private CourseKnowledgeSaveResult emptyCourseKnowledgeSaveResult() {
        CourseKnowledgeSaveResult saveResult = new CourseKnowledgeSaveResult();
        saveResult.setChapterCount(0);
        saveResult.setKnowledgePointCount(0);
        saveResult.setKnowledgePointNames(new ArrayList<>());
        saveResult.setKnowledgePointNamesByChapter(new LinkedHashMap<>());
        return saveResult;
    }

    private void normalizeAndValidateImportedCourseKnowledge(CourseKnowledgeResultVO result) {
        validateCourseKnowledgeResult(result);
        for (CourseKnowledgeResultVO.Chapter chapter : result.getChapters()) {
            normalizeChapter(chapter, chapter.getChapterNo());
            validateCourseChapter(chapter);
        }
    }

    private List<Integer> collectChapterNos(CourseKnowledgeResultVO result) {
        List<Integer> chapterNos = new ArrayList<>();
        if (result == null || result.getChapters() == null) {
            return chapterNos;
        }
        for (CourseKnowledgeResultVO.Chapter chapter : result.getChapters()) {
            if (chapter.getChapterNo() != null) {
                chapterNos.add(chapter.getChapterNo());
            }
        }
        return chapterNos;
    }

    private Map<Integer, CourseKnowledgeResultVO.Chapter> loadExistingCompleteChapters(String courseName,
                                                                                       String courseVersion,
                                                                                       List<Integer> chapterRange) {
        Map<Integer, CourseKnowledgeResultVO.Chapter> chapterByNo = new LinkedHashMap<>();
        for (Integer chapterNo : chapterRange) {
            CourseKnowledgeResultVO.Chapter chapter = loadExistingCompleteChapter(courseName, courseVersion, chapterNo);
            if (chapter != null) {
                chapterByNo.put(chapterNo, chapter);
            }
        }
        return chapterByNo;
    }

    private CourseKnowledgeResultVO.Chapter loadExistingCompleteChapter(String courseName,
                                                                        String courseVersion,
                                                                        Integer chapterNo) {
        CourseChapter chapterEntity = courseChapterMapper.selectOne(
                new LambdaQueryWrapper<CourseChapter>()
                        .eq(CourseChapter::getCourseName, courseName)
                        .eq(CourseChapter::getCourseVersion, courseVersion)
                        .eq(CourseChapter::getChapterNo, chapterNo)
                        .last("LIMIT 1")
        );
        if (chapterEntity == null) {
            return null;
        }

        List<CourseKnowledgePoint> knowledgePointEntities = courseKnowledgePointMapper.selectList(
                new LambdaQueryWrapper<CourseKnowledgePoint>()
                        .eq(CourseKnowledgePoint::getCourseName, courseName)
                        .eq(CourseKnowledgePoint::getCourseVersion, courseVersion)
                        .eq(CourseKnowledgePoint::getChapterNo, chapterNo)
                        .orderByAsc(CourseKnowledgePoint::getId)
        );
        if (knowledgePointEntities == null || knowledgePointEntities.isEmpty()) {
            return null;
        }

        CourseKnowledgeResultVO.Chapter chapter = new CourseKnowledgeResultVO.Chapter();
        chapter.setChapterNo(chapterEntity.getChapterNo());
        chapter.setChapterTitle(chapterEntity.getChapterTitle());
        chapter.setChapterSummary(chapterEntity.getChapterSummary());
        chapter.setKnowledgePoints(new ArrayList<>());
        for (CourseKnowledgePoint entity : knowledgePointEntities) {
            CourseKnowledgeResultVO.KnowledgePoint knowledgePoint = restoreKnowledgePoint(entity);
            if (knowledgePoint != null && StringUtils.hasText(knowledgePoint.getName())) {
                knowledgePoint.setPrerequisites(loadPrerequisites(courseName, courseVersion, knowledgePoint.getName()));
                chapter.getKnowledgePoints().add(knowledgePoint);
            }
        }
        validateCourseChapter(chapter);
        return chapter;
    }

    private CourseKnowledgeResultVO.KnowledgePoint restoreKnowledgePoint(CourseKnowledgePoint entity) {
        if (entity == null) {
            return null;
        }
        if (StringUtils.hasText(entity.getRawJson())) {
            try {
                return objectMapper.readValue(entity.getRawJson(), CourseKnowledgeResultVO.KnowledgePoint.class);
            } catch (Exception e) {
                log.warn("Failed to restore knowledge point from raw_json, fallback to columns, name={}", entity.getName(), e);
            }
        }

        CourseKnowledgeResultVO.KnowledgePoint knowledgePoint = new CourseKnowledgeResultVO.KnowledgePoint();
        knowledgePoint.setName(entity.getName());
        knowledgePoint.setSummary(entity.getSummary());
        knowledgePoint.setDifficulty(entity.getDifficulty());
        knowledgePoint.setImportance(entity.getImportance());
        knowledgePoint.setCommonMistakes(parseStringList(entity.getCommonMistakes()));
        knowledgePoint.setResourceTypes(parseStringList(entity.getResourceTypes()));
        return knowledgePoint;
    }

    private List<String> loadPrerequisites(String courseName, String courseVersion, String knowledgePointName) {
        List<KnowledgePrerequisite> prerequisites = knowledgePrerequisiteMapper.selectList(
                new LambdaQueryWrapper<KnowledgePrerequisite>()
                        .eq(KnowledgePrerequisite::getCourseName, courseName)
                        .eq(KnowledgePrerequisite::getCourseVersion, courseVersion)
                        .eq(KnowledgePrerequisite::getKnowledgePointName, knowledgePointName)
                        .orderByAsc(KnowledgePrerequisite::getId)
        );
        if (prerequisites == null || prerequisites.isEmpty()) {
            return new ArrayList<>();
        }

        List<String> names = new ArrayList<>();
        for (KnowledgePrerequisite prerequisite : prerequisites) {
            if (StringUtils.hasText(prerequisite.getPrerequisiteName())) {
                names.add(prerequisite.getPrerequisiteName());
            }
        }
        return names;
    }

    private List<String> parseStringList(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<>();
        }
        try {
            return objectMapper.readerForListOf(String.class).readValue(json);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private int runAndSaveQuestionMappings(String courseName,
                                           String courseVersion,
                                           List<Integer> chapterRange,
                                           CourseKnowledgeSaveResult courseSaveResult) {
        int questionCount = 0;
        for (Integer chapterNo : chapterRange) {
            updateTaskStep(courseName, courseVersion, "question_mapping_agent_running_chapter_" + chapterNo);
            String questionRequestId = generateRequestId("QM" + chapterNo);
            List<String> chapterKnowledgePoints = courseSaveResult.getKnowledgePointNamesByChapter().get(chapterNo);
            if (chapterKnowledgePoints == null || chapterKnowledgePoints.isEmpty()) {
                chapterKnowledgePoints = courseSaveResult.getKnowledgePointNames();
            }
            String questionMappingJson = runQuestionMappingAgentWithRetry(
                    courseName,
                    courseVersion,
                    chapterRange,
                    chapterNo,
                    chapterKnowledgePoints,
                    questionRequestId
            );

            updateTaskStep(courseName, courseVersion, "saving_question_mapping_chapter_" + chapterNo);
            questionCount += saveQuestionMappings(courseName, courseVersion, questionMappingJson);
            waitBeforeNextAgentCall("question_mapping", chapterRange, chapterNo);
        }
        return questionCount;
    }

    private String runCourseKnowledgeAgentWithRetry(String courseName,
                                                   String courseVersion,
                                                   List<Integer> chapterRange,
                                                   Integer chapterNo,
                                                   String requestId) {
        for (int attempt = 1; attempt <= AGENT_RATE_LIMIT_MAX_RETRIES; attempt++) {
            try {
                return runSerializedAgentCall(
                        () -> courseKnowledgeAgentClient.run(
                                requestId,
                                courseName,
                                courseVersion,
                                chapterRange,
                                chapterNo
                        ),
                        "course_knowledge_agent_running_chapter_" + chapterNo
                );
            } catch (BusinessException e) {
                waitAndRetryIfRateLimited(
                        e,
                        courseName,
                        courseVersion,
                        "course_knowledge_agent_running_chapter_" + chapterNo,
                        attempt
                );
            }
        }
        throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "课程理解智能体限流重试失败：第 " + chapterNo + " 章");
    }

    private String runQuestionMappingAgentWithRetry(String courseName,
                                                    String courseVersion,
                                                    List<Integer> chapterRange,
                                                    Integer chapterNo,
                                                    List<String> chapterKnowledgePoints,
                                                    String requestId) {
        for (int attempt = 1; attempt <= AGENT_RATE_LIMIT_MAX_RETRIES; attempt++) {
            try {
                return runSerializedAgentCall(
                        () -> questionMappingAgentClient.run(
                                requestId,
                                courseName,
                                courseVersion,
                                chapterRange,
                                chapterNo,
                                chapterKnowledgePoints
                        ),
                        "question_mapping_agent_running_chapter_" + chapterNo
                );
            } catch (BusinessException e) {
                waitAndRetryIfRateLimited(
                        e,
                        courseName,
                        courseVersion,
                        "question_mapping_agent_running_chapter_" + chapterNo,
                        attempt
                );
            }
        }
        throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "习题映射智能体限流重试失败：第 " + chapterNo + " 章");
    }

    private <T> T runSerializedAgentCall(Supplier<T> action, String step) {
        AGENT_CALL_LOCK.lock();
        try {
            waitForGlobalAgentInterval(step);
            try {
                return action.get();
            } finally {
                LAST_AGENT_CALL_FINISHED_AT.set(System.currentTimeMillis());
            }
        } finally {
            AGENT_CALL_LOCK.unlock();
        }
    }

    private void waitForGlobalAgentInterval(String step) {
        long lastFinishedAt = LAST_AGENT_CALL_FINISHED_AT.get();
        if (lastFinishedAt <= 0) {
            return;
        }

        long elapsed = System.currentTimeMillis() - lastFinishedAt;
        long waitMs = AGENT_GLOBAL_INTERVAL_MS - elapsed;
        if (waitMs > 0) {
            sleepForAgentLimit(waitMs, step + "_global_interval");
        }
    }

    private void waitAndRetryIfRateLimited(BusinessException e,
                                           String courseName,
                                           String courseVersion,
                                           String step,
                                           int attempt) {
        if (!isRateLimitError(e)) {
            throw e;
        }
        if (attempt >= AGENT_RATE_LIMIT_MAX_RETRIES) {
            String pausedStep = step + "_rate_limited_paused";
            updateTaskStep(courseName, courseVersion, pausedStep);
            throw new CourseInitPausedException(
                    pausedStep,
                    "智能体持续限流，已保存成功章节；请稍后再次调用本接口，将从数据库中缺失的章节继续。原始错误：" + e.getMessage()
            );
        }

        long delayMs = AGENT_RATE_LIMIT_BASE_DELAY_MS * attempt;
        updateTaskStep(courseName, courseVersion, step + "_rate_limited_wait_" + attempt);
        sleepForAgentLimit(delayMs, step + "_rate_limited_retry_" + attempt);
    }

    private boolean isRateLimitError(BusinessException e) {
        String message = e.getMessage();
        return StringUtils.hasText(message)
                && (message.contains("rate limit")
                || message.contains("Rate limit")
                || message.contains("concurrency limit")
                || message.contains("Concurrency limit")
                || message.contains("concurrency")
                || message.contains("second-level")
                || message.contains("限流")
                || message.contains("频率")
                || message.contains("并发"));
    }

    private void waitBeforeNextAgentCall(String step, List<Integer> chapterRange, Integer chapterNo) {
        if (chapterRange == null || chapterRange.isEmpty()) {
            return;
        }

        int currentIndex = chapterRange.indexOf(chapterNo);
        if (currentIndex >= 0 && currentIndex < chapterRange.size() - 1) {
            sleepForAgentLimit(AGENT_CHAPTER_INTERVAL_MS, step + "_waiting_next_chapter_" + chapterRange.get(currentIndex + 1));
        }
    }

    private void sleepForAgentLimit(long delayMs, String step) {
        if (delayMs <= 0) {
            return;
        }
        log.info("Course initialization waits {} ms for {}", delayMs, step);
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "智能体限流等待被中断：" + step);
        }
    }

    private CourseKnowledgeSaveResult saveCourseKnowledgeGraph(String courseName,
                                                               String courseVersion,
                                                               String graphJson,
                                                               List<Integer> expectedChapterRange) {
        CourseKnowledgeResultVO result = parseCourseKnowledgeResult(graphJson);
        validateCourseKnowledgeResult(result, expectedChapterRange);

        List<String> knowledgePointNames = new ArrayList<>();
        Map<Integer, List<String>> knowledgePointNamesByChapter = new LinkedHashMap<>();
        transactionTemplate.executeWithoutResult(status -> {
            upsertCourseKnowledgeGraph(courseName, courseVersion, graphJson);

            int chapterIndex = 0;
            for (CourseKnowledgeResultVO.Chapter chapter : result.getChapters()) {
                upsertChapter(courseName, courseVersion, chapter, chapterIndex++);
                if (chapter.getKnowledgePoints() == null) {
                    continue;
                }
                List<String> chapterKnowledgePointNames = knowledgePointNamesByChapter.computeIfAbsent(
                        chapter.getChapterNo(),
                        ignored -> new ArrayList<>()
                );
                for (CourseKnowledgeResultVO.KnowledgePoint knowledgePoint : chapter.getKnowledgePoints()) {
                    upsertKnowledgePoint(courseName, courseVersion, chapter, knowledgePoint);
                    knowledgePointNames.add(knowledgePoint.getName());
                    chapterKnowledgePointNames.add(knowledgePoint.getName());
                    insertPrerequisitesIfMissing(courseName, courseVersion, knowledgePoint);
                }
            }
        });

        CourseKnowledgeSaveResult saveResult = new CourseKnowledgeSaveResult();
        saveResult.setChapterCount(result.getChapters().size());
        saveResult.setKnowledgePointCount(knowledgePointNames.size());
        saveResult.setKnowledgePointNames(knowledgePointNames);
        saveResult.setKnowledgePointNamesByChapter(knowledgePointNamesByChapter);
        return saveResult;
    }

    private int saveQuestionMappings(String courseName, String courseVersion, String questionMappingJson) {
        QuestionMappingResultVO result = parseQuestionMappingResult(questionMappingJson);
        validateQuestionMappingResult(result);

        transactionTemplate.executeWithoutResult(status -> {
            for (QuestionMappingResultVO.QuestionMapping item : result.getQuestionMappings()) {
                upsertQuestion(courseName, courseVersion, item);
                insertQuestionKnowledgeMappingsIfMissing(courseName, courseVersion, item);
            }
        });

        return result.getQuestionMappings().size();
    }

    private void upsertCourseKnowledgeGraph(String courseName, String courseVersion, String graphJson) {
        CourseKnowledgeGraph existing = courseKnowledgeGraphMapper.selectOne(
                new LambdaQueryWrapper<CourseKnowledgeGraph>()
                        .eq(CourseKnowledgeGraph::getCourseName, courseName)
                        .eq(CourseKnowledgeGraph::getCourseVersion, courseVersion)
                        .last("LIMIT 1")
        );

        LocalDateTime now = LocalDateTime.now();
        if (existing == null) {
            CourseKnowledgeGraph graph = new CourseKnowledgeGraph();
            graph.setCourseName(courseName);
            graph.setCourseVersion(courseVersion);
            graph.setGraphJson(graphJson);
            graph.setSourceType("agent");
            graph.setIsCurrent(1);
            graph.setCreatedAt(now);
            graph.setUpdatedAt(now);
            courseKnowledgeGraphMapper.insert(graph);
            return;
        }

        existing.setGraphJson(graphJson);
        existing.setSourceType("agent");
        existing.setIsCurrent(1);
        existing.setUpdatedAt(now);
        courseKnowledgeGraphMapper.updateById(existing);
    }

    private void upsertChapter(String courseName,
                               String courseVersion,
                               CourseKnowledgeResultVO.Chapter chapter,
                               int sortOrder) {
        CourseChapter existing = courseChapterMapper.selectOne(
                new LambdaQueryWrapper<CourseChapter>()
                        .eq(CourseChapter::getCourseName, courseName)
                        .eq(CourseChapter::getCourseVersion, courseVersion)
                        .eq(CourseChapter::getChapterNo, chapter.getChapterNo())
                        .last("LIMIT 1")
        );

        LocalDateTime now = LocalDateTime.now();
        CourseChapter entity = existing == null ? new CourseChapter() : existing;
        entity.setCourseName(courseName);
        entity.setCourseVersion(courseVersion);
        entity.setChapterNo(chapter.getChapterNo());
        entity.setChapterTitle(chapter.getChapterTitle());
        entity.setChapterSummary(chapter.getChapterSummary());
        entity.setSortOrder(sortOrder);
        entity.setUpdatedAt(now);

        if (existing == null) {
            entity.setCreatedAt(now);
            courseChapterMapper.insert(entity);
        } else {
            courseChapterMapper.updateById(entity);
        }
    }

    private void upsertKnowledgePoint(String courseName,
                                      String courseVersion,
                                      CourseKnowledgeResultVO.Chapter chapter,
                                      CourseKnowledgeResultVO.KnowledgePoint knowledgePoint) {
        CourseKnowledgePoint existing = courseKnowledgePointMapper.selectOne(
                new LambdaQueryWrapper<CourseKnowledgePoint>()
                        .eq(CourseKnowledgePoint::getCourseName, courseName)
                        .eq(CourseKnowledgePoint::getCourseVersion, courseVersion)
                        .eq(CourseKnowledgePoint::getName, knowledgePoint.getName())
                        .last("LIMIT 1")
        );

        LocalDateTime now = LocalDateTime.now();
        CourseKnowledgePoint entity = existing == null ? new CourseKnowledgePoint() : existing;
        if (!StringUtils.hasText(entity.getKnowledgePointId())) {
            entity.setKnowledgePointId(generateId("KP"));
        }
        entity.setCourseName(courseName);
        entity.setCourseVersion(courseVersion);
        entity.setChapterNo(chapter.getChapterNo());
        entity.setChapterTitle(chapter.getChapterTitle());
        entity.setName(knowledgePoint.getName());
        entity.setSummary(knowledgePoint.getSummary());
        entity.setDifficulty(knowledgePoint.getDifficulty());
        entity.setImportance(knowledgePoint.getImportance());
        entity.setCommonMistakes(toJsonList(knowledgePoint.getCommonMistakes()));
        entity.setResourceTypes(toJsonList(knowledgePoint.getResourceTypes()));
        entity.setRawJson(toJson(knowledgePoint));
        entity.setUpdatedAt(now);

        if (existing == null) {
            entity.setCreatedAt(now);
            courseKnowledgePointMapper.insert(entity);
        } else {
            courseKnowledgePointMapper.updateById(entity);
        }
    }

    private void insertPrerequisitesIfMissing(String courseName,
                                              String courseVersion,
                                              CourseKnowledgeResultVO.KnowledgePoint knowledgePoint) {
        if (knowledgePoint.getPrerequisites() == null) {
            return;
        }

        for (String prerequisite : knowledgePoint.getPrerequisites()) {
            if (!StringUtils.hasText(prerequisite)) {
                continue;
            }
            Long count = knowledgePrerequisiteMapper.selectCount(
                    new LambdaQueryWrapper<KnowledgePrerequisite>()
                            .eq(KnowledgePrerequisite::getCourseName, courseName)
                            .eq(KnowledgePrerequisite::getCourseVersion, courseVersion)
                            .eq(KnowledgePrerequisite::getKnowledgePointName, knowledgePoint.getName())
                            .eq(KnowledgePrerequisite::getPrerequisiteName, prerequisite.trim())
            );
            if (count != null && count > 0) {
                continue;
            }

            KnowledgePrerequisite entity = new KnowledgePrerequisite();
            entity.setCourseName(courseName);
            entity.setCourseVersion(courseVersion);
            entity.setKnowledgePointName(knowledgePoint.getName());
            entity.setPrerequisiteName(prerequisite.trim());
            entity.setRelationType("prerequisite");
            entity.setCreatedAt(LocalDateTime.now());
            knowledgePrerequisiteMapper.insert(entity);
        }
    }

    private void upsertQuestion(String courseName,
                                String courseVersion,
                                QuestionMappingResultVO.QuestionMapping item) {
        QuestionBank existing = questionBankMapper.selectOne(
                new LambdaQueryWrapper<QuestionBank>()
                        .eq(QuestionBank::getCourseName, courseName)
                        .eq(QuestionBank::getCourseVersion, courseVersion)
                        .eq(QuestionBank::getQuestionId, item.getQuestionId())
                        .last("LIMIT 1")
        );

        LocalDateTime now = LocalDateTime.now();
        QuestionBank entity = existing == null ? new QuestionBank() : existing;
        entity.setQuestionId(item.getQuestionId());
        entity.setCourseName(courseName);
        entity.setCourseVersion(courseVersion);
        entity.setChapterNo(item.getChapterNo());
        entity.setChapterTitle(item.getChapterTitle());
        entity.setQuestionType(item.getQuestionType());
        entity.setDifficulty(item.getDifficulty());
        entity.setQuestionText(resolveQuestionText(item));
        entity.setAnswer(item.getAnswer());
        entity.setAnalysis(item.getAnalysis());
        entity.setCommonErrorReason(item.getCommonErrorReason());
        entity.setSuitableFor(toJsonList(item.getSuitableFor()));
        entity.setRawJson(toJson(item));
        entity.setUpdatedAt(now);

        if (existing == null) {
            entity.setCreatedAt(now);
            questionBankMapper.insert(entity);
        } else {
            questionBankMapper.updateById(entity);
        }
    }

    private void insertQuestionKnowledgeMappingsIfMissing(String courseName,
                                                          String courseVersion,
                                                          QuestionMappingResultVO.QuestionMapping item) {
        if (item.getKnowledgePoints() == null) {
            return;
        }

        BigDecimal confidence = item.getMappingConfidence() == null
                ? BigDecimal.ONE
                : item.getMappingConfidence();
        for (String knowledgePoint : item.getKnowledgePoints()) {
            if (!StringUtils.hasText(knowledgePoint)) {
                continue;
            }

            Long count = questionKnowledgeMappingMapper.selectCount(
                    new LambdaQueryWrapper<QuestionKnowledgeMapping>()
                            .eq(QuestionKnowledgeMapping::getCourseName, courseName)
                            .eq(QuestionKnowledgeMapping::getCourseVersion, courseVersion)
                            .eq(QuestionKnowledgeMapping::getQuestionId, item.getQuestionId())
                            .eq(QuestionKnowledgeMapping::getKnowledgePointName, knowledgePoint.trim())
            );
            if (count != null && count > 0) {
                continue;
            }

            QuestionKnowledgeMapping mapping = new QuestionKnowledgeMapping();
            mapping.setCourseName(courseName);
            mapping.setCourseVersion(courseVersion);
            mapping.setQuestionId(item.getQuestionId());
            mapping.setKnowledgePointName(knowledgePoint.trim());
            mapping.setMappingConfidence(confidence);
            mapping.setCreatedAt(LocalDateTime.now());
            questionKnowledgeMappingMapper.insert(mapping);
        }
    }

    private CourseKnowledgeResultVO.Chapter findChapter(CourseKnowledgeResultVO result, Integer chapterNo) {
        if (result == null || result.getChapters() == null || result.getChapters().isEmpty()) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "课程知识智能体未返回章节");
        }
        if (result.getChapters().size() == 1 && result.getChapters().get(0).getChapterNo() == null) {
            result.getChapters().get(0).setChapterNo(chapterNo);
        }
        for (CourseKnowledgeResultVO.Chapter chapter : result.getChapters()) {
            if (chapterNo.equals(chapter.getChapterNo())) {
                return chapter;
            }
        }
        throw new BusinessException(
                ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                "课程理解智能体未返回第 " + chapterNo + " 章"
        );
    }

    private CourseKnowledgeResultVO parseCourseKnowledgeResult(String graphJson) {
        try {
            JsonNode root = objectMapper.readTree(graphJson);
            return parseCourseKnowledgeNode(root);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "课程知识图谱 JSON 解析失败：" + e.getMessage());
        }
    }

    private String resolveImportGraphJson(CourseKnowledgeImportDTO importDTO) {
        JsonNode graphJson = importDTO.getGraphJson();
        if (graphJson == null || graphJson.isNull()) {
            return buildImportGraphJson(importDTO);
        }
        return resolveImportGraphJson(graphJson);
    }

    private String buildImportGraphJson(CourseKnowledgeImportDTO importDTO) {
        JsonNode chapter = importDTO.getChapter();
        JsonNode chapters = importDTO.getChapters();
        if ((chapter == null || chapter.isNull()) && (chapters == null || chapters.isNull())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "graphJson or chapter is required");
        }

        Map<String, Object> graph = new LinkedHashMap<>();
        graph.put("courseName", importDTO.getCourseName());
        if (StringUtils.hasText(importDTO.getCourseVersion())) {
            graph.put("courseVersion", importDTO.getCourseVersion());
        }
        if (chapter != null && !chapter.isNull()) {
            graph.put("chapter", chapter);
        } else {
            graph.put("chapters", chapters);
        }
        return toJson(graph);
    }

    private String resolveImportGraphJson(JsonNode graphJson) {
        if (graphJson == null || graphJson.isNull()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "graphJson or chapter is required");
        }
        if (graphJson.isTextual()) {
            return graphJson.asText();
        }
        return toJson(graphJson);
    }

    private CourseKnowledgeResultVO parseCourseKnowledgeNode(JsonNode node) throws JsonProcessingException {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (node.isArray()) {
            CourseKnowledgeResultVO arrayResult = new CourseKnowledgeResultVO();
            arrayResult.setChapters(new ArrayList<>());
            for (JsonNode chapterNode : node) {
                arrayResult.getChapters().add(objectMapper.treeToValue(chapterNode, CourseKnowledgeResultVO.Chapter.class));
            }
            return arrayResult;
        }

        for (String wrapperField : List.of("courseKnowledge", "course_knowledge", "data", "result")) {
            JsonNode wrapperNode = node.get(wrapperField);
            if (wrapperNode != null && !wrapperNode.isNull()) {
                return parseCourseKnowledgeNode(wrapperNode);
            }
        }
        JsonNode outputNode = node.get("output");
        if (outputNode != null && outputNode.isTextual() && StringUtils.hasText(outputNode.asText())) {
            return parseCourseKnowledgeResult(outputNode.asText());
        }
        if (outputNode != null && outputNode.isObject()) {
            return parseCourseKnowledgeNode(outputNode);
        }

        CourseKnowledgeResultVO result = objectMapper.treeToValue(node, CourseKnowledgeResultVO.class);
        if (result != null && result.getChapters() != null && !result.getChapters().isEmpty()) {
            return result;
        }

        CourseKnowledgeResultVO.Chapter chapter = objectMapper.treeToValue(node, CourseKnowledgeResultVO.Chapter.class);
        if (looksLikeChapter(chapter)) {
            CourseKnowledgeResultVO wrappedResult = new CourseKnowledgeResultVO();
            wrappedResult.setCourseName(result == null ? null : result.getCourseName());
            wrappedResult.setCourseVersion(result == null ? null : result.getCourseVersion());
            wrappedResult.setChapters(new ArrayList<>(List.of(chapter)));
            return wrappedResult;
        }
        return result;
    }

    private boolean looksLikeChapter(CourseKnowledgeResultVO.Chapter chapter) {
        return chapter != null
                && (chapter.getChapterNo() != null
                || StringUtils.hasText(chapter.getChapterTitle())
                || StringUtils.hasText(chapter.getChapterSummary())
                || (chapter.getKnowledgePoints() != null && !chapter.getKnowledgePoints().isEmpty()));
    }

    private void normalizeChapter(CourseKnowledgeResultVO.Chapter chapter, Integer fallbackChapterNo) {
        if (chapter == null) {
            return;
        }
        if (chapter.getChapterNo() == null) {
            chapter.setChapterNo(fallbackChapterNo);
        }
        if (!StringUtils.hasText(chapter.getChapterTitle()) && chapter.getChapterNo() != null) {
            chapter.setChapterTitle("第 " + chapter.getChapterNo() + " 章");
        }
        if (chapter.getChapterSummary() == null) {
            chapter.setChapterSummary("");
        }
        if (chapter.getKnowledgePoints() != null) {
            chapter.getKnowledgePoints().removeIf(knowledgePoint ->
                    knowledgePoint == null || !StringUtils.hasText(knowledgePoint.getName())
            );
        }
    }

    private QuestionMappingResultVO parseQuestionMappingResult(String questionMappingJson) {
        try {
            return objectMapper.readValue(questionMappingJson, QuestionMappingResultVO.class);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "习题映射 JSON 解析失败：" + e.getMessage());
        }
    }

    private void validateCourseKnowledgeResult(CourseKnowledgeResultVO result) {
        if (result == null || result.getChapters() == null || result.getChapters().isEmpty()) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "课程知识智能体未返回章节");
        }

        Set<Integer> chapterNos = new HashSet<>();
        for (CourseKnowledgeResultVO.Chapter chapter : result.getChapters()) {
            normalizeChapter(chapter, null);
            validateCourseChapter(chapter);
            if (!chapterNos.add(chapter.getChapterNo())) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "课程理解智能体返回了重复章节：" + chapter.getChapterNo());
            }
        }
    }

    private void validateCourseChapter(CourseKnowledgeResultVO.Chapter chapter) {
        if (chapter == null || chapter.getChapterNo() == null || !StringUtils.hasText(chapter.getChapterTitle())) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "课程章节编号或标题为空");
        }
        if (chapter.getKnowledgePoints() == null || chapter.getKnowledgePoints().isEmpty()) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "课程章节缺少知识点");
        }
        for (CourseKnowledgeResultVO.KnowledgePoint knowledgePoint : chapter.getKnowledgePoints()) {
            if (!StringUtils.hasText(knowledgePoint.getName())) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "知识点名称不能为空");
            }
        }
    }

    private void validateCourseKnowledgeResult(CourseKnowledgeResultVO result, List<Integer> expectedChapterRange) {
        validateCourseKnowledgeResult(result);

        Set<Integer> actualChapterNos = new HashSet<>();
        for (CourseKnowledgeResultVO.Chapter chapter : result.getChapters()) {
            actualChapterNos.add(chapter.getChapterNo());
        }
        for (Integer expectedChapterNo : expectedChapterRange) {
            if (!actualChapterNos.contains(expectedChapterNo)) {
                throw new BusinessException(
                        ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                        "课程理解智能体未返回第 " + expectedChapterNo + " 章"
                );
            }
        }
    }

    private void validateQuestionMappingResult(QuestionMappingResultVO result) {
        if (result == null || result.getQuestionMappings() == null || result.getQuestionMappings().isEmpty()) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "习题映射智能体未返回题目");
        }

        for (QuestionMappingResultVO.QuestionMapping item : result.getQuestionMappings()) {
            if (!StringUtils.hasText(item.getQuestionId())) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "题目 ID 不能为空");
            }
            if (!StringUtils.hasText(resolveQuestionText(item))) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "题干不能为空");
            }
        }
    }

    private CourseInitTask findTask(String courseName, String courseVersion) {
        return courseInitTaskMapper.selectOne(
                new LambdaQueryWrapper<CourseInitTask>()
                        .eq(CourseInitTask::getCourseName, courseName)
                        .eq(CourseInitTask::getCourseVersion, courseVersion)
                        .last("LIMIT 1")
        );
    }

    private void updateTaskRunning(String courseName, String courseVersion, String step) {
        CourseInitTask task = findTask(courseName, courseVersion);
        LocalDateTime now = LocalDateTime.now();
        if (task == null) {
            task = new CourseInitTask();
            task.setCourseName(courseName);
            task.setCourseVersion(courseVersion);
            task.setCreatedAt(now);
        }
        task.setStatus("running");
        task.setCurrentStep(step);
        task.setErrorMessage("");
        task.setStartedAt(now);
        task.setFinishedAt(null);
        task.setUpdatedAt(now);
        if (task.getId() == null) {
            courseInitTaskMapper.insert(task);
        } else {
            courseInitTaskMapper.update(null,
                    new LambdaUpdateWrapper<CourseInitTask>()
                            .eq(CourseInitTask::getId, task.getId())
                            .set(CourseInitTask::getStatus, "running")
                            .set(CourseInitTask::getCurrentStep, step)
                            .set(CourseInitTask::getErrorMessage, "")
                            .set(CourseInitTask::getStartedAt, now)
                            .set(CourseInitTask::getFinishedAt, null)
                            .set(CourseInitTask::getUpdatedAt, now)
            );
        }
    }

    private void updateTaskStep(String courseName, String courseVersion, String step) {
        CourseInitTask task = findTask(courseName, courseVersion);
        if (task == null) {
            updateTaskRunning(courseName, courseVersion, step);
            return;
        }
        task.setCurrentStep(step);
        task.setUpdatedAt(LocalDateTime.now());
        courseInitTaskMapper.updateById(task);
    }

    private CourseInitTask updateTaskSuccess(String courseName, String courseVersion) {
        CourseInitTask task = findTask(courseName, courseVersion);
        if (task == null) {
            updateTaskRunning(courseName, courseVersion, "finished");
            task = findTask(courseName, courseVersion);
        }
        task.setStatus("success");
        task.setCurrentStep("finished");
        task.setErrorMessage("");
        task.setFinishedAt(LocalDateTime.now());
        task.setUpdatedAt(LocalDateTime.now());
        courseInitTaskMapper.updateById(task);
        return task;
    }

    private void updateTaskFailed(String courseName, String courseVersion, String errorMessage) {
        CourseInitTask task = findTask(courseName, courseVersion);
        if (task == null) {
            updateTaskRunning(courseName, courseVersion, "failed");
            task = findTask(courseName, courseVersion);
        }
        task.setStatus("failed");
        task.setCurrentStep("failed");
        task.setErrorMessage(errorMessage);
        task.setFinishedAt(LocalDateTime.now());
        task.setUpdatedAt(LocalDateTime.now());
        courseInitTaskMapper.updateById(task);
    }

    private CourseInitTask updateTaskPaused(String courseName,
                                            String courseVersion,
                                            String currentStep,
                                            String errorMessage) {
        CourseInitTask task = findTask(courseName, courseVersion);
        LocalDateTime now = LocalDateTime.now();
        if (task == null) {
            task = new CourseInitTask();
            task.setCourseName(courseName);
            task.setCourseVersion(courseVersion);
            task.setCreatedAt(now);
            task.setStartedAt(now);
            task.setStatus("paused");
            task.setCurrentStep(currentStep);
            task.setErrorMessage(errorMessage);
            task.setUpdatedAt(now);
            courseInitTaskMapper.insert(task);
            return task;
        }

        courseInitTaskMapper.update(null,
                new LambdaUpdateWrapper<CourseInitTask>()
                        .eq(CourseInitTask::getId, task.getId())
                        .set(CourseInitTask::getStatus, "paused")
                        .set(CourseInitTask::getCurrentStep, currentStep)
                        .set(CourseInitTask::getErrorMessage, errorMessage)
                        .set(CourseInitTask::getFinishedAt, null)
                        .set(CourseInitTask::getUpdatedAt, now)
        );
        return findTask(courseName, courseVersion);
    }

    private Map<String, Object> buildTaskResponse(CourseInitTask task) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("courseName", task.getCourseName());
        data.put("courseVersion", task.getCourseVersion());
        data.put("status", task.getStatus());
        data.put("currentStep", task.getCurrentStep());
        data.put("errorMessage", task.getErrorMessage() == null ? "" : task.getErrorMessage());
        data.put("startedAt", task.getStartedAt());
        data.put("finishedAt", task.getFinishedAt());
        return data;
    }

    private void appendCourseKnowledgeProgress(Map<String, Object> data,
                                               String courseName,
                                               String courseVersion,
                                               List<Integer> chapterRange) {
        List<Integer> completedChapters = new ArrayList<>();
        List<Integer> missingChapters = new ArrayList<>();
        int knowledgePointCount = 0;
        for (Integer chapterNo : chapterRange) {
            long chapterCount = countChapter(courseName, courseVersion, chapterNo);
            long pointCount = countKnowledgePoints(courseName, courseVersion, chapterNo);
            if (chapterCount > 0 && pointCount > 0) {
                completedChapters.add(chapterNo);
                knowledgePointCount += (int) pointCount;
            } else {
                missingChapters.add(chapterNo);
            }
        }

        data.put("chapterRange", chapterRange);
        data.put("completedChapters", completedChapters);
        data.put("missingChapters", missingChapters);
        data.put("nextChapterNo", missingChapters.isEmpty() ? null : missingChapters.get(0));
        data.put("chapterCount", completedChapters.size());
        data.put("knowledgePointCount", knowledgePointCount);
    }

    private long countChapter(String courseName, String courseVersion, Integer chapterNo) {
        Long count = courseChapterMapper.selectCount(
                new LambdaQueryWrapper<CourseChapter>()
                        .eq(CourseChapter::getCourseName, courseName)
                        .eq(CourseChapter::getCourseVersion, courseVersion)
                        .eq(CourseChapter::getChapterNo, chapterNo)
        );
        return count == null ? 0 : count;
    }

    private long countKnowledgePoints(String courseName, String courseVersion, Integer chapterNo) {
        Long count = courseKnowledgePointMapper.selectCount(
                new LambdaQueryWrapper<CourseKnowledgePoint>()
                        .eq(CourseKnowledgePoint::getCourseName, courseName)
                        .eq(CourseKnowledgePoint::getCourseVersion, courseVersion)
                        .eq(CourseKnowledgePoint::getChapterNo, chapterNo)
        );
        return count == null ? 0 : count;
    }

    private List<Integer> resolveChapterRange() {
        return FULL_CHAPTER_RANGE;
    }

    private boolean hasCompleteCourseKnowledge(String courseName, String courseVersion, List<Integer> chapterRange) {
        CourseKnowledgeGraph graph = courseKnowledgeGraphMapper.selectOne(
                new LambdaQueryWrapper<CourseKnowledgeGraph>()
                        .eq(CourseKnowledgeGraph::getCourseName, courseName)
                        .eq(CourseKnowledgeGraph::getCourseVersion, courseVersion)
                        .last("LIMIT 1")
        );
        if (graph == null || !StringUtils.hasText(graph.getGraphJson())) {
            return false;
        }
        try {
            validateCourseKnowledgeResult(parseCourseKnowledgeResult(graph.getGraphJson()), chapterRange);
        } catch (BusinessException e) {
            return false;
        }

        for (Integer chapterNo : chapterRange) {
            Long chapterCount = courseChapterMapper.selectCount(
                    new LambdaQueryWrapper<CourseChapter>()
                            .eq(CourseChapter::getCourseName, courseName)
                            .eq(CourseChapter::getCourseVersion, courseVersion)
                            .eq(CourseChapter::getChapterNo, chapterNo)
            );
            if (chapterCount == null || chapterCount == 0) {
                return false;
            }

            Long knowledgePointCount = courseKnowledgePointMapper.selectCount(
                    new LambdaQueryWrapper<CourseKnowledgePoint>()
                            .eq(CourseKnowledgePoint::getCourseName, courseName)
                            .eq(CourseKnowledgePoint::getCourseVersion, courseVersion)
                            .eq(CourseKnowledgePoint::getChapterNo, chapterNo)
            );
            if (knowledgePointCount == null || knowledgePointCount == 0) {
                return false;
            }
        }
        return true;
    }

    private String resolveCourseVersion(String courseVersion) {
        return StringUtils.hasText(courseVersion) ? courseVersion.trim() : DEFAULT_COURSE_VERSION;
    }

    private String resolveQuestionText(QuestionMappingResultVO.QuestionMapping item) {
        if (StringUtils.hasText(item.getQuestionText())) {
            return item.getQuestionText();
        }
        return item.getQuestion();
    }

    private String toJsonList(List<String> list) {
        return toJson(list == null ? List.of() : list);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "课程初始化数据序列化失败");
        }
    }

    private String generateId(String prefix) {
        return prefix + UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 16)
                .toUpperCase();
    }

    private String generateRequestId(String prefix) {
        return prefix + UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 16)
                .toUpperCase();
    }

    private static class CourseKnowledgeSaveResult {
        private int chapterCount;
        private int knowledgePointCount;
        private List<String> knowledgePointNames;
        private Map<Integer, List<String>> knowledgePointNamesByChapter;

        public int getChapterCount() {
            return chapterCount;
        }

        public void setChapterCount(int chapterCount) {
            this.chapterCount = chapterCount;
        }

        public int getKnowledgePointCount() {
            return knowledgePointCount;
        }

        public void setKnowledgePointCount(int knowledgePointCount) {
            this.knowledgePointCount = knowledgePointCount;
        }

        public List<String> getKnowledgePointNames() {
            return knowledgePointNames;
        }

        public void setKnowledgePointNames(List<String> knowledgePointNames) {
            this.knowledgePointNames = knowledgePointNames;
        }

        public Map<Integer, List<String>> getKnowledgePointNamesByChapter() {
            return knowledgePointNamesByChapter;
        }

        public void setKnowledgePointNamesByChapter(Map<Integer, List<String>> knowledgePointNamesByChapter) {
            this.knowledgePointNamesByChapter = knowledgePointNamesByChapter;
        }
    }

    private static class CourseInitPausedException extends RuntimeException {
        private final String step;

        CourseInitPausedException(String step, String message) {
            super(message);
            this.step = step;
        }

        public String getStep() {
            return step;
        }
    }
}
