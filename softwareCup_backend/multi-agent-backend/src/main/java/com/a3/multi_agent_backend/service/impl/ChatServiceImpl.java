package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.agent.AgentEngineSelection;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog;
import com.a3.multi_agent_backend.agent.retrieval.Bm25CourseRetrieval;
import com.a3.multi_agent_backend.agent.retrieval.CourseCitationAccess;
import com.a3.multi_agent_backend.agent.run.AgentRunStore;
import com.a3.multi_agent_backend.agent.run.AgentRun;
import com.a3.multi_agent_backend.agent.run.NativeChatAgent;
import com.a3.multi_agent_backend.agent.verification.VerifiedCourseQa;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.mapper.ChatArtifactMapper;
import com.a3.multi_agent_backend.mapper.ChatMessageMapper;
import com.a3.multi_agent_backend.mapper.ChatSessionMapper;
import com.a3.multi_agent_backend.mapper.StageTaskMapper;
import com.a3.multi_agent_backend.model.dto.BuildProfileDTO;
import com.a3.multi_agent_backend.model.dto.ChatHistoryQueryDTO;
import com.a3.multi_agent_backend.model.dto.ChatSendDTO;
import com.a3.multi_agent_backend.model.dto.LearningAssessmentDTO;
import com.a3.multi_agent_backend.model.dto.ProfileResumeDTO;
import com.a3.multi_agent_backend.model.entity.ChatArtifact;
import com.a3.multi_agent_backend.model.entity.ChatMessage;
import com.a3.multi_agent_backend.model.entity.ChatSession;
import com.a3.multi_agent_backend.model.entity.StageTask;
import com.a3.multi_agent_backend.model.vo.ChatMessageVO;
import com.a3.multi_agent_backend.model.vo.ChatSendVO;
import com.a3.multi_agent_backend.model.vo.ChatSessionVO;
import com.a3.multi_agent_backend.service.ChatArtifactService;
import com.a3.multi_agent_backend.service.ChatService;
import com.a3.multi_agent_backend.service.AnswerTrustService;
import com.a3.multi_agent_backend.service.ContentSafetyService;
import com.a3.multi_agent_backend.service.CourseEvidenceService;
import com.a3.multi_agent_backend.service.LearningPathService;
import com.a3.multi_agent_backend.service.LearningProfileService;
import com.a3.multi_agent_backend.service.ModelRouterService;
import com.a3.multi_agent_backend.service.PhotoQuestionImageStorageService;
import com.a3.multi_agent_backend.service.agent.BusinessWorkflowAgentClient;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

@Service
@Slf4j
public class ChatServiceImpl implements ChatService {

    private static final String ROLE_USER = "user";
    private static final String ROLE_ASSISTANT = "assistant";

    private static final String MODE_AUTO = "auto";
    private static final String MODE_PROFILE_BUILD = "profile_build";
    private static final String MODE_PROFILE_UPDATE = "profile_update";
    private static final String MODE_PATH_BUILD = "path_build";
    private static final String MODE_PATH_UPDATE = "path_update";
    private static final String MODE_DAILY_PLAN_BUILD = "daily_plan_build";
    private static final String MODE_DAILY_PLAN_UPDATE = "daily_plan_update";
    private static final String MODE_LEARNING_QA = "learning_qa";
    private static final String MODE_LEARNING_EVALUATION = "learning_evaluation";

    private static final String LOCAL_PROFILE_UPDATE_EVENT_PREFIX = "local-profile-update:";
    private static final String LOCAL_PATH_UPDATE_EVENT_PREFIX = "local-path-update:";
    private static final String LOCAL_PATH_BUILD_TIME_EVENT_PREFIX = "local-path-build-time:";
    private static final String LOCAL_PATH_BUILD_TASK_EVENT_PREFIX = "local-path-build-task:";
    private static final String LOCAL_DAILY_PLAN_UPDATE_EVENT_PREFIX = "local-daily-plan-update:";
    private static final String ROUTER_CLARIFY_EVENT_PREFIX = "router-clarify:";

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 50;
	private static final int MAX_SESSION_TITLE_LENGTH = 20;
    private static final double PHOTO_QA_MIN_CONFIDENCE = 0.55;

    @Autowired
    private ChatSessionMapper chatSessionMapper;

    @Autowired
    private ChatMessageMapper chatMessageMapper;

    @Autowired
    private ChatArtifactMapper chatArtifactMapper;

    @Autowired
    private StageTaskMapper stageTaskMapper;

    @Autowired
    private LearningProfileService learningProfileService;

    @Autowired
    private LearningPathService learningPathService;

    @Autowired
    private ChatArtifactService chatArtifactService;

    @Autowired
    private BusinessWorkflowAgentClient businessWorkflowAgentClient;

    @Autowired
    private ModelRouterService modelRouterService;

    @Autowired
    private PhotoQuestionImageStorageService photoQuestionImageStorageService;

    @Autowired
    private ContentSafetyService contentSafetyService;

    @Autowired
    private CourseEvidenceService courseEvidenceService;

    @Autowired
    private AnswerTrustService answerTrustService;

    @Autowired
    private PublicCourseCatalog publicCourseCatalog;

    @Autowired
    private CourseCitationAccess courseCitationAccess;

    @Autowired
    private ChatConversationContext conversationContext;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private AgentRunStore agentRunStore;

    @Autowired
    private NativeChatAgent nativeChatAgent;
    @org.springframework.beans.factory.annotation.Autowired
    private com.a3.multi_agent_backend.agent.run.StarConversationAgent starConversationAgent;

    @Autowired
    private AgentEngineSelection engine;

    @Autowired
    private com.a3.multi_agent_backend.agent.credential.AgentModelConfigService modelConfigs;

    @Override
    public ChatSendVO sendMessage(ChatSendDTO chatSendDTO) {
        return sendMessage(chatSendDTO, () -> false, stage -> {});
    }

    @Override
    public ChatSendVO sendMessage(ChatSendDTO chatSendDTO, BooleanSupplier cancellation,
                                  Consumer<VerifiedCourseQa.Stage> progress) {
        return sendMessage(chatSendDTO, cancellation, progress, run -> {});
    }

    @Override
    public ChatSendVO sendMessage(ChatSendDTO chatSendDTO, BooleanSupplier cancellation,
                                  Consumer<VerifiedCourseQa.Stage> progress, Consumer<AgentRun.View> activeRun) {
        String userId = getCurrentUserId();
        if (chatSendDTO == null || !StringUtils.hasText(chatSendDTO.getContent())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "消息内容不能为空");
        }

        String content = chatSendDTO.getContent().trim();
        ContentSafetyService.SafetyCheckResult inputSafety = contentSafetyService.checkInput(content);
        if (!inputSafety.allowed()) {
            throw new BusinessException(ErrorCode.FORBIDDEN_ERROR.getCode(), inputSafety.message());
        }
        content = inputSafety.safeText();
        if (!engine.nativeEngine() || !NativeChatAgent.permitsWithoutModel(chatSendDTO, content)) {
            modelConfigs.requireEnabled(userId);
        }
        String mode = normalizeMode(chatSendDTO.getMode());
        boolean scopedQuestion = MODE_LEARNING_QA.equals(mode) && chatSendDTO.getCourseKnowledgeId() != null;
        boolean startOperation = Boolean.TRUE.equals(chatSendDTO.getStartOperation());
        boolean revisingProfileDraft = MODE_PROFILE_UPDATE.equals(mode)
                && StringUtils.hasText(chatSendDTO.getSourceArtifactId());
        if (!engine.nativeEngine()) {
            validateRequest(chatSendDTO, mode, startOperation, revisingProfileDraft);
        }
        PublicCourseCatalog.Course course = scopedQuestion
                ? publicCourseCatalog.require(chatSendDTO.getCourseKnowledgeId()) : null;
        if ((engine.nativeEngine() || course != null) && content.length() > 2_000) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请将单条消息控制在 2000 字以内");
        }

        boolean newSession = !StringUtils.hasText(chatSendDTO.getSessionId());
        String question = content;
        ChatMessage userMessage = transactionTemplate.execute(status -> {
            ChatSession session = getOrCreateSession(userId, chatSendDTO.getSessionId(), question);
            return saveMessage(session.getId(), userId, ROLE_USER, question, null);
        });
        String sessionId = userMessage.getSessionId();

        AgentCallOutcome outcome;
        if (engine.nativeEngine()) {
            var turn = nativeChatAgent.reply(userId, sessionId, userMessage.getId(), chatSendDTO, content, cancellation, progress, activeRun);
            outcome = new AgentCallOutcome(turn.payload(), turn.operation(), turn.taskId());
        } else {
            outcome = callAgent(chatSendDTO, content, mode, sessionId, userId, revisingProfileDraft, course);
        }
        Map<String, Object> agentData = new LinkedHashMap<>(outcome.payload());
        String effectiveMode = effectiveMode(mode, agentData);
        boolean needReply = Boolean.TRUE.equals(agentData.get("needReply"));
        String eventId = needReply ? stringValue(agentData.get("eventId")) : null;
        if (engine.nativeEngine() && MODE_LEARNING_QA.equals(effectiveMode) && eventId != null
                && eventId.startsWith("native-wait:") && cancellation.getAsBoolean()) {
            // Recovery waits for the worker's durable final message. A disconnected stream must not
            // publish a placeholder that looks like a completed turn to history readers.
            throw new BusinessException(499, "连接已中断，答疑仍在处理");
        }

        return transactionTemplate.execute(status -> {
            ChatSession session = lockOwnedSession(sessionId, userId);
            if (agentData.get("qaMessageId") instanceof String messageId) {
                return completedQaReply(session, userMessage, messageId, inputSafety);
            }
            if (engine.nativeEngine() && nativeChatAgent.hasDraft(agentData)
                    && !nativeChatAgent.currentDraft(userId, sessionId, agentData)) {
                throw new BusinessException(409, "草稿状态已变化，请继续当前会话");
            }
            restoreProfileBuildCourseName(effectiveMode, agentData, needReply, session, userId);
            refreshSessionTitle(session, userId, chatSendDTO, effectiveMode, agentData, newSession);

            String assistantContent = buildAssistantContent(effectiveMode, agentData, needReply);
            ContentSafetyService.SafetyCheckResult outputSafety = contentSafetyService.checkOutput(assistantContent);
            if (!outputSafety.allowed()) {
                assistantContent = outputSafety.message();
            } else {
                assistantContent = outputSafety.safeText();
            }
            ChatMessage assistant = saveMessage(sessionId, userId, ROLE_ASSISTANT, assistantContent, eventId);
            Map<String, Object> artifact = null;
            if (outputSafety.allowed() && !needReply) {
                Map<String, Object> citations = citationArtifactPayload(effectiveMode, agentData);
                if (!citations.isEmpty()) {
                    artifact = chatArtifactService.createArtifact(
                            userId, sessionId, assistant.getId(), "source_citations", "reference", null, citations);
                } else if (shouldCreateArtifact(mode, agentData)) {
                    artifact = chatArtifactService.createArtifact(userId, sessionId, assistant.getId(),
                            artifactTypeForMode(effectiveMode, agentData), outcome.operationType(),
                            outcome.targetTaskId(), agentData);
                    if (revisingProfileDraft && (!engine.nativeEngine() || !nativeChatAgent.hasDraft(agentData))) {
                        chatArtifactService.markSuperseded(chatSendDTO.getSourceArtifactId(), sessionId);
                    }
                }
            }

            session.setUpdateTime(LocalDateTime.now());
            chatSessionMapper.updateById(session);

            ChatSendVO result = new ChatSendVO();
            result.setSessionId(sessionId);
            result.setSessionTitle(session.getTitle());
            result.setMode(effectiveMode);
            result.setResultType(resultTypeForMode(effectiveMode, agentData));
            result.setNeedReply(needReply);
            result.setEventId(eventId);
            if (engine.nativeEngine()) {
                result.setPendingContext(nativeChatAgent.pendingContext(userId, sessionId));
            }
            result.setProfile(needReply ? null : agentData);
            result.setArtifact(artifact);
            result.setUserMessage(toMessageVO(userMessage));
            ChatMessageVO assistantMessage = toMessageVO(assistant);
            assistantMessage.setArtifact(artifact);
            result.setAssistantMessage(assistantMessage);
            result.setSafety(Map.of("input", inputSafety.toMap(), "output", outputSafety.toMap()));
            result.setTrust(mapValue(agentData.get("trust")));
            return result;
        });
    }

    @Override
    public Map<String, Object> answerPhotoQuestion(MultipartFile file, String sessionId) {
        String userId = getCurrentUserId();
        if (StringUtils.hasText(sessionId)) {
            assertSessionOwner(sessionId, userId);
        }
        var image = photoQuestionImageStorageService.readUpload(file);
        Map<String, Object> qaResult = starConversationAgent.image(image.dataUrl());

        String question = stringValue(qaResult.get("question"));
        String answer = stringValue(qaResult.get("answer"));
        String analysis = stringValue(qaResult.get("analysis"));
        double confidence = normalizeConfidence(qaResult.get("confidence"));
        boolean needsRetake = booleanValue(qaResult.get("needsRetake"))
                || confidence < PHOTO_QA_MIN_CONFIDENCE
                || !StringUtils.hasText(question)
                || !StringUtils.hasText(answer);
        String retakeReason = stringValue(qaResult.get("retakeReason"));
        if (needsRetake && !StringUtils.hasText(retakeReason)) {
            retakeReason = confidence < PHOTO_QA_MIN_CONFIDENCE
                    ? "图片清晰度或题目完整度不足，暂时无法可靠识别。"
                    : "没有识别到完整、可直接作答的题目。";
        }

        String candidate = needsRetake ? "这张图片暂时无法可靠识别，请重新拍摄后再试。" : answer;
        ContentSafetyService.SafetyCheckResult outputSafety = contentSafetyService.checkOutput(candidate);
        String assistantContent = outputSafety.allowed() ? outputSafety.safeText() : outputSafety.message();
        if (!outputSafety.allowed()) {
            needsRetake = true;
            retakeReason = outputSafety.message();
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("question", question);
        payload.put("answer", needsRetake ? "" : answer);
        payload.put("analysis", needsRetake ? "" : analysis);
        payload.put("knowledgePoints", stringList(qaResult.get("knowledgePoints")));
        payload.put("confidence", confidence);
        payload.put("needsRetake", needsRetake);
        payload.put("retakeReason", needsRetake ? retakeReason : "");
        payload.put("provider", qaResult.get("provider"));
        payload.put("safety", outputSafety.toMap());
        payload.put("trust", Map.of(
                "passed", !needsRetake,
                "status", needsRetake ? "insufficient_visual_evidence" : "confidence_checked",
                "confidence", confidence,
                "message", needsRetake ? retakeReason : "图片完整度和模型置信度检查通过"
        ));

        String title = StringUtils.hasText(question) ? "拍照答疑 · " + question : "拍照答疑 · 待重新识别题目";
        return transactionTemplate.execute(status -> {
            ChatSession session = getOrCreateSession(userId, sessionId, title);
            String id = session.getId();
            String imageId = photoQuestionImageStorageService.save(userId, id, image);
            payload.put("imageId", imageId);
            ChatMessage userMessage = saveMessage(id, userId, ROLE_USER, "[图片]", null);
            ChatMessageVO user = toMessageVO(userMessage);
            user.setArtifact(chatArtifactService.createArtifact(userId, id, userMessage.getId(),
                    "photo_qa_image", "upload", null, Map.of("imageId", imageId)));

            ChatMessage assistantMessage = saveMessage(id, userId, ROLE_ASSISTANT, assistantContent, null);
            ChatMessageVO assistant = toMessageVO(assistantMessage);
            assistant.setArtifact(chatArtifactService.createArtifact(userId, id, assistantMessage.getId(),
                    "photo_qa", "answer", null, payload));

            session.setUpdateTime(LocalDateTime.now());
            chatSessionMapper.updateById(session);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("sessionId", id);
            data.put("provider", payload.get("provider"));
            data.put("answer", assistantContent);
            data.put("safety", Map.of("output", outputSafety.toMap()));
            data.put("trust", payload.get("trust"));
            data.put("photoQa", payload);
            data.put("userMessage", user);
            data.put("assistantMessage", assistant);
            return data;
        });
    }

    @Override
    public List<ChatSessionVO> listSessions() {
        String userId = getCurrentUserId();
        List<ChatSession> sessions = chatSessionMapper.selectList(
                new LambdaQueryWrapper<ChatSession>()
                        .eq(ChatSession::getUserId, userId)
                        .orderByDesc(ChatSession::getUpdateTime)
        );
        return sessions.stream().map(this::toSessionVO).toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteSession(String sessionId) {
        String userId = getCurrentUserId();
        lockOwnedSession(sessionId, userId);
        agentRunStore.deleteForSession(userId, sessionId);
        photoQuestionImageStorageService.deleteForSession(userId, sessionId);
        chatArtifactMapper.delete(
                new LambdaQueryWrapper<ChatArtifact>()
                        .eq(ChatArtifact::getSessionId, sessionId)
                        .eq(ChatArtifact::getUserId, userId)
        );
        chatMessageMapper.delete(
                new LambdaQueryWrapper<ChatMessage>()
                        .eq(ChatMessage::getSessionId, sessionId)
                        .eq(ChatMessage::getUserId, userId)
        );
        chatSessionMapper.deleteById(sessionId);
    }

    @Override
    public List<ChatMessageVO> listMessages(ChatHistoryQueryDTO queryDTO) {
        String userId = getCurrentUserId();
        if (queryDTO == null || !StringUtils.hasText(queryDTO.getSessionId())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "会话 ID 不能为空");
        }

        String sessionId = queryDTO.getSessionId();
        assertSessionOwner(sessionId, userId);

        int limit = normalizeLimit(queryDTO.getLimit());
        LambdaQueryWrapper<ChatMessage> queryWrapper = new LambdaQueryWrapper<ChatMessage>()
                .eq(ChatMessage::getUserId, userId)
                .eq(ChatMessage::getSessionId, sessionId)
                .orderByDesc(ChatMessage::getCreateTime)
                // A user message and its reply may share the same database timestamp.
                .orderByAsc(ChatMessage::getRole)
                .orderByDesc(ChatMessage::getId)
                .last("LIMIT " + limit);

        if (StringUtils.hasText(queryDTO.getBeforeId())) {
            ChatMessage cursor = chatMessageMapper.selectOne(
                    new LambdaQueryWrapper<ChatMessage>()
                            .eq(ChatMessage::getId, queryDTO.getBeforeId())
                            .eq(ChatMessage::getUserId, userId)
                            .eq(ChatMessage::getSessionId, sessionId)
                            .last("LIMIT 1")
            );
            if (cursor == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "游标消息不存在");
            }
            queryWrapper.lt(ChatMessage::getCreateTime, cursor.getCreateTime());
        }

        List<ChatMessage> messages = chatMessageMapper.selectList(queryWrapper);
        Collections.reverse(messages);
        Map<String, Map<String, Object>> artifacts = chatArtifactService.findByMessageIds(
                messages.stream().map(ChatMessage::getId).toList(),
                userId
        );
        Set<String> withheld = withheldCitationMessages(artifacts);
        return messages.stream().map(message -> {
            ChatMessageVO vo = toMessageVO(message);
            if (message.getId() != null && withheld.contains(message.getId())) {
                vo.setContent(CourseCitationAccess.WITHHELD);
            } else if (message.getQaResultJson() == null) {
                vo.setArtifact(artifacts.get(message.getId()));
            }
            return vo;
        }).toList();
    }

    private Set<String> withheldCitationMessages(Map<String, Map<String, Object>> artifacts) {
        return conversationContext.withheldAnswers(artifacts);
    }

    private void validateRequest(ChatSendDTO dto, String mode, boolean startOperation, boolean revisingProfileDraft) {
        validateModeAvailability(mode);
        if (startOperation && StringUtils.hasText(dto.getEventId())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "开始新操作时不能携带上一轮事件");
        }
        if (!MODE_AUTO.equals(mode)
                && !(MODE_LEARNING_QA.equals(mode) && dto.getCourseKnowledgeId() != null)
                && !startOperation
                && !StringUtils.hasText(dto.getEventId())
                && !revisingProfileDraft) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请先点击 + 选择要执行的操作");
        }
        if (requiresTargetTask(mode)
                && !revisingProfileDraft
                && !isLocalUpdateEvent(dto.getEventId())
                && !StringUtils.hasText(dto.getTargetTaskId())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请选择阶段任务");
        }
        if (StringUtils.hasText(dto.getEventId()) && !eventMatchesMode(mode, dto.getEventId())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "当前操作与待回复事件不匹配");
        }
    }

    private ChatSendVO completedQaReply(ChatSession session, ChatMessage request, String messageId,
                                        ContentSafetyService.SafetyCheckResult inputSafety) {
        ChatMessage saved = chatMessageMapper.selectById(messageId);
        if (saved == null || !session.getId().equals(saved.getSessionId()) || !request.getUserId().equals(saved.getUserId())
                || !ROLE_ASSISTANT.equals(saved.getRole()) || saved.getQaResultJson() == null) {
            throw new BusinessException(404, "答疑结果不存在或已清理");
        }
        ChatMessageVO assistant = toMessageVO(saved);
        var payload = new LinkedHashMap<String, Object>();
        payload.put("chatReply", assistant.getContent());
        payload.put("answerSource", assistant.getAnswerSource());
        payload.put("answerStatus", assistant.getAnswerStatus());
        payload.put("answerErrorCode", assistant.getAnswerErrorCode());
        payload.put("citations", assistant.getCitations());
        payload.put("trust", assistant.getTrust());
        var result = new ChatSendVO();
        result.setSessionId(session.getId());
        result.setSessionTitle(session.getTitle());
        result.setMode(MODE_LEARNING_QA);
        result.setResultType("chat");
        result.setNeedReply(false);
        result.setPendingContext(nativeChatAgent.pendingContext(request.getUserId(), session.getId()));
        result.setUserMessage(toMessageVO(request));
        result.setAssistantMessage(assistant);
        result.setProfile(payload);
        result.setArtifact(assistant.getArtifact());
        result.setTrust(assistant.getTrust());
        result.setSafety(Map.of("input", inputSafety.toMap(), "output", contentSafetyService.checkOutput(assistant.getContent()).toMap()));
        return result;
    }

    @Override
    public Map<String, Object> pendingContext(String sessionId) {
        String owner = getCurrentUserId();
        assertSessionOwner(sessionId, owner);
        if (!engine.nativeEngine()) return Map.of("nativeEngine", false);
        var result = new LinkedHashMap<String, Object>();
        result.put("nativeEngine", true);
        result.putAll(nativeChatAgent.pendingContext(owner, sessionId));
        return result;
    }

    private AgentCallOutcome callAgent(ChatSendDTO dto,
                                       String content,
                                       String mode,
                                       String sessionId,
                                       String userId,
                                       boolean revisingProfileDraft,
                                       PublicCourseCatalog.Course course) {
        if (revisingProfileDraft) {
            Map<String, Object> revision = chatArtifactService.reviseProfileDraft(dto.getSourceArtifactId(), sessionId, content);
            return new AgentCallOutcome(
                    castMap(revision.get("payload")),
                    stringValue(revision.get("operationType")),
                    nullableString(revision.get("targetTaskId"))
            );
        }

        if (StringUtils.hasText(dto.getEventId())) {
            String eventId = dto.getEventId();
            if (eventId.startsWith(LOCAL_PROFILE_UPDATE_EVENT_PREFIX)) {
                String targetTaskId = extractLocalEventTarget(eventId, LOCAL_PROFILE_UPDATE_EVENT_PREFIX);
                return new AgentCallOutcome(
                        learningProfileService.updateProfileDraft(targetTaskId, content),
                        "update",
                        targetTaskId
                );
            }
            if (eventId.startsWith(LOCAL_PATH_UPDATE_EVENT_PREFIX)) {
                String targetTaskId = extractLocalEventTarget(eventId, LOCAL_PATH_UPDATE_EVENT_PREFIX);
                return new AgentCallOutcome(
                        learningPathService.generateAdaptivePathDraft(targetTaskId, content),
                        "update",
                        targetTaskId
                );
            }
            if (eventId.startsWith(LOCAL_DAILY_PLAN_UPDATE_EVENT_PREFIX)) {
                String targetTaskId = extractLocalEventTarget(eventId, LOCAL_DAILY_PLAN_UPDATE_EVENT_PREFIX);
                assertNoPendingDailyPlanDraft(targetTaskId, userId);
                return new AgentCallOutcome(
                        learningPathService.generateDailyPlanUpdateDraft(targetTaskId, content),
                        "update",
                        targetTaskId
                );
            }
            if (eventId.startsWith(ROUTER_CLARIFY_EVENT_PREFIX)) {
                Map<String, Object> payload = handleAutoRoute(dto, content, sessionId, userId);
                return new AgentCallOutcome(
                        payload,
                        operationTypeFromPayload(payload, "build"),
                        targetTaskIdFromPayload(payload, dto.getTargetTaskId())
                );
            }
            if (eventId.startsWith(LOCAL_PATH_BUILD_TASK_EVENT_PREFIX)
                    || eventId.startsWith(LOCAL_PATH_BUILD_TIME_EVENT_PREFIX)) {
                return new AgentCallOutcome(
                        buildLocalQuestion(eventId, "请选择阶段任务和学习周期后继续生成学习路径。"),
                        "build",
                        null
                );
            }

            ProfileResumeDTO resumeDTO = new ProfileResumeDTO();
            resumeDTO.setEventId(eventId);
            resumeDTO.setAnswer(content);
            return new AgentCallOutcome(learningProfileService.resumeBuildProfile(resumeDTO), "build", null);
        }

        if (MODE_AUTO.equals(mode)) {
            Map<String, Object> payload = handleAutoRoute(dto, content, sessionId, userId);
            return new AgentCallOutcome(
                    payload,
                    operationTypeFromPayload(payload, "build"),
                    targetTaskIdFromPayload(payload, dto.getTargetTaskId())
            );
        }
        if (MODE_PROFILE_BUILD.equals(mode)) {
            BuildProfileDTO buildProfileDTO = new BuildProfileDTO();
            buildProfileDTO.setInputText(content);
            return new AgentCallOutcome(learningProfileService.buildProfile(buildProfileDTO), "build", null);
        }
        if (MODE_PROFILE_UPDATE.equals(mode)) {
            return new AgentCallOutcome(
                    buildLocalQuestion(LOCAL_PROFILE_UPDATE_EVENT_PREFIX + dto.getTargetTaskId(), "请输入画像需要更新的内容。"),
                    "update",
                    dto.getTargetTaskId()
            );
        }
        if (MODE_PATH_BUILD.equals(mode)) {
            Map<String, Object> draft = learningPathService.generatePathDraftWithDates(
                    dto.getTargetTaskId(), dto.getPathStartDate(), dto.getPathEndDate()
            );
            return new AgentCallOutcome(
                    markProfileLinkedAdjustment(draft, dto),
                    "build",
                    dto.getTargetTaskId()
            );
        }
        if (MODE_PATH_UPDATE.equals(mode)) {
            if (Boolean.TRUE.equals(dto.getAutoAdjust())) {
                Map<String, Object> draft = learningPathService.generateAdaptivePathDraft(
                        dto.getTargetTaskId(), content
                );
                return new AgentCallOutcome(
                        markProfileLinkedAdjustment(draft, dto),
                        "update",
                        dto.getTargetTaskId()
                );
            }
            return new AgentCallOutcome(
                    buildLocalQuestion(LOCAL_PATH_UPDATE_EVENT_PREFIX + dto.getTargetTaskId(), "请输入学习路径需要更新的内容。"),
                    "update",
                    dto.getTargetTaskId()
            );
        }
        if (MODE_DAILY_PLAN_BUILD.equals(mode)) {
            assertNoPendingDailyPlanDraft(dto.getTargetTaskId(), userId);
            return new AgentCallOutcome(
                    markProfileLinkedAdjustment(
                            learningPathService.generateDailyPlanDraft(dto.getTargetTaskId()), dto
                    ),
                    "build",
                    dto.getTargetTaskId()
            );
        }
        if (MODE_DAILY_PLAN_UPDATE.equals(mode)) {
            if (Boolean.TRUE.equals(dto.getAutoAdjust())) {
                assertNoPendingDailyPlanDraft(dto.getTargetTaskId(), userId);
                Map<String, Object> draft = learningPathService.generateDailyPlanUpdateDraft(
                        dto.getTargetTaskId(), content
                );
                return new AgentCallOutcome(
                        markProfileLinkedAdjustment(draft, dto),
                        "update",
                        dto.getTargetTaskId()
                );
            }
            return new AgentCallOutcome(
                    buildLocalQuestion(
                            LOCAL_DAILY_PLAN_UPDATE_EVENT_PREFIX + dto.getTargetTaskId(),
                            "请输入每日计划需要更新的内容，例如：压缩为 14 天、加强运输层、减少视频学习时间。"
                    ),
                    "update",
                    dto.getTargetTaskId()
            );
        }
        if (MODE_LEARNING_QA.equals(mode)) {
            return new AgentCallOutcome(
                    invokeLearningQaAgent("learning_qa", content, sessionId, userId, course),
                    "chat",
                    null
            );
        }
        if (MODE_LEARNING_EVALUATION.equals(mode)) {
            return new AgentCallOutcome(
                    invokeLearningEvaluationAgent("learning_evaluation"),
                    "chat",
                    null
            );
        }
        throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "当前模式暂未开放");
    }

    private Map<String, Object> handleAutoRoute(ChatSendDTO dto, String content, String sessionId, String userId) {
        Map<String, Object> routerInput = new LinkedHashMap<>();
        boolean hasProfile = hasActiveProfileTask(userId);
        List<Map<String, Object>> recentMessages = buildRecentMessages(sessionId, userId, 8);
        String contextualUserInput = ChatConversationContext.legacyPrompt(content, recentMessages).generation();
        routerInput.put("userInput", contextualUserInput);
        routerInput.put("currentUserInput", content);
        routerInput.put("contextualUserInput", contextualUserInput);
        routerInput.put("selectedAgent", "auto");
        routerInput.put("targetTaskId", dto.getTargetTaskId());
        routerInput.put("hasProfile", hasProfile);
        routerInput.put("hasKnowledge", true);
        routerInput.put("hasCourseKnowledge", true);
        routerInput.put("knowledgeSource", "admin_uploaded");
        routerInput.put("sessionState", buildRouterSessionState(dto, sessionId, userId));
        routerInput.put("recentMessages", recentMessages);

        Map<String, Object> route = businessWorkflowAgentClient.route(newRequestId("router"), routerInput);
        String routeType = firstText(route.get("routeType"), route.get("type")).toLowerCase();
        if ("chat".equals(routeType)) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("routeType", "chat");
            result.put("resultType", "chat");
            result.put("chatReply", firstText(route.get("chatReply"), route.get("reply"), route.get("message")));
            result.put("needReply", false);
            return result;
        }
        if ("clarify".equals(routeType)) {
            return buildLocalQuestion(
                    ROUTER_CLARIFY_EVENT_PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 20),
                    firstText(route.get("clarifyingQuestion"), route.get("question"), route.get("message"))
            );
        }

        String targetAgent = businessWorkflowAgentClient.normalizeAgentName(
                firstText(route.get("targetAgent"), route.get("agent"), route.get("mode"))
        );
        if (!StringUtils.hasText(targetAgent)) {
            return buildLocalQuestion(
                    ROUTER_CLARIFY_EVENT_PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 20),
                    "我还不能确定要执行哪个智能体，请再说明是要构建画像、更新路径，还是更新每日计划。"
            );
        }
        String routedMode = modeForRoutedAgent(targetAgent);
        if (StringUtils.hasText(routedMode)) {
            return dispatchRoutedOperation(routedMode, targetAgent, dto, content, sessionId, userId);
        }
        if (!"learning_path_update".equals(targetAgent)
                && !"path_update".equals(targetAgent)
                && !"daily_plan_update".equals(targetAgent)) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("routeType", "chat");
            result.put("resultType", "chat");
            result.put("needReply", false);
            result.put("chatReply", "已识别到需求，但该智能体还需要通过快捷操作入口执行。请点击 + 选择对应操作。");
            return result;
        }
        if (!StringUtils.hasText(dto.getTargetTaskId())) {
            return buildLocalQuestion(
                    ROUTER_CLARIFY_EVENT_PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 20),
                    "请先选择要处理的阶段任务，再继续更新路径或每日计划。"
            );
        }
        if ("daily_plan_update".equals(targetAgent)) {
            assertNoPendingDailyPlanDraft(dto.getTargetTaskId(), userId);
            return markProfileLinkedAdjustment(
                    learningPathService.generateDailyPlanUpdateDraft(dto.getTargetTaskId(), content), dto
            );
        }
        return markProfileLinkedAdjustment(
                learningPathService.generateAdaptivePathDraft(dto.getTargetTaskId(), content), dto
        );
    }

    private Map<String, Object> dispatchRoutedOperation(String routedMode,
                                                        String targetAgent,
                                                        ChatSendDTO dto,
                                                        String content,
                                                        String sessionId,
                                                        String userId) {
        if (MODE_PROFILE_BUILD.equals(routedMode)) {
            BuildProfileDTO buildProfileDTO = new BuildProfileDTO();
            buildProfileDTO.setInputText(content);
            return markOperation(
                    learningProfileService.buildProfile(buildProfileDTO),
                    routedMode,
                    "build",
                    null,
                    targetAgent,
                    "profile",
                    "learning_profile"
            );
        }
        if (MODE_PROFILE_UPDATE.equals(routedMode)) {
            if (!StringUtils.hasText(dto.getTargetTaskId())) {
                return markOperation(
                        buildLocalQuestion(
                                ROUTER_CLARIFY_EVENT_PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 20),
                                "请先选择要更新的阶段任务，再继续更新画像。"
                        ),
                        routedMode,
                        "update",
                        null,
                        targetAgent,
                        "profile",
                        "learning_profile"
                );
            }
            return markOperation(
                    learningProfileService.updateProfileDraft(dto.getTargetTaskId(), content),
                    routedMode,
                    "update",
                    dto.getTargetTaskId(),
                    targetAgent,
                    "profile",
                    "learning_profile"
            );
        }
        if (MODE_PATH_BUILD.equals(routedMode)) {
            if (!StringUtils.hasText(dto.getTargetTaskId())) {
                return markOperation(
                        buildLocalQuestion(
                                LOCAL_PATH_BUILD_TASK_EVENT_PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 20),
                                "请选择阶段任务和学习周期后继续生成学习路径。"
                        ),
                        routedMode,
                        "build",
                        null,
                        targetAgent,
                        "path",
                        "learning_path"
                );
            }
            if (dto.getPathStartDate() == null || dto.getPathEndDate() == null) {
                return markOperation(
                        buildLocalQuestion(
                                LOCAL_PATH_BUILD_TIME_EVENT_PREFIX + dto.getTargetTaskId(),
                                "请选择学习周期后继续生成学习路径。"
                        ),
                        routedMode,
                        "build",
                        dto.getTargetTaskId(),
                        targetAgent,
                        "path",
                        "learning_path"
                );
            }
            return markOperation(
                    markProfileLinkedAdjustment(
                            learningPathService.generatePathDraftWithDates(
                                    dto.getTargetTaskId(),
                                    dto.getPathStartDate(),
                                    dto.getPathEndDate()
                            ),
                            dto
                    ),
                    routedMode,
                    "build",
                    dto.getTargetTaskId(),
                    targetAgent,
                    "path",
                    "learning_path"
            );
        }
        if (MODE_PATH_UPDATE.equals(routedMode)) {
            if (!StringUtils.hasText(dto.getTargetTaskId())) {
                return markOperation(
                        buildLocalQuestion(
                                ROUTER_CLARIFY_EVENT_PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 20),
                                "请先选择要更新的阶段任务，再继续更新学习路径。"
                        ),
                        routedMode,
                        "update",
                        null,
                        targetAgent,
                        "path",
                        "learning_path"
                );
            }
            return markOperation(
                    markProfileLinkedAdjustment(
                            learningPathService.generateAdaptivePathDraft(dto.getTargetTaskId(), content), dto
                    ),
                    routedMode,
                    "update",
                    dto.getTargetTaskId(),
                    targetAgent,
                    "path",
                    "learning_path"
            );
        }
        if (MODE_DAILY_PLAN_BUILD.equals(routedMode)) {
            if (!StringUtils.hasText(dto.getTargetTaskId())) {
                return markOperation(
                        buildLocalQuestion(
                                ROUTER_CLARIFY_EVENT_PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 20),
                                "请先选择已有学习路径的阶段任务，再生成每日计划。"
                        ),
                        routedMode,
                        "build",
                        null,
                        targetAgent,
                        "daily_plan",
                        "daily_plan"
                );
            }
            assertNoPendingDailyPlanDraft(dto.getTargetTaskId(), userId);
            return markOperation(
                    markProfileLinkedAdjustment(
                            learningPathService.generateDailyPlanDraft(dto.getTargetTaskId()), dto
                    ),
                    routedMode,
                    "build",
                    dto.getTargetTaskId(),
                    targetAgent,
                    "daily_plan",
                    "daily_plan"
            );
        }
        if (MODE_DAILY_PLAN_UPDATE.equals(routedMode)) {
            if (!StringUtils.hasText(dto.getTargetTaskId())) {
                return markOperation(
                        buildLocalQuestion(
                                ROUTER_CLARIFY_EVENT_PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 20),
                                "请先选择要更新每日计划的阶段任务，再继续调整。"
                        ),
                        routedMode,
                        "update",
                        null,
                        targetAgent,
                        "daily_plan",
                        "daily_plan"
                );
            }
            assertNoPendingDailyPlanDraft(dto.getTargetTaskId(), userId);
            return markOperation(
                    markProfileLinkedAdjustment(
                            learningPathService.generateDailyPlanUpdateDraft(dto.getTargetTaskId(), content), dto
                    ),
                    routedMode,
                    "update",
                    dto.getTargetTaskId(),
                    targetAgent,
                    "daily_plan",
                    "daily_plan"
            );
        }
        if (MODE_LEARNING_QA.equals(routedMode)) {
            return invokeLearningQaAgent(targetAgent, content, sessionId, userId, null);
        }
        if (MODE_LEARNING_EVALUATION.equals(routedMode)) {
            return invokeLearningEvaluationAgent(targetAgent);
        }
        throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "当前智能体暂未开放");
    }

    private Map<String, Object> markProfileLinkedAdjustment(Map<String, Object> result,
                                                             ChatSendDTO dto) {
        if (result == null || dto == null || !Boolean.TRUE.equals(dto.getAutoAdjust())) {
            return result;
        }
        result.put("profileLinkedAdjustment", true);
        if (StringUtils.hasText(dto.getSourceProfileVersionId())) {
            result.put("sourceProfileVersionId", dto.getSourceProfileVersionId().trim());
        }
        return result;
    }

    private String modeForRoutedAgent(String targetAgent) {
        String normalized = businessWorkflowAgentClient.normalizeAgentName(targetAgent);
        return switch (normalized) {
            case "profile", "profile_agent", "learning_profile", "learning_profile_agent",
                    "profile_build", "learning_profile_build", "build_profile" -> MODE_PROFILE_BUILD;
            case "profile_update", "learning_profile_update", "update_profile" -> MODE_PROFILE_UPDATE;
            case "path", "path_agent", "learning_path", "learning_path_agent",
                    "path_build", "learning_path_build", "learning_path_generate", "path_generate",
                    "generate_path" -> MODE_PATH_BUILD;
            case "path_update", "learning_path_update", "learning_path_modify" -> MODE_PATH_UPDATE;
            case "daily_plan", "daily_plan_agent", "daily_plan_build", "daily_plan_generate" -> MODE_DAILY_PLAN_BUILD;
            case "daily_plan_update", "daily_plan_modify" -> MODE_DAILY_PLAN_UPDATE;
            case "learning_qa", "qa", "learning_tutor", "tutor_qa" -> MODE_LEARNING_QA;
            case "learning_evaluation", "learning_assessment", "assessment",
                    "learning_evaluation_agent" -> MODE_LEARNING_EVALUATION;
            default -> "";
        };
    }

    private Map<String, Object> markOperation(Map<String, Object> result,
                                              String mode,
                                              String operationType,
                                              String targetTaskId,
                                              String targetAgent,
                                              String artifactType,
                                              String resultType) {
        result.put("mode", mode);
        result.put("operationType", operationType);
        result.put("targetAgent", businessWorkflowAgentClient.normalizeAgentName(targetAgent));
        if (StringUtils.hasText(targetTaskId)) {
            result.put("targetTaskId", targetTaskId);
        }
        if (StringUtils.hasText(artifactType)) {
            result.put("artifactType", artifactType);
        }
        if (StringUtils.hasText(resultType)) {
            result.put("resultType", resultType);
        }
        result.putIfAbsent("needReply", false);
        return result;
    }

    private Map<String, Object> invokeLearningQaAgent(String targetAgent,
                                                      String question,
                                                      String sessionId,
                                                      String userId,
                                                      PublicCourseCatalog.Course selectedCourse) {
        var scope = selectedCourse == null
                ? publicCourseCatalog.findCurrent("计算机网络", "v1") : selectedCourse;
        if (scope == null) {
            return unavailableCourseReply(targetAgent);
        }
        String courseName = scope.courseName();
        String courseVersion = scope.courseVersion();
        List<Map<String, Object>> recentMessages = buildRecentMessages(sessionId, userId, 10);
        var prompt = ChatConversationContext.legacyPrompt(question, recentMessages);
        String contextualQuestion = prompt.generation();
        String retrievalQuestion = prompt.retrieval();
        List<Map<String, Object>> evidence = courseEvidenceService.retrieve(
                courseName, courseVersion, retrievalQuestion
        );
        Map<String, Object> agentInput = new LinkedHashMap<>();
        agentInput.put("question", contextualQuestion);
        agentInput.put("userInput", contextualQuestion);
        agentInput.put("currentQuestion", question);
        agentInput.put("contextualQuestion", contextualQuestion);
        agentInput.put("retrievalQuestion", retrievalQuestion);
        agentInput.put("courseName", courseName);
        agentInput.put("courseVersion", courseVersion);
        agentInput.put("hasKnowledge", !evidence.isEmpty());
        agentInput.put("hasCourseKnowledge", !evidence.isEmpty());
        agentInput.put("knowledgeSource", "admin_uploaded");
        agentInput.put("courseKnowledge", Map.of("sources", evidence));
        agentInput.put("evidence", evidence);
        agentInput.put("responseContract", learningQaResponseContract());
        agentInput.put("recentMessages", recentMessages);

        Map<String, Object> agentResult = businessWorkflowAgentClient.invokeTarget(
                newRequestId(targetAgent),
                targetAgent,
                agentInput,
                courseName,
                courseVersion
        );
        String answer = firstText(
                formatLearningQaReply(agentResult),
                agentResult.get("answer"),
                agentResult.get("output"),
                agentResult.get("message")
        );
        AnswerTrustService.TrustResult trust = answerTrustService.verify(answer, agentResult, evidence);

        if (!trust.passed() && !evidence.isEmpty()) {
            try {
                Map<String, Object> fallbackResult = modelRouterService.answerLearningQuestion(
                        contextualQuestion,
                        evidence
                );
                fallbackResult = new LinkedHashMap<>(fallbackResult);
                fallbackResult.put("targetAgent", businessWorkflowAgentClient.normalizeAgentName(targetAgent));
                fallbackResult.put("fallbackProvider", "evidence_grounded_model");
                String fallbackAnswer = firstText(
                        formatLearningQaReply(fallbackResult),
                        fallbackResult.get("answer"),
                        fallbackResult.get("output"),
                        fallbackResult.get("message")
                );
                AnswerTrustService.TrustResult fallbackTrust = answerTrustService.verify(
                        fallbackAnswer,
                        fallbackResult,
                        evidence
                );
                agentResult = fallbackResult;
                answer = fallbackAnswer;
                trust = fallbackTrust;
            } catch (RuntimeException fallbackError) {
                log.warn("Learning QA evidence fallback failed, errorType={}", fallbackError.getClass().getSimpleName());
            }
        }

        if (!trust.passed()) {
            answer = "当前课程资料中没有找到足够、可核验的证据，我暂时不能可靠回答这个问题。请补充课程资料或换一种问法。";
        }
        Map<String, Object> publicAgentResult = new LinkedHashMap<>(agentResult);
        if (!trust.passed()) {
            suppressUnverifiedAnswer(publicAgentResult);
            publicAgentResult.put("answerSuppressed", true);
        }
        Map<String, Object> result = buildChatAgentResult(
                MODE_LEARNING_QA,
                targetAgent,
                answer,
                publicAgentResult
        );
        result.put("trust", trust.toMap());
        if (trust.passed()) {
            var citations = buildCitationDetails(scope, trust.citationIds(), agentResult, evidence);
            if (!courseCitationAccess.withheldAnswers(Map.of("answer", citations)).isEmpty()) {
                return unavailableCourseReply(targetAgent);
            }
            result.put("citations", citations);
        } else {
            result.put("citations", List.of());
        }
        result.put("retrievedEvidenceCount", evidence.size());
        return result;
    }

    private Map<String, Object> unavailableCourseReply(String targetAgent) {
        var reply = buildChatAgentResult(MODE_LEARNING_QA, targetAgent, CourseCitationAccess.WITHHELD, Map.of());
        reply.put("citations", List.of());
        reply.put("trust", Map.of("passed", false, "reason", "EVIDENCE_CHANGED"));
        return reply;
    }

    private void suppressUnverifiedAnswer(Map<String, Object> payload) {
        for (String key : List.of(
                "answer", "result", "output", "message", "keyPoints", "example",
                "commonMistakeReminder", "followUpQuestions", "citations", "sources", "references"
        )) {
            payload.remove(key);
        }
    }

    private List<Map<String, Object>> buildCitationDetails(PublicCourseCatalog.Course course, List<String> citationIds,
                                                            Map<String, Object> agentResult,
                                                            List<Map<String, Object>> evidence) {
        if (citationIds == null || citationIds.isEmpty() || evidence == null || evidence.isEmpty()) {
            return List.of();
        }
        Map<String, String> quotes = citationQuotes(agentResult);
        List<Map<String, Object>> citations = new ArrayList<>();
        for (String citationId : citationIds) {
            Map<String, Object> source = evidence.stream()
                    .filter(item -> citationId.equals(stringValue(item.get("sourceId"))))
                    .findFirst()
                    .orElse(null);
            if (source == null) {
                continue;
            }
            Map<String, Object> citation = new LinkedHashMap<>();
            citation.put("index", citations.size() + 1);
            citation.put("sourceId", citationId);
            citation.put("sourceType", source.get("sourceType"));
            citation.put("courseId", course.id());
            citation.put("courseName", course.courseName());
            citation.put("courseVersion", course.courseVersion());
            citation.put("title", firstText(source.get("title"), source.get("chapterTitle"), citationId));
            citation.put("chapterNo", source.get("chapterNo"));
            citation.put("chapterTitle", source.get("chapterTitle"));
            citation.put("contentHash", Bm25CourseRetrieval.sha256(stringValue(source.get("content")).strip()));
            citation.put("excerpt", verifiedCitationExcerpt(
                    quotes.get(citationId),
                    stringValue(source.get("content"))
            ));
            citations.add(citation);
        }
        return citations;
    }

    private String verifiedCitationExcerpt(String requestedQuote, String sourceContent) {
        if (!StringUtils.hasText(sourceContent)) {
            return "";
        }
        if (StringUtils.hasText(requestedQuote) && sourceContent.contains(requestedQuote.trim())) {
            return requestedQuote.trim();
        }
        return sourceContent;
    }

    private Map<String, String> citationQuotes(Map<String, Object> agentResult) {
        Map<String, String> quotes = new LinkedHashMap<>();
        if (agentResult == null) {
            return quotes;
        }
        Object raw = agentResult.get("citations");
        if (!(raw instanceof List<?>)) {
            raw = agentResult.get("sources");
        }
        if (!(raw instanceof List<?>)) {
            raw = agentResult.get("references");
        }
        if (!(raw instanceof List<?> list)) {
            return quotes;
        }
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> citation)) {
                continue;
            }
            String sourceId = firstText(citation.get("sourceId"), citation.get("id"));
            String quote = firstText(citation.get("quote"), citation.get("excerpt"), citation.get("snippet"));
            if (StringUtils.hasText(sourceId) && StringUtils.hasText(quote)) {
                quotes.putIfAbsent(sourceId, quote);
            }
        }
        return quotes;
    }

    private Map<String, Object> citationArtifactPayload(String mode, Map<String, Object> agentData) {
        if (!MODE_LEARNING_QA.equals(mode) || agentData == null) {
            return Map.of();
        }
        Object rawCitations = agentData.get("citations");
        if (!(rawCitations instanceof List<?> citations) || citations.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("citations", citations);
        payload.put("sourceCount", citations.size());
        payload.put("trust", mapValue(agentData.get("trust")));
        return payload;
    }

    private Map<String, Object> learningQaResponseContract() {
        Map<String, Object> contract = new LinkedHashMap<>();
        contract.put("answer", "string");
        contract.put("keyPoints", "string[]");
        contract.put("citations", "{sourceId:string, quote:string}[]");
        contract.put("confidence", "number between 0 and 1");
        contract.put("verification", Map.of(
                "passed", "boolean",
                "grounded", "boolean",
                "unsupportedClaims", "string[]",
                "reason", "string"
        ));
        contract.put("rule", "No evidence, no factual answer. Only cite sourceId values from evidence.");
        return contract;
    }

    private Map<String, Object> invokeLearningEvaluationAgent(String targetAgent) {
        Map<String, Object> today = learningPathService.getTodayPlan(null);
        Map<String, Object> todayPlan = mapValue(today.get("todayPlan"));
        String dailyPlanId = firstText(todayPlan.get("dailyPlanId"));
        if (!StringUtils.hasText(dailyPlanId)) {
            return buildChatAgentResult(
                    MODE_LEARNING_EVALUATION,
                    targetAgent,
                    "请先生成或导入今日学习计划后，再进行学习评估。",
                    new LinkedHashMap<>()
            );
        }

        LearningAssessmentDTO assessmentDTO = new LearningAssessmentDTO();
        assessmentDTO.setDailyPlanId(dailyPlanId);
        assessmentDTO.setCompletionRate(intValue(todayPlan.get("completionRate"), 0));
        assessmentDTO.setCompletedTaskIndexes(intListValue(todayPlan.get("completedTaskIndexes")));

        Map<String, Object> data = learningPathService.generateLearningAssessment(assessmentDTO);
        Map<String, Object> assessment = mapValue(data.get("assessment"));
        return buildChatAgentResult(
                MODE_LEARNING_EVALUATION,
                targetAgent,
                formatLearningEvaluationReply(assessment),
                assessment
        );
    }

    private Map<String, Object> buildChatAgentResult(String mode,
                                                     String targetAgent,
                                                     String chatReply,
                                                     Map<String, Object> payload) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.putAll(payload);
        result.put("mode", mode);
        result.put("routeType", "chat");
        result.put("resultType", "chat");
        result.put("operationType", "chat");
        result.put("needReply", false);
        result.put("targetAgent", businessWorkflowAgentClient.normalizeAgentName(targetAgent));
        result.put("chatReply", StringUtils.hasText(chatReply) ? chatReply : "智能体暂未返回有效内容，请稍后重试。");
        return result;
    }

    private String formatLearningQaReply(Map<String, Object> agentResult) {
        StringBuilder reply = new StringBuilder(firstText(agentResult.get("answer"), agentResult.get("result"), agentResult.get("output")));
        appendReplySection(reply, "要点", agentResult.get("keyPoints"));
        appendReplySection(reply, "例子", agentResult.get("example"));
        appendReplySection(reply, "易错提醒", agentResult.get("commonMistakeReminder"));
        appendReplySection(reply, "相关知识点", agentResult.get("relatedKnowledgePoints"));
        appendReplySection(reply, "可以继续问", agentResult.get("followUpQuestions"));
        return reply.toString().trim();
    }

    private String formatLearningEvaluationReply(Map<String, Object> assessment) {
        StringBuilder reply = new StringBuilder();
        appendReplySection(reply, "今日评估", firstText(assessment.get("level"), assessment.get("overallLevel")));
        appendReplySection(reply, "评分", firstText(assessment.get("overallScore"), assessment.get("score")));
        appendReplySection(reply, "评语", assessment.get("teacherComment"));
        appendReplySection(reply, "优势", assessment.get("strengths"));
        appendReplySection(reply, "问题", assessment.get("problems"));
        appendReplySection(reply, "建议", assessment.get("suggestions"));
        appendReplySection(reply, "鼓励", assessment.get("encouragement"));
        return reply.toString().trim();
    }

    private void appendReplySection(StringBuilder reply, String label, Object value) {
        String text = formatSummaryValue(value);
        if (!StringUtils.hasText(text)) {
            return;
        }
        if (!reply.isEmpty()) {
            reply.append("\n\n");
        }
        reply.append(label).append("：").append(text);
    }

    private Map<String, Object> buildRouterSessionState(ChatSendDTO dto, String sessionId, String userId) {
        Map<String, Object> state = new LinkedHashMap<>();
        boolean hasProfile = hasActiveProfileTask(userId);
        state.put("hasProfile", hasProfile);
        state.put("hasSelectedTask", StringUtils.hasText(dto.getTargetTaskId()));
        state.put("targetTaskId", dto.getTargetTaskId());
        state.put("currentMode", normalizeMode(dto.getMode()));
        state.put("hasRecentMessages", !buildRecentMessages(sessionId, userId, 1).isEmpty());
        state.put("hasKnowledge", true);
        state.put("hasCourseKnowledge", true);
        state.put("knowledgeSource", "admin_uploaded");
        state.put("courseName", "计算机网络");
        state.put("hasLearningNotes", false);
        state.put("hasWrongQuestions", false);
        try {
            Map<String, Object> today = learningPathService.getTodayPlan(null);
            state.put("hasLearningPath", StringUtils.hasText(stringValue(today.get("pathId"))));
            Map<String, Object> todayPlan = mapValue(today.get("todayPlan"));
            state.put("hasDailyPlans", StringUtils.hasText(stringValue(todayPlan.get("dailyPlanId"))));
            state.put("hasDailyPlanCompletion", intValue(todayPlan.get("completionRate"), 0) > 0);
        } catch (RuntimeException e) {
            state.put("hasLearningPath", false);
            state.put("hasDailyPlans", false);
            state.put("hasDailyPlanCompletion", false);
        }
        return state;
    }

    private boolean hasActiveProfileTask(String userId) {
        if (!StringUtils.hasText(userId)) {
            return false;
        }
        Long count = stageTaskMapper.selectCount(
                new LambdaQueryWrapper<StageTask>()
                        .eq(StageTask::getUserId, userId)
                        .eq(StageTask::getStatus, "active")
        );
        return count != null && count > 0;
    }

    private List<Map<String, Object>> buildRecentMessages(String sessionId, String userId, int limit) {
        return conversationContext.recent(userId, sessionId, limit);
    }

    private String buildAssistantContent(String mode, Map<String, Object> agentData, boolean needReply) {
        if (needReply) {
            return firstText(agentData.get("question"), "请继续补充信息。");
        }
        if ("chat".equals(agentData.get("routeType")) || "chat".equals(agentData.get("resultType"))) {
            return firstText(agentData.get("chatReply"), agentData.get("reply"), agentData.get("message"));
        }
        String artifactType = stringValue(agentData.get("artifactType"));
        if (isPathMode(mode) || "path".equals(artifactType)) {
            return buildPathSummary(mode, agentData);
        }
        if (isDailyPlanMode(mode) || "daily_plan".equals(artifactType)) {
            return buildDailyPlanSummary(agentData);
        }
        return buildProfileSummary(mode, agentData);
    }

    private String buildProfileSummary(String mode, Map<String, Object> profile) {
        StringBuilder summary = new StringBuilder(
                MODE_PROFILE_UPDATE.equals(mode) ? "学习画像更新方案已生成，请确认后导入。" : "学习画像已构建完成，请确认后导入。"
        );
        appendSummaryField(summary, "学习目标", profile.get("learningGoal"));
        appendSummaryField(summary, "基础水平", profile.get("foundationLevel"));
        appendSummaryField(summary, "薄弱点", profile.get("weakPoints"));
        appendSummaryField(summary, "认知风格", profile.get("cognitiveStyle"));
        Object preferences = profile.get("resourcePreference");
        appendSummaryField(summary, "资源偏好",
                preferences instanceof List<?> list && list.isEmpty() && engine.nativeEngine() && nativeChatAgent.hasDraft(profile)
                        ? "不限" : preferences);
        appendSummaryField(summary, "可投入时间", profile.get("availableTime"));
        return summary.toString();
    }

    /**
     * The remote profile workflow collects the course in its first interrupted
     * question, but some workflow versions omit courseName from the final JSON.
     * Recover it before the draft is rendered or persisted so importing the
     * profile cannot create a "待确认课程" stage task that later fails knowledge
     * base validation.
     */
    private void restoreProfileBuildCourseName(String mode,
                                               Map<String, Object> profile,
                                               boolean needReply,
                                               ChatSession session,
                                               String userId) {
        if (!MODE_PROFILE_BUILD.equals(mode) || needReply || profile == null) {
            return;
        }
        String currentCourseName = stringValue(profile.get("courseName"));
        if (!isMissingCourseName(currentCourseName)) {
            return;
        }

        String recoveredCourseName = courseNameFromSessionTitle(session == null ? null : session.getTitle());
        if (!StringUtils.hasText(recoveredCourseName) && session != null) {
            recoveredCourseName = courseNameFromProfileConversation(session.getId(), userId);
        }
        if (StringUtils.hasText(recoveredCourseName)) {
            profile.put("courseName", recoveredCourseName);
        }
    }

    private boolean isMissingCourseName(String courseName) {
        if (!StringUtils.hasText(courseName)) {
            return true;
        }
        String normalized = courseName.trim().replace(" ", "");
        return normalized.equals("待确认课程")
                || normalized.equals("待确认")
                || normalized.equals("未指定课程")
                || normalized.equals("未指定");
    }

    private String courseNameFromSessionTitle(String title) {
        if (!StringUtils.hasText(title)) {
            return "";
        }
        String normalized = title.trim().replaceFirst("（\\d+）$", "");
        String marker = "学习画像构建 · ";
        int markerIndex = normalized.indexOf(marker);
        if (markerIndex < 0) {
            return "";
        }
        String candidate = normalized.substring(markerIndex + marker.length()).trim();
        if (!StringUtils.hasText(candidate) || candidate.endsWith("…") || isMissingCourseName(candidate)) {
            return "";
        }
        return candidate;
    }

    private String courseNameFromProfileConversation(String sessionId, String userId) {
        if (!StringUtils.hasText(sessionId) || !StringUtils.hasText(userId)) {
            return "";
        }
        List<Map<String, Object>> messages = buildRecentMessages(sessionId, userId, MAX_LIMIT);
        for (int index = 0; index < messages.size() - 1; index++) {
            Map<String, Object> message = messages.get(index);
            String question = stringValue(message.get("content"));
            if (!ROLE_ASSISTANT.equals(stringValue(message.get("role")))
                    || (!question.contains("学习哪门课程")
                    && !question.contains("要学习哪门课程")
                    && !question.contains("哪门课"))) {
                continue;
            }
            for (int answerIndex = index + 1; answerIndex < messages.size(); answerIndex++) {
                Map<String, Object> answer = messages.get(answerIndex);
                if (ROLE_USER.equals(stringValue(answer.get("role")))) {
                    return normalizeCourseAnswer(stringValue(answer.get("content")));
                }
            }
        }
        // Some workflows omit the course even when it was already supplied in the first message.
        for (Map<String, Object> message : messages) {
            if (!ROLE_USER.equals(stringValue(message.get("role")))) continue;
            var matcher = java.util.regex.Pattern.compile(
                    "(?:正在学习|想学(?:习)?|要学(?:习)?|复习|备考|课程(?:名称)?[：:是为])\\s*([\\p{IsHan}A-Za-z0-9+.#/· -]{2,30}?)(?:课程|[，,。；;\\n]|$)"
            ).matcher(stringValue(message.get("content")));
            if (matcher.find()) return normalizeCourseAnswer(matcher.group(1));
        }
        return "";
    }

    private String normalizeCourseAnswer(String answer) {
        if (!StringUtils.hasText(answer)) {
            return "";
        }
        String candidate = answer.trim()
                .replaceFirst("^(?:我(?:想|要)?学习的?课程(?:名称)?(?:是|为)?|课程(?:名称)?(?:是|为)|我想学习|我要学习)\\s*[：:]?\\s*", "")
                .split("[，。；;\\n]", 2)[0]
                .trim();
        if (candidate.endsWith("课程") && candidate.length() > 2) {
            candidate = candidate.substring(0, candidate.length() - 2).trim();
        }
        if (!StringUtils.hasText(candidate)
                || candidate.length() > 40
                || isMissingCourseName(candidate)
                || candidate.matches("(构建|更新|生成)?(学习画像|画像)")) {
            return "";
        }
        return candidate;
    }

    private String buildPathSummary(String mode, Map<String, Object> path) {
        StringBuilder summary = new StringBuilder(
                MODE_PATH_UPDATE.equals(mode) ? "学习路径更新方案已生成，请确认后导入。" : "学习路径方案已生成，请确认后导入。"
        );
        Object phaseGoal = path.get("phaseGoal");
        if (phaseGoal instanceof Map<?, ?> goal) {
            appendSummaryField(summary, "阶段目标", goal.get("goal"));
            appendSummaryField(summary, "计划天数", goal.get("plannedDays"));
        }
        Object learningPath = path.get("learningPath");
        if (learningPath instanceof Map<?, ?> data) {
            appendSummaryField(summary, "路径摘要", data.get("overview"));
        }
        return summary.toString();
    }

    private String buildDailyPlanSummary(Map<String, Object> plan) {
        int planCount = plan.get("dailyPlans") instanceof List<?> list ? list.size() : 0;
        StringBuilder summary = new StringBuilder("每日计划方案已生成");
        if (planCount > 0) {
            summary.append("，共 ").append(planCount).append(" 天");
        }
        summary.append("，请确认后导入。");
        appendSummaryField(summary, "计划周期", formatDateRange(plan.get("startDate"), plan.get("endDate")));
        return summary.toString();
    }

    private String formatDateRange(Object startDate, Object endDate) {
        String start = stringValue(startDate);
        String end = stringValue(endDate);
        if (!StringUtils.hasText(start)) {
            return end;
        }
        return StringUtils.hasText(end) ? start + " 至 " + end : start;
    }

    private void appendSummaryField(StringBuilder summary, String label, Object value) {
        String text = formatSummaryValue(value);
        if (StringUtils.hasText(text)) {
            summary.append("\n").append(label).append("：").append(text);
        }
    }

    private String formatSummaryValue(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof List<?> list) {
            return list.stream()
                    .map(String::valueOf)
                    .filter(StringUtils::hasText)
                    .reduce((left, right) -> left + "、" + right)
                    .orElse("");
        }
        return value.toString().trim();
    }

    private void validateModeAvailability(String mode) {
        if (!MODE_AUTO.equals(mode)
                && !MODE_PROFILE_BUILD.equals(mode)
                && !MODE_PROFILE_UPDATE.equals(mode)
                && !MODE_PATH_BUILD.equals(mode)
                && !MODE_PATH_UPDATE.equals(mode)
                && !MODE_DAILY_PLAN_BUILD.equals(mode)
                && !MODE_DAILY_PLAN_UPDATE.equals(mode)
                && !MODE_LEARNING_QA.equals(mode)
                && !MODE_LEARNING_EVALUATION.equals(mode)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "当前模式暂未开放");
        }
    }

    private boolean eventMatchesMode(String mode, String eventId) {
        if (MODE_AUTO.equals(mode)) {
            return true;
        }
        if (MODE_PROFILE_BUILD.equals(mode)) {
            return !isLocalUpdateEvent(eventId);
        }
        if (MODE_PROFILE_UPDATE.equals(mode)) {
            return eventId.startsWith(LOCAL_PROFILE_UPDATE_EVENT_PREFIX);
        }
        if (MODE_PATH_UPDATE.equals(mode)) {
            return eventId.startsWith(LOCAL_PATH_UPDATE_EVENT_PREFIX);
        }
        if (MODE_DAILY_PLAN_UPDATE.equals(mode)) {
            return eventId.startsWith(LOCAL_DAILY_PLAN_UPDATE_EVENT_PREFIX);
        }
        return false;
    }

    private boolean requiresTargetTask(String mode) {
        return MODE_PROFILE_UPDATE.equals(mode)
                || MODE_PATH_BUILD.equals(mode)
                || MODE_PATH_UPDATE.equals(mode)
                || MODE_DAILY_PLAN_BUILD.equals(mode)
                || MODE_DAILY_PLAN_UPDATE.equals(mode);
    }

    private boolean isLocalUpdateEvent(String eventId) {
        return StringUtils.hasText(eventId)
                && (eventId.startsWith(LOCAL_PROFILE_UPDATE_EVENT_PREFIX)
                || eventId.startsWith(LOCAL_PATH_UPDATE_EVENT_PREFIX)
                || eventId.startsWith(LOCAL_DAILY_PLAN_UPDATE_EVENT_PREFIX));
    }

    private Map<String, Object> buildLocalQuestion(String eventId, String question) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("needReply", true);
        result.put("eventId", eventId);
        result.put("question", question);
        return result;
    }

    private String extractLocalEventTarget(String eventId, String prefix) {
        String targetTaskId = eventId.substring(prefix.length()).trim();
        if (!StringUtils.hasText(targetTaskId)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "更新操作缺少阶段任务");
        }
        return targetTaskId;
    }

    private boolean isPathMode(String mode) {
        return MODE_PATH_BUILD.equals(mode) || MODE_PATH_UPDATE.equals(mode);
    }

    private boolean isDailyPlanMode(String mode) {
        return MODE_DAILY_PLAN_BUILD.equals(mode) || MODE_DAILY_PLAN_UPDATE.equals(mode);
    }

    private boolean shouldCreateArtifact(String mode, Map<String, Object> agentData) {
        if ("chat".equals(agentData.get("routeType")) || "chat".equals(agentData.get("resultType"))) {
            return false;
        }
        return !MODE_AUTO.equals(mode) || StringUtils.hasText(stringValue(agentData.get("artifactType")));
    }

    private String artifactTypeForMode(String mode, Map<String, Object> agentData) {
        String artifactType = stringValue(agentData.get("artifactType"));
        if (StringUtils.hasText(artifactType)) {
            return artifactType;
        }
        if (isDailyPlanMode(mode)) {
            return "daily_plan";
        }
        return isPathMode(mode) ? "path" : "profile";
    }

    private String resultTypeForMode(String mode, Map<String, Object> agentData) {
        String resultType = stringValue(agentData.get("resultType"));
        if (StringUtils.hasText(resultType)) {
            return resultType;
        }
        if (isDailyPlanMode(mode)) {
            return "daily_plan";
        }
        return isPathMode(mode) ? "learning_path" : "learning_profile";
    }

    private void assertNoPendingDailyPlanDraft(String taskId, String userId) {
        Long pendingDraftCount = chatArtifactMapper.selectCount(
                new LambdaQueryWrapper<ChatArtifact>()
                        .eq(ChatArtifact::getUserId, userId)
                        .eq(ChatArtifact::getArtifactType, "daily_plan")
                        .eq(ChatArtifact::getTargetTaskId, taskId)
                        .eq(ChatArtifact::getStatus, "draft")
        );
        if (pendingDraftCount != null && pendingDraftCount > 0) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "已有待确认的每日计划，请先检查并导入");
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "草稿更新结果格式错误");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mapValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return new LinkedHashMap<>();
    }

    private int intValue(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return StringUtils.hasText(stringValue(value)) ? Integer.parseInt(stringValue(value)) : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private List<Integer> intListValue(Object value) {
        if (!(value instanceof List<?> list)) {
            return new ArrayList<>();
        }
        List<Integer> result = new ArrayList<>();
        for (Object item : list) {
            result.add(intValue(item, 0));
        }
        return result;
    }

    private String normalizeMode(String mode) {
        return StringUtils.hasText(mode) ? mode.trim().toLowerCase() : MODE_AUTO;
    }

    private String effectiveMode(String requestedMode, Map<String, Object> agentData) {
        String routedMode = stringValue(agentData.get("mode"));
        return StringUtils.hasText(routedMode) ? normalizeMode(routedMode) : requestedMode;
    }

    private String operationTypeFromPayload(Map<String, Object> payload, String fallback) {
        String operationType = firstText(payload.get("operationType"), payload.get("operation"));
        return StringUtils.hasText(operationType) ? operationType : fallback;
    }

    private String targetTaskIdFromPayload(Map<String, Object> payload, String fallback) {
        return nullableString(firstText(payload.get("targetTaskId"), fallback));
    }

    private String newRequestId(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().replace("-", "");
    }

    private String firstText(Object... values) {
        for (Object value : values) {
            String text = stringValue(value);
            if (StringUtils.hasText(text)) {
                return text;
            }
        }
        return "";
    }

    private String nullableString(Object value) {
        String text = stringValue(value);
        return StringUtils.hasText(text) ? text : null;
    }

    private double normalizeConfidence(Object value) {
        if (value == null) {
            return 0.0;
        }
        try {
            double confidence = value instanceof Number number
                    ? number.doubleValue()
                    : Double.parseDouble(String.valueOf(value).trim());
            if (confidence > 1.0 && confidence <= 100.0) {
                confidence /= 100.0;
            }
            return Math.max(0.0, Math.min(1.0, confidence));
        } catch (NumberFormatException ignored) {
            return 0.0;
        }
    }

    private boolean booleanValue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        return value != null && Boolean.parseBoolean(String.valueOf(value));
    }

    private List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .map(this::stringValue)
                .filter(StringUtils::hasText)
                .distinct()
                .limit(8)
                .toList();
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private ChatSession getOrCreateSession(String userId, String sessionId, String firstMessage) {
        if (StringUtils.hasText(sessionId)) {
            return lockOwnedSession(sessionId, userId);
        }

        ChatSession session = new ChatSession();
        session.setUserId(userId);
		session.setTitle(uniqueSessionTitle(userId, buildSessionTitle(firstMessage), null));
        session.setCreateTime(LocalDateTime.now());
        session.setUpdateTime(LocalDateTime.now());

        int inserted = chatSessionMapper.insert(session);
        if (inserted <= 0) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "创建会话失败");
        }
        return session;
    }

    private ChatSession lockOwnedSession(String sessionId, String userId) {
        ChatSession session = chatSessionMapper.selectOwnedForUpdate(sessionId, userId);
        if (session == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "会话不存在");
        }
        return session;
    }

    private void assertSessionOwner(String sessionId, String userId) {
        ChatSession session = chatSessionMapper.selectById(sessionId);
        if (session == null || !userId.equals(session.getUserId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "会话不存在");
        }
    }

    private ChatMessage saveMessage(String sessionId, String userId, String role, String content, String eventId) {
        ChatMessage message = new ChatMessage();
        message.setSessionId(sessionId);
        message.setUserId(userId);
        message.setRole(role);
        message.setContent(content);
        message.setEventId(eventId);
        message.setCreateTime(LocalDateTime.now());

        int inserted = chatMessageMapper.insert(message);
        if (inserted <= 0) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "保存聊天消息失败");
        }
        return message;
    }

    private String getCurrentUserId() {
        Map<String, Object> userMap = ThreadLocalUtil.get();
        if (userMap == null || userMap.get("id") == null) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "用户未登录");
        }
        return userMap.get("id").toString();
    }

    private int normalizeLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    private String buildSessionTitle(String content) {
        if (!StringUtils.hasText(content)) {
            return "新的对话";
        }
		return truncateSessionTitle(normalizeTitlePart(content));
	}

	private void refreshSessionTitle(ChatSession session,
	                                 String userId,
	                                 ChatSendDTO request,
	                                 String effectiveMode,
	                                 Map<String, Object> agentData,
	                                 boolean newSession) {
		if (!newSession
				&& !Boolean.TRUE.equals(request.getStartOperation())
				&& !isGenericSessionTitle(session.getTitle())) {
			return;
		}

		String action = sessionActionTitle(effectiveMode);
		String subject = resolveSessionSubject(userId, request.getTargetTaskId(), agentData);
		String detail = sessionTitleDetail(request.getContent(), action);
		String candidate;
		if (StringUtils.hasText(subject) && StringUtils.hasText(action)) {
			candidate = subject + " · " + action;
		} else if (StringUtils.hasText(action) && StringUtils.hasText(detail)) {
			candidate = action + " · " + detail;
		} else if (StringUtils.hasText(action)) {
			candidate = action;
		} else {
			candidate = request.getContent();
		}

		if (request.getPathStartDate() != null && request.getPathEndDate() != null) {
			candidate += "（" + request.getPathStartDate() + "—" + request.getPathEndDate() + "）";
		}
		candidate = uniqueSessionTitle(userId, candidate, session.getId());
		if (!candidate.equals(session.getTitle())) {
			session.setTitle(candidate);
		}
	}

	private String resolveSessionSubject(String userId,
	                                     String targetTaskId,
	                                     Map<String, Object> agentData) {
		if (StringUtils.hasText(targetTaskId)) {
			StageTask task = stageTaskMapper.selectById(targetTaskId);
			if (task != null && userId.equals(task.getUserId())) {
				String taskSubject = StringUtils.hasText(task.getCourseName())
						? task.getCourseName()
						: task.getTitle();
				if (StringUtils.hasText(taskSubject)) {
					return normalizeTitlePart(taskSubject);
				}
			}
		}

		for (String key : List.of("courseName", "course_name", "taskTitle", "taskName", "subject")) {
			String value = stringValue(agentData.get(key));
			if (StringUtils.hasText(value)) {
				return normalizeTitlePart(value);
			}
		}
		return "";
	}

	private String sessionActionTitle(String mode) {
		return switch (mode) {
			case MODE_PROFILE_BUILD -> "学习画像构建";
			case MODE_PROFILE_UPDATE -> "学习画像更新";
			case MODE_PATH_BUILD -> "学习路径规划";
			case MODE_PATH_UPDATE -> "学习路径调整";
			case MODE_DAILY_PLAN_BUILD -> "每日计划生成";
			case MODE_DAILY_PLAN_UPDATE -> "每日计划调整";
			case MODE_LEARNING_QA -> "学习问答";
			case MODE_LEARNING_EVALUATION -> "学习效果评估";
			default -> "";
		};
	}

	private String sessionTitleDetail(String content, String action) {
		String detail = normalizeTitlePart(content);
		if (!StringUtils.hasText(detail)) {
			return "";
		}
		String compact = detail.replace(" ", "");
		if (compact.equals(action)
				|| compact.matches("(构建|更新|生成|调整)?(学习画像|画像|学习路径|路径|每日计划)")) {
			return "";
		}
		int separator = Math.max(detail.indexOf('：'), detail.indexOf(':'));
		if (separator >= 0 && separator + 1 < detail.length()) {
			return detail.substring(separator + 1).trim();
		}
		return detail;
	}

	private boolean isGenericSessionTitle(String title) {
		if (!StringUtils.hasText(title)) {
			return true;
		}
		String normalized = title.replaceFirst("（\\d+）$", "");
		return normalized.equals("新的对话")
				|| normalized.matches("(构建|更新|生成|调整)?(学习画像|画像|学习路径|路径|每日计划)")
				|| normalized.matches("(学习画像构建|学习画像更新|学习路径规划|学习路径调整|每日计划生成|每日计划调整)");
	}

	private String uniqueSessionTitle(String userId, String rawTitle, String excludedSessionId) {
		String baseTitle = truncateSessionTitle(normalizeTitlePart(rawTitle));
		String lookupPrefix = baseTitle.substring(
				0,
				Math.min(baseTitle.length(), Math.max(1, MAX_SESSION_TITLE_LENGTH - 8))
		);
		List<String> existingTitles = chatSessionMapper.selectList(
				new LambdaQueryWrapper<ChatSession>()
						.eq(ChatSession::getUserId, userId)
						.likeRight(ChatSession::getTitle, lookupPrefix)
		).stream()
				.filter(item -> excludedSessionId == null || !excludedSessionId.equals(item.getId()))
				.map(ChatSession::getTitle)
				.toList();
		if (!existingTitles.contains(baseTitle)) {
			return baseTitle;
		}
		for (int index = 2; index < 1000; index++) {
			String suffix = "（" + index + "）";
			String candidate = truncateSessionTitle(baseTitle, MAX_SESSION_TITLE_LENGTH - suffix.length()) + suffix;
			if (!existingTitles.contains(candidate)) {
				return candidate;
			}
		}
		return truncateSessionTitle(baseTitle, MAX_SESSION_TITLE_LENGTH - 6)
				+ "（" + System.currentTimeMillis() % 10000 + "）";
	}

	private String normalizeTitlePart(String value) {
		return value == null ? "" : value.trim().replaceAll("\\s+", " ");
	}

	private String truncateSessionTitle(String title) {
		return truncateSessionTitle(title, MAX_SESSION_TITLE_LENGTH);
	}

	private String truncateSessionTitle(String title, int maxLength) {
		if (!StringUtils.hasText(title)) {
			return "新的对话";
		}
		if (title.length() <= maxLength) {
			return title;
		}
		return title.substring(0, Math.max(1, maxLength - 1)).trim() + "…";
    }

    private ChatMessageVO toMessageVO(ChatMessage message) {
        ChatMessageVO vo = new ChatMessageVO();
        BeanUtils.copyProperties(message, vo);
        if (message.getQaResultJson() != null) {
            var answer = conversationContext.visibleQa(message);
            vo.setContent(answer.answer());
            vo.setAnswerSource(answer.answerSource());
            vo.setAnswerStatus(answer.answerStatus());
            vo.setAnswerErrorCode(answer.answerErrorCode());
            vo.setMaterialStatus(answer.materialStatus());
            vo.setCredentialProblem(answer.credentialProblem());
            vo.setCitations(answer.citations());
            vo.setTrust(answer.trust());
            if (!answer.citations().isEmpty()) {
                vo.setArtifact(Map.of("artifactId", message.getId(), "type", "source_citations", "operation", "reference",
                        "status", "reference", "payload", Map.of("citations", answer.citations(),
                                "sourceCount", answer.citations().size(), "trust", answer.trust())));
            }
        }
        return vo;
    }

    private ChatSessionVO toSessionVO(ChatSession session) {
        ChatSessionVO vo = new ChatSessionVO();
        BeanUtils.copyProperties(session, vo);
        return vo;
    }


    private record AgentCallOutcome(Map<String, Object> payload, String operationType, String targetTaskId) {
    }
}
