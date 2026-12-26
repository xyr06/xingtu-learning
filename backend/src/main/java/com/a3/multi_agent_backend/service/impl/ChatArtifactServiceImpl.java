package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.agent.run.NativeChatAgent;
import com.a3.multi_agent_backend.agent.AgentEngineSelection;
import com.a3.multi_agent_backend.agent.planning.StudyResourceBundles;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.mapper.ChatArtifactMapper;
import com.a3.multi_agent_backend.mapper.ChatMessageMapper;
import com.a3.multi_agent_backend.mapper.ChatSessionMapper;
import com.a3.multi_agent_backend.mapper.StageTaskMapper;
import com.a3.multi_agent_backend.model.dto.ChatSendDTO;
import com.a3.multi_agent_backend.model.entity.ChatArtifact;
import com.a3.multi_agent_backend.model.entity.ChatMessage;
import com.a3.multi_agent_backend.model.entity.ChatSession;
import com.a3.multi_agent_backend.model.entity.StageTask;
import com.a3.multi_agent_backend.service.ChatArtifactService;
import com.a3.multi_agent_backend.service.ChatService;
import com.a3.multi_agent_backend.service.LearningPathService;
import com.a3.multi_agent_backend.service.LearningProfileService;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ChatArtifactServiceImpl implements ChatArtifactService {
    private static final String IMPORT_RECEIPT = "_importReceipt";

    @Autowired
    private NativeChatAgent nativeChatAgent;

    @Autowired
    private AgentEngineSelection engine;

    @Autowired
    private StudyResourceBundles studyResources;

    @Autowired
    private StageTaskMapper stageTasks;

    @Autowired
    private ObjectProvider<ChatService> chat;

    private final ChatArtifactMapper chatArtifactMapper;
    private final ChatMessageMapper chatMessageMapper;
    private final ChatSessionMapper chatSessionMapper;
    private final LearningProfileService learningProfileService;
    private final LearningPathService learningPathService;
    private final TransactionTemplate transactions;
    private final ObjectMapper objectMapper = new ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    public ChatArtifactServiceImpl(ChatArtifactMapper chatArtifactMapper,
                                   ChatMessageMapper chatMessageMapper,
                                   ChatSessionMapper chatSessionMapper,
                                   LearningProfileService learningProfileService,
                                   LearningPathService learningPathService,
                                   TransactionTemplate transactions) {
        this.chatArtifactMapper = chatArtifactMapper;
        this.chatMessageMapper = chatMessageMapper;
        this.chatSessionMapper = chatSessionMapper;
        this.learningProfileService = learningProfileService;
        this.learningPathService = learningPathService;
        this.transactions = transactions;
    }

    @Override
    public Map<String, Object> createArtifact(String userId,
                                              String sessionId,
                                              String messageId,
                                              String artifactType,
                                              String operationType,
                                              String targetTaskId,
                                              Map<String, Object> payload) {
        ChatArtifact artifact = new ChatArtifact();
        artifact.setArtifactId(generateId());
        artifact.setUserId(userId);
        artifact.setSessionId(sessionId);
        artifact.setMessageId(messageId);
        artifact.setArtifactType(artifactType);
        artifact.setOperationType(operationType);
        artifact.setTargetTaskId(targetTaskId);
        artifact.setPayloadJson(writeJson(payload));
        artifact.setStatus("draft");
        artifact.setCreateTime(LocalDateTime.now());
        artifact.setUpdateTime(LocalDateTime.now());
        if (chatArtifactMapper.insert(artifact) != 1) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "保存聊天产物失败");
        }
        return toMap(artifact);
    }

    @Override
    public Map<String, Map<String, Object>> findByMessageIds(List<String> messageIds, String userId) {
        if (messageIds == null || messageIds.isEmpty()) {
            return Map.of();
        }
        return chatArtifactMapper.selectList(
                        new LambdaQueryWrapper<ChatArtifact>()
                                .eq(ChatArtifact::getUserId, userId)
                                .in(ChatArtifact::getMessageId, messageIds)
                ).stream()
                .collect(Collectors.toMap(ChatArtifact::getMessageId, this::toMap));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> importArtifact(String artifactId) {
        String userId = currentUserId();
        ChatArtifact locator = findOwnedArtifact(artifactId, userId);
        ChatSession session = lockSession(locator.getSessionId(), userId);
        ChatArtifact artifact = findOwnedArtifact(artifactId, userId, true);
        if ("imported".equals(artifact.getStatus())) {
            return replayImport(artifact);
        }
        if ("superseded".equals(artifact.getStatus())) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "该草稿已有更新版本");
        }
        int claimed = chatArtifactMapper.update(
                null,
                new LambdaUpdateWrapper<ChatArtifact>()
                        .eq(ChatArtifact::getArtifactId, artifact.getArtifactId())
                        .eq(ChatArtifact::getUserId, userId)
                        .eq(ChatArtifact::getStatus, "draft")
                        .set(ChatArtifact::getStatus, "importing")
                        .set(ChatArtifact::getUpdateTime, LocalDateTime.now())
        );
        if (claimed != 1) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "该草稿正在导入或状态已经变化，请勿重复操作");
        }
        artifact.setStatus("importing");

        Map<String, Object> payload = readJson(artifact.getPayloadJson());
        Map<String, Object> result;
        Map<String, Object> followUpMessage = null;
        if (StudyResourceBundles.ARTIFACT_TYPE.equals(artifact.getArtifactType())) {
            result = studyResources.save(userId, artifact.getArtifactId(), artifact.getTargetTaskId(), payload);
            artifact.setImportedEntityId(result.get("bundleId").toString());
        } else if (nativeChatAgent != null && nativeChatAgent.hasDraft(payload)) {
            result = nativeChatAgent.confirm(userId, artifact.getSessionId(), payload);
            artifact.setImportedEntityId(String.valueOf(result.get("profile".equals(artifact.getArtifactType()) ? "profileId" : "pathId")));
            if (result.get("adaptation") instanceof Map<?, ?> adaptation) {
                payload.put("adaptation", adaptation);
                payload.put("adaptationStatus", "pending");
            }
            if ("path".equals(artifact.getArtifactType())) {
                followUpMessage = saveMessage(session, "assistant", "学习路径已导入。可以直接回复「生成每日计划」继续。");
            }
        } else if ("profile".equals(artifact.getArtifactType())) {
            normalizeProfileCourseName(artifact, payload);
            result = learningProfileService.importProfileDraft(
                    payload, artifact.getOperationType(), artifact.getTargetTaskId()
            );
            artifact.setImportedEntityId(String.valueOf(result.get("profileId")));
            if (result.get("adaptation") instanceof Map<?, ?> adaptation) {
                payload.put("adaptation", adaptation);
                payload.put("adaptationStatus", "pending");
            }
        } else if ("path".equals(artifact.getArtifactType())) {
            result = learningPathService.importPathDraft(artifact.getTargetTaskId(), payload);
            artifact.setImportedEntityId(String.valueOf(result.get("pathId")));
            recordLinkedPlanningAction(artifact, payload, "REPLAN_PATH");
            followUpMessage = saveMessage(
                    session,
                    "assistant",
                    "学习路径已成功导入。需要继续时，可以直接回复“生成每日计划”，"
                            + "也可以点击上方学习路径卡片中的“生成每日计划”按钮。"
            );
        } else if ("daily_plan".equals(artifact.getArtifactType())) {
            Map<String, Object> dailyPlanPayload = new LinkedHashMap<>(payload);
            dailyPlanPayload.put("updateMode", "update".equals(artifact.getOperationType()));
            result = learningPathService.importDailyPlanDraft(artifact.getTargetTaskId(), dailyPlanPayload);
            artifact.setImportedEntityId(String.valueOf(result.get("pathId")));
            recordLinkedPlanningAction(artifact, payload, "REPLAN_DAILY_PLAN");
        } else {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "不支持的聊天产物类型");
        }

        Map<String, Object> data = new LinkedHashMap<>(result);
        data.put("artifactId", artifact.getArtifactId());
        data.put("artifactStatus", "imported");
        if (followUpMessage != null) {
            data.put("followUpMessage", followUpMessage);
        }
        payload.put(IMPORT_RECEIPT, data);
        artifact.setPayloadJson(writeJson(payload));
        artifact.setStatus("imported");
        artifact.setUpdateTime(LocalDateTime.now());
        if (chatArtifactMapper.updateById(artifact) != 1) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "保存导入结果失败");
        }
        supersedeOtherDrafts(artifact);
        return data;
    }

    private Map<String, Object> replayImport(ChatArtifact artifact) {
        var payload = readJson(artifact.getPayloadJson());
        boolean bundle = StudyResourceBundles.ARTIFACT_TYPE.equals(artifact.getArtifactType());
        var visibleBundle = bundle ? studyResources.read(artifact.getUserId(), artifact.getImportedEntityId()) : Map.of();
        var replay = new LinkedHashMap<String, Object>();
        if (payload.get(IMPORT_RECEIPT) instanceof Map<?, ?> saved) {
            replay.putAll(objectMapper.convertValue(saved, new TypeReference<Map<String, Object>>() {}));
        } else if (bundle) {
            replay.put("bundleId", artifact.getImportedEntityId());
            replay.put("pathId", visibleBundle.get("pathId"));
            replay.put("profileId", visibleBundle.get("profileId"));
        } else {
            if (nativeChatAgent != null && nativeChatAgent.hasDraft(payload)) {
                replay.putAll(nativeChatAgent.savedConfirmation(artifact.getUserId(), artifact.getSessionId(), payload));
            }
            if (replay.isEmpty()) replay.putAll(legacyImportReceipt(artifact, payload));
        }
        replay.put("artifactId", artifact.getArtifactId());
        replay.put("artifactStatus", "imported");
        replay.put("reused", true);
        return replay;
    }

    private Map<String, Object> legacyImportReceipt(ChatArtifact artifact, Map<String, Object> payload) {
        var receipt = new LinkedHashMap<String, Object>();
        String taskId = artifact.getTargetTaskId();
        if ("profile".equals(artifact.getArtifactType())) {
            receipt.put("profileId", artifact.getImportedEntityId());
            if (taskId == null && artifact.getImportedEntityId() != null) {
                var task = stageTasks.selectOne(new LambdaQueryWrapper<StageTask>()
                        .eq(StageTask::getUserId, artifact.getUserId())
                        .eq(StageTask::getProfileId, artifact.getImportedEntityId()).last("LIMIT 1"));
                if (task != null) taskId = task.getTaskId();
            }
            if (payload.containsKey("courseName")) receipt.put("courseName", payload.get("courseName"));
            if (payload.containsKey("adaptation")) receipt.put("adaptation", payload.get("adaptation"));
        } else {
            receipt.put("pathId", artifact.getImportedEntityId());
        }
        if (taskId != null) receipt.put("taskId", taskId);
        return receipt;
    }

    private void recordLinkedPlanningAction(ChatArtifact artifact,
                                            Map<String, Object> payload,
                                            String planningAction) {
        if (payload == null || !Boolean.parseBoolean(String.valueOf(payload.get("profileLinkedAdjustment")))) {
            return;
        }
        String sourceProfileVersionId = payload.get("sourceProfileVersionId") == null
                ? ""
                : String.valueOf(payload.get("sourceProfileVersionId")).trim();
        if (StringUtils.hasText(sourceProfileVersionId)) {
            learningProfileService.recordPlanningAction(
                    sourceProfileVersionId, planningAction, artifact.getTargetTaskId()
            );
            return;
        }
        if (StringUtils.hasText(artifact.getTargetTaskId())) {
            learningProfileService.recordLatestPlanningAction(artifact.getTargetTaskId(), planningAction);
        }
    }

    private void supersedeOtherDrafts(ChatArtifact imported) {
        LambdaUpdateWrapper<ChatArtifact> wrapper = new LambdaUpdateWrapper<ChatArtifact>()
                .eq(ChatArtifact::getUserId, imported.getUserId())
                .eq(ChatArtifact::getArtifactType, imported.getArtifactType())
                .eq(ChatArtifact::getStatus, "draft")
                .ne(ChatArtifact::getArtifactId, imported.getArtifactId())
                .set(ChatArtifact::getStatus, "superseded")
                .set(ChatArtifact::getUpdateTime, LocalDateTime.now());
        if (StringUtils.hasText(imported.getTargetTaskId())) {
            wrapper.eq(ChatArtifact::getTargetTaskId, imported.getTargetTaskId());
        } else {
            wrapper.eq(ChatArtifact::getSessionId, imported.getSessionId())
                    .eq(ChatArtifact::getOperationType, imported.getOperationType());
        }
        chatArtifactMapper.update(null, wrapper);
    }

    private void normalizeProfileCourseName(ChatArtifact artifact, Map<String, Object> payload) {
        if (artifact == null || payload == null || !"build".equals(artifact.getOperationType())) {
            return;
        }
        String confirmedCourseName = findConfirmedCourseName(artifact.getSessionId(), artifact.getUserId());
        if (StringUtils.hasText(confirmedCourseName)) {
            payload.put("courseName", confirmedCourseName.trim());
        }
    }

    private String findConfirmedCourseName(String sessionId, String userId) {
        if (!StringUtils.hasText(sessionId) || !StringUtils.hasText(userId)) {
            return "";
        }
        List<ChatMessage> messages = new ArrayList<>(chatMessageMapper.selectList(
                new LambdaQueryWrapper<ChatMessage>()
                        .eq(ChatMessage::getSessionId, sessionId)
                        .eq(ChatMessage::getUserId, userId)
                        .orderByDesc(ChatMessage::getCreateTime)
                        .last("LIMIT 80")
        ));
        Collections.reverse(messages);

        boolean waitingForCourseAnswer = false;
        String confirmedCourseName = "";
        for (ChatMessage message : messages) {
            if ("assistant".equals(message.getRole())
                    && StringUtils.hasText(message.getEventId())
                    && message.getEventId().startsWith("local-profile-course:")) {
                waitingForCourseAnswer = true;
                continue;
            }
            if (waitingForCourseAnswer
                    && "user".equals(message.getRole())
                    && StringUtils.hasText(message.getContent())) {
                String content = message.getContent().trim();
                if (!isOperationCommand(content)) {
                    confirmedCourseName = content;
                    waitingForCourseAnswer = false;
                }
            }
        }
        return confirmedCourseName;
    }

    private boolean isOperationCommand(String content) {
        return "构建画像".equals(content)
                || "更新画像".equals(content)
                || "构建学习路径".equals(content)
                || content.startsWith("构建学习路径：")
                || "更新路径".equals(content)
                || "构建每日计划".equals(content);
    }

    @Override
    public Map<String, Object> generateDailyPlanDraft(String pathArtifactId, String userText) {
        String userId = currentUserId();
        ChatArtifact locator = findOwnedArtifact(pathArtifactId, userId);
        String sessionId = locator.getSessionId();
        String text = userText == null ? "" : userText.strip();
        if (text.length() > 1000) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "消息内容不能超过 1000 个字符");
        }
        if (engine != null && engine.nativeEngine()) {
            ChatArtifact path = transactions.execute(status -> {
                lockSession(sessionId, userId);
                return requireDailyPlanSource(pathArtifactId, userId);
            });
            ChatSendDTO request = new ChatSendDTO();
            request.setSessionId(sessionId);
            request.setMode("daily_plan_build");
            request.setTargetTaskId(path.getTargetTaskId());
            request.setContent(text.isBlank() ? "生成每日计划" : text);
            request.setStartOperation(true);
            return objectMapper.convertValue(chat.getObject().sendMessage(request).getAssistantMessage(), new TypeReference<>() {});
        }

        ChatArtifact path = transactions.execute(status -> {
            ChatSession session = lockSession(sessionId, userId);
            ChatArtifact importedPath = requireDailyPlanSource(pathArtifactId, userId);
            if (StringUtils.hasText(text)) {
                saveMessage(session, "user", text);
            }
            return importedPath;
        });

        Map<String, Object> payload = learningPathService.generateDailyPlanDraft(path.getTargetTaskId());
        int planCount = payload.get("dailyPlans") instanceof List<?> list ? list.size() : 0;
        return transactions.execute(status -> {
            ChatSession session = lockSession(sessionId, userId);
            requireDailyPlanSource(pathArtifactId, userId);
            Map<String, Object> message = saveMessage(session, "assistant",
                    "每日计划方案已生成，共 " + planCount + " 天。请检查内容，确认无误后再导入每日计划。");
            Map<String, Object> artifact = createArtifact(userId, sessionId,
                    String.valueOf(message.get("id")), "daily_plan", "build", path.getTargetTaskId(), payload);
            message.put("artifact", artifact);
            return message;
        });
    }

    private ChatArtifact requireDailyPlanSource(String artifactId, String userId) {
        ChatArtifact path = findOwnedArtifact(artifactId, userId, true);
        if (!"path".equals(path.getArtifactType()) || !"imported".equals(path.getStatus())) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "请先导入学习路径，再生成每日计划");
        }
        Long pendingDraftCount = chatArtifactMapper.selectCount(new LambdaQueryWrapper<ChatArtifact>()
                .eq(ChatArtifact::getUserId, userId)
                .eq(ChatArtifact::getArtifactType, "daily_plan")
                .eq(ChatArtifact::getTargetTaskId, path.getTargetTaskId())
                .eq(ChatArtifact::getStatus, "draft"));
        if (pendingDraftCount != null && pendingDraftCount > 0) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "已有待确认的每日计划，请先检查并导入");
        }
        return path;
    }

    @Override
    public Map<String, Object> generateStudyResourceDraft(String sourceArtifactId) {
        String owner = currentUserId();
        ChatArtifact source = requireStudyResourceSource(sourceArtifactId, owner, false);
        var payload = studyResources.prepare(owner, source.getTargetTaskId(), source.getImportedEntityId());
        return transactions.execute(status -> {
            ChatSession session = lockSession(source.getSessionId(), owner);
            requireStudyResourceSource(sourceArtifactId, owner, true);
            studyResources.validateDraft(owner, payload);
            var userMessage = saveMessage(session, "user", "生成个性化学习资料");
            var message = saveMessage(session, "assistant", "讲解文档和实操案例已生成。展开检查后，可保存到当前学习路径。");
            var artifact = createArtifact(owner, session.getId(), message.get("id").toString(),
                    StudyResourceBundles.ARTIFACT_TYPE, "build", source.getTargetTaskId(), payload);
            supersedeOtherDrafts(findOwnedArtifact(artifact.get("artifactId").toString(), owner, true));
            message.put("artifact", artifact);
            message.put("userMessage", userMessage);
            return message;
        });
    }

    private ChatArtifact requireStudyResourceSource(String id, String owner, boolean lock) {
        ChatArtifact source = findOwnedArtifact(id, owner, lock);
        if (!"imported".equals(source.getStatus())
                || !List.of("path", "daily_plan").contains(source.getArtifactType())
                || !StringUtils.hasText(source.getTargetTaskId()) || !StringUtils.hasText(source.getImportedEntityId())) {
            throw new BusinessException(409, "请先导入学习路径，再生成个性化资料");
        }
        return source;
    }

    private Map<String, Object> saveMessage(ChatSession session, String role, String content) {
        ChatMessage message = new ChatMessage();
        message.setSessionId(session.getId());
        message.setUserId(session.getUserId());
        message.setRole(role);
        message.setContent(content);
        message.setCreateTime(LocalDateTime.now());
        if (chatMessageMapper.insert(message) != 1) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "保存聊天消息失败");
        }
        session.setUpdateTime(LocalDateTime.now());
        chatSessionMapper.updateById(session);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", message.getId());
        data.put("sessionId", message.getSessionId());
        data.put("role", message.getRole());
        data.put("content", message.getContent());
        data.put("eventId", null);
        data.put("createTime", message.getCreateTime());
        return data;
    }

    @Override
    public Map<String, Object> reviseProfileDraft(String artifactId, String sessionId, String inputText) {
        String userId = currentUserId();
        ChatArtifact artifact = findOwnedArtifact(artifactId, userId);
        if (!sessionId.equals(artifact.getSessionId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "聊天产物不存在");
        }
        if (!"profile".equals(artifact.getArtifactType())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "只能继续修改画像草稿");
        }
        if (!"draft".equals(artifact.getStatus())) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "该画像草稿当前不可修改");
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("payload", learningProfileService.updateProfileDraft(
                readJson(artifact.getPayloadJson()), inputText
        ));
        result.put("operationType", artifact.getOperationType());
        result.put("targetTaskId", artifact.getTargetTaskId());
        return result;
    }

    @Override
    public void markSuperseded(String artifactId, String sessionId) {
        int updated = chatArtifactMapper.update(null, new LambdaUpdateWrapper<ChatArtifact>()
                .eq(ChatArtifact::getArtifactId, artifactId)
                .eq(ChatArtifact::getSessionId, sessionId)
                .eq(ChatArtifact::getUserId, currentUserId())
                .eq(ChatArtifact::getStatus, "draft")
                .set(ChatArtifact::getStatus, "superseded")
                .set(ChatArtifact::getUpdateTime, LocalDateTime.now()));
        if (updated != 1) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "原画像草稿已变更，请重新打开会话");
        }
    }

    @Override
    public Map<String, Object> toMap(ChatArtifact artifact) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("artifactId", artifact.getArtifactId());
        data.put("type", artifact.getArtifactType());
        data.put("operation", artifact.getOperationType());
        data.put("targetTaskId", artifact.getTargetTaskId());
        data.put("status", artifact.getStatus());
        Map<String, Object> payload = readJson(artifact.getPayloadJson());
        payload.remove(IMPORT_RECEIPT);
        if ("photo_qa_image".equals(artifact.getArtifactType()) || "photo_qa".equals(artifact.getArtifactType())) {
            if (payload.remove("imageUrl") != null) {
                payload.putIfAbsent("imageId", artifact.getArtifactId());
            }
        }
        if (StudyResourceBundles.ARTIFACT_TYPE.equals(artifact.getArtifactType())) {
            if (!studyResources.validSource(payload)) {
                payload = Map.of();
                data.put("status", "withdrawn");
            } else {
                payload = studyResources.visibleItems(artifact.getUserId(), payload);
            }
        }
        data.put("payload", payload);
        data.put("importedEntityId", artifact.getImportedEntityId());
        return data;
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "聊天产物保存失败");
        }
    }

    private Map<String, Object> readJson(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "聊天产物解析失败");
        }
    }

    private String generateId() {
        return "ART" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
    }

    private ChatArtifact findOwnedArtifact(String artifactId, String userId) {
        return findOwnedArtifact(artifactId, userId, false);
    }

    private ChatArtifact findOwnedArtifact(String artifactId, String userId, boolean lock) {
        ChatArtifact artifact = chatArtifactMapper.selectOne(
                new LambdaQueryWrapper<ChatArtifact>()
                        .eq(ChatArtifact::getArtifactId, artifactId)
                        .eq(ChatArtifact::getUserId, userId)
                        .last(lock ? "LIMIT 1 FOR UPDATE" : "LIMIT 1")
        );
        if (artifact == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "聊天产物不存在");
        }
        return artifact;
    }

    private ChatSession lockSession(String sessionId, String userId) {
        ChatSession session = chatSessionMapper.selectOwnedForUpdate(sessionId, userId);
        if (session == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "会话不存在");
        }
        return session;
    }

    private String currentUserId() {
        Map<String, Object> user = ThreadLocalUtil.get();
        if (user == null || user.get("id") == null) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "用户未登录");
        }
        return user.get("id").toString();
    }
}
