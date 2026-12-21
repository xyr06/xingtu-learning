package com.a3.multi_agent_backend.service;

import com.a3.multi_agent_backend.model.entity.ChatArtifact;

import java.util.List;
import java.util.Map;

public interface ChatArtifactService {

    Map<String, Object> createArtifact(String userId,
                                       String sessionId,
                                       String messageId,
                                       String artifactType,
                                       String operationType,
                                       String targetTaskId,
                                       Map<String, Object> payload);

    Map<String, Map<String, Object>> findByMessageIds(List<String> messageIds, String userId);

    Map<String, Object> importArtifact(String artifactId);

    Map<String, Object> generateDailyPlanDraft(String pathArtifactId, String userText);

    Map<String, Object> generateStudyResourceDraft(String sourceArtifactId);

    Map<String, Object> reviseProfileDraft(String artifactId, String sessionId, String inputText);

    void markSuperseded(String artifactId, String sessionId);

    Map<String, Object> toMap(ChatArtifact artifact);
}
