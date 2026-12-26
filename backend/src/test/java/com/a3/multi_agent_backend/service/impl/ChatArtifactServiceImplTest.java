package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.mapper.ChatArtifactMapper;
import com.a3.multi_agent_backend.mapper.ChatMessageMapper;
import com.a3.multi_agent_backend.mapper.ChatSessionMapper;
import com.a3.multi_agent_backend.model.entity.ChatArtifact;
import com.a3.multi_agent_backend.model.entity.ChatSession;
import com.a3.multi_agent_backend.service.LearningPathService;
import com.a3.multi_agent_backend.service.LearningProfileService;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatArtifactServiceImplTest {

    @Mock
    private ChatArtifactMapper chatArtifactMapper;
    @Mock
    private ChatMessageMapper chatMessageMapper;
    @Mock
    private ChatSessionMapper chatSessionMapper;
    @Mock
    private LearningProfileService learningProfileService;
    @Mock
    private LearningPathService learningPathService;
    @Mock
    private TransactionTemplate transactions;

    private ChatArtifactServiceImpl service;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), "test"),
                ChatArtifact.class
        );
        service = new ChatArtifactServiceImpl(
                chatArtifactMapper,
                chatMessageMapper,
                chatSessionMapper,
                learningProfileService,
                learningPathService,
                transactions
        );
        ThreadLocalUtil.set(Map.of("id", "user-1"));
    }

    @AfterEach
    void tearDown() {
        ThreadLocalUtil.remove();
    }

    @Test
    void refusesImportWhenAnotherRequestAlreadyClaimedTheDraft() {
        ChatArtifact artifact = profileUpdateArtifact();
        when(chatArtifactMapper.selectOne(any())).thenReturn(artifact);
        when(chatArtifactMapper.update(isNull(), any())).thenReturn(0);

        assertThrows(BusinessException.class, () -> service.importArtifact("artifact-1"));

        verify(learningProfileService, never()).importProfileDraft(any(), any(), any());
    }

    @Test
    void persistsAdaptationRecommendationWithImportedProfileArtifact() {
        ChatArtifact artifact = profileUpdateArtifact();
        when(chatArtifactMapper.selectOne(any())).thenReturn(artifact);
        when(chatArtifactMapper.update(isNull(), any())).thenReturn(1);
        when(chatArtifactMapper.updateById(artifact)).thenReturn(1);
        when(learningProfileService.importProfileDraft(any(), any(), any())).thenReturn(Map.of(
                "profileId", "profile-1",
                "taskId", "task-1",
                "adaptation", Map.of(
                        "requiresAdjustment", true,
                        "recommendedMode", "path_update"
                )
        ));

        Map<String, Object> result = service.importArtifact("artifact-1");

        assertEquals("imported", result.get("artifactStatus"));
        assertEquals("imported", artifact.getStatus());
        assertTrue(artifact.getPayloadJson().contains("path_update"));
        assertTrue(artifact.getPayloadJson().contains("adaptationStatus"));
        verify(chatArtifactMapper).updateById(artifact);
    }

    @Test
    void replaysOriginalReceiptWithoutWritingProfileTwice() {
        ChatArtifact artifact = profileUpdateArtifact();
        when(chatArtifactMapper.selectOne(any())).thenReturn(artifact);
        when(chatArtifactMapper.update(isNull(), any())).thenReturn(1);
        when(chatArtifactMapper.updateById(artifact)).thenReturn(1);
        when(learningProfileService.importProfileDraft(any(), any(), any())).thenReturn(Map.of(
                "profileId", "profile-1", "taskId", "task-1",
                "adaptation", Map.of("recommendedMode", "path_update")));

        var first = service.importArtifact("artifact-1");
        var replay = new java.util.LinkedHashMap<>(service.importArtifact("artifact-1"));
        assertEquals(true, replay.remove("reused"));
        assertEquals(first, replay);
        verify(learningProfileService).importProfileDraft(any(), any(), any());
        verify(chatArtifactMapper).updateById(artifact);
    }

    private ChatArtifact profileUpdateArtifact() {
        ChatSession session = new ChatSession();
        session.setId("session-1");
        session.setUserId("user-1");
        when(chatSessionMapper.selectOwnedForUpdate("session-1", "user-1")).thenReturn(session);
        ChatArtifact artifact = new ChatArtifact();
        artifact.setArtifactId("artifact-1");
        artifact.setUserId("user-1");
        artifact.setSessionId("session-1");
        artifact.setArtifactType("profile");
        artifact.setOperationType("update");
        artifact.setTargetTaskId("task-1");
        artifact.setStatus("draft");
        artifact.setPayloadJson("{\"courseName\":\"数据结构\",\"learningGoal\":\"掌握图算法\"}");
        return artifact;
    }
}
