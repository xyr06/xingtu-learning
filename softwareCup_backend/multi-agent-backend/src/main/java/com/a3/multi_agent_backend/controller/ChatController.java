package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog;
import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.model.dto.ChatHistoryQueryDTO;
import com.a3.multi_agent_backend.model.dto.ChatSendDTO;
import com.a3.multi_agent_backend.model.vo.ChatMessageVO;
import com.a3.multi_agent_backend.model.vo.ChatSendVO;
import com.a3.multi_agent_backend.model.vo.ChatSessionVO;
import com.a3.multi_agent_backend.service.ChatService;
import com.a3.multi_agent_backend.service.ChatArtifactService;
import com.a3.multi_agent_backend.service.ChatStreamService;
import com.a3.multi_agent_backend.service.PhotoQuestionImageStorageService;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.servlet.http.HttpServletResponse;

import java.util.List;
import java.util.Map;

/**
 * AI 聊天相关接口。
 * 所有接口都需要登录，不要在 WebConfig 白名单中放行 /chat/**。
 */
@RestController
@RequestMapping("/chat")
public class ChatController {
    @org.springframework.beans.factory.annotation.Autowired
    private com.a3.multi_agent_backend.agent.credential.AgentModelConfigService modelConfigs;

    @Autowired
    private ChatService chatService;

    @Autowired
    private ChatArtifactService chatArtifactService;

    @Autowired
    private ChatStreamService chatStreamService;

    @Autowired
    private PublicCourseCatalog publicCourseCatalog;

    @Autowired
    private PhotoQuestionImageStorageService photoImages;

    @GetMapping("/courses")
    public BaseResponse<List<PublicCourseCatalog.Course>> listCourses() {
        return ResultUtils.success(publicCourseCatalog.list(), "查询成功");
    }

    /**
     * 发送一条聊天消息。
     * sessionId 为空时后端会自动创建新会话。
     */
    @PostMapping("/send")
    public BaseResponse<ChatSendVO> sendMessage(@Valid @RequestBody ChatSendDTO chatSendDTO) {
        return ResultUtils.success(chatService.sendMessage(chatSendDTO), "发送成功");
    }

    /**
     * SSE variant of /send. It streams progress and readable message deltas,
     * then emits the same ChatSendVO structure used by the synchronous API.
     */
    @PostMapping(value = "/send/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamMessage(@Valid @RequestBody ChatSendDTO chatSendDTO,
                                    HttpServletResponse response) {
        response.addHeader(HttpHeaders.CACHE_CONTROL, "no-transform");
        response.setHeader("X-Accel-Buffering", "no");
        return chatStreamService.streamMessage(chatSendDTO);
    }

    @PostMapping(value = "/photo-qa", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public BaseResponse<Map<String, Object>> answerPhotoQuestion(
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) String sessionId) {

        return ResultUtils.success(chatService.answerPhotoQuestion(file, sessionId), "拍照答疑成功");
    }

    @GetMapping("/photo-images/{imageId}")
    public ResponseEntity<byte[]> readPhotoImage(@PathVariable String imageId) {
        Map<String, Object> user = ThreadLocalUtil.get();
        var image = user != null && user.get("id") != null
                ? photoImages.readOwned(user.get("id").toString(), imageId) : null;
        if (image == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(image.contentType()))
                .body(image.bytes());
    }

    /**
     * 查询当前用户的历史会话列表。
     */
    @GetMapping("/sessions")
    public BaseResponse<List<ChatSessionVO>> listSessions() {
        return ResultUtils.success(chatService.listSessions(), "查询成功");
    }

    @GetMapping("/sessions/{sessionId}/pending")
    public BaseResponse<Map<String, Object>> pendingContext(@PathVariable String sessionId) {
        return ResultUtils.success(chatService.pendingContext(sessionId));
    }

    @DeleteMapping("/sessions/{sessionId}")
    public BaseResponse<Boolean> deleteSession(@PathVariable String sessionId) {
        chatService.deleteSession(sessionId);
        return ResultUtils.success(true, "删除成功");
    }

    /**
     * 查询某个会话的历史消息。
     * beforeId 为空时查询最近消息；不为空时查询该消息之前的更早消息。
     */
    @GetMapping("/messages")
    public BaseResponse<List<ChatMessageVO>> listMessages(
            @RequestParam String sessionId,
            @RequestParam(required = false) String beforeId,
            @RequestParam(required = false) Integer limit) {

        ChatHistoryQueryDTO queryDTO = new ChatHistoryQueryDTO();
        queryDTO.setSessionId(sessionId);
        queryDTO.setBeforeId(beforeId);
        queryDTO.setLimit(limit);

        return ResultUtils.success(chatService.listMessages(queryDTO), "查询成功");
    }

    @PostMapping("/artifacts/{artifactId}/import")
    public BaseResponse<Map<String, Object>> importArtifact(@PathVariable String artifactId) {
        modelConfigs.requireEnabled();
        return ResultUtils.success(chatArtifactService.importArtifact(artifactId), "导入成功");
    }

    @PostMapping("/artifacts/{artifactId}/daily-plan")
    public BaseResponse<Map<String, Object>> generateDailyPlanDraft(
            @PathVariable String artifactId,
            @RequestBody(required = false) Map<String, String> request) {
        modelConfigs.requireEnabled();
        String userText = request == null ? null : request.get("userText");
        return ResultUtils.success(
                chatArtifactService.generateDailyPlanDraft(artifactId, userText),
                "每日计划生成成功"
        );
    }

    @PostMapping("/artifacts/{artifactId}/study-resources")
    public BaseResponse<Map<String, Object>> generateStudyResources(@PathVariable String artifactId) {
        modelConfigs.requireEnabled();
        return ResultUtils.success(chatArtifactService.generateStudyResourceDraft(artifactId));
    }
}
