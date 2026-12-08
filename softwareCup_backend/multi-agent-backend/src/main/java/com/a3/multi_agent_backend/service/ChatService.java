package com.a3.multi_agent_backend.service;

import com.a3.multi_agent_backend.agent.verification.VerifiedCourseQa;
import com.a3.multi_agent_backend.agent.run.AgentRun;
import com.a3.multi_agent_backend.model.dto.ChatHistoryQueryDTO;
import com.a3.multi_agent_backend.model.dto.ChatSendDTO;
import com.a3.multi_agent_backend.model.vo.ChatMessageVO;
import com.a3.multi_agent_backend.model.vo.ChatSendVO;
import com.a3.multi_agent_backend.model.vo.ChatSessionVO;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * 聊天会话与聊天消息业务接口。
 */
public interface ChatService {

    /**
     * 发送一条用户消息，保存用户消息和 AI 回复。
     */
    ChatSendVO sendMessage(ChatSendDTO chatSendDTO);

    default ChatSendVO sendMessage(ChatSendDTO chatSendDTO, BooleanSupplier cancellation,
                                   Consumer<VerifiedCourseQa.Stage> progress) {
        return sendMessage(chatSendDTO);
    }

    default ChatSendVO sendMessage(ChatSendDTO request, BooleanSupplier cancellation,
                                   Consumer<VerifiedCourseQa.Stage> progress, Consumer<AgentRun.View> activeRun) {
        return sendMessage(request, cancellation, progress);
    }

    /**
     * 查询当前登录用户的历史会话列表。
     */
    List<ChatSessionVO> listSessions();

    /**
     * 查询某个会话的历史消息，支持上滑分页加载更早消息。
     */
    List<ChatMessageVO> listMessages(ChatHistoryQueryDTO queryDTO);

    default Map<String, Object> pendingContext(String sessionId) { return Map.of("nativeEngine", false); }

    Map<String, Object> answerPhotoQuestion(MultipartFile file, String sessionId);

    /**
     * Delete an owned chat session and all of its messages and artifacts.
     */
    void deleteSession(String sessionId);
}
