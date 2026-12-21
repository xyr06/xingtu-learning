package com.a3.multi_agent_backend.service.agent;

import com.a3.multi_agent_backend.agent.AgentEngineSelection;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.model.dto.*;
import com.a3.multi_agent_backend.model.entity.LearningProfile;
import com.a3.multi_agent_backend.model.vo.ProfileAgentCallResultVO;
import com.a3.multi_agent_backend.model.vo.ProfileAgentResultVO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.client.ResourceAccessException;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
public class ProfileAgentClient {

    @Value("${agent.profile-build-url}")
    private String profileBuildUrl;

    @Value("${agent.profile-resume-url}")
    private String profileResumeUrl;

    @Value("${agent.api-key}")
    private String apiKey;

    @Value("${agent.api-secret}")
    private String apiSecret;

    @Value("${agent.flow-id}")
    private String flowId;

    @Value("${agent.profile-update-url}")
    private String profileUpdateUrl;

    @Value("${agent.update-flow-id}")
    private String updateFlowId;

    private final RestTemplate restTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final AgentEngineSelection engine;

    public ProfileAgentClient(AgentEngineSelection engine) {
        this.engine = engine;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(30));
        requestFactory.setReadTimeout(Duration.ofMinutes(8));
        this.restTemplate = new RestTemplate(requestFactory);
    }

    //调用构建学习画像智能体
    public ProfileAgentCallResultVO buildProfile(BuildProfileDTO dto) {
        //调用 buildHeaders() 方法构建请求头
        HttpHeaders headers = buildHeaders();

        Map<String, Object> parameters = new HashMap<>();
        parameters.put("AGENT_USER_INPUT", dto.getInputText());

        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("flow_id", flowId);
        requestBody.put("uid", "pb-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        requestBody.put("parameters", parameters);
        requestBody.put("stream", false);

        String responseBody = post(profileBuildUrl, requestBody, headers);

        return parseAgentResponse(responseBody);
    }

    //调用学习画像智能体来补充信息
    public ProfileAgentCallResultVO resumeProfile(ProfileResumeDTO dto) {
        HttpHeaders headers = buildHeaders();

        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("event_id", dto.getEventId());
        requestBody.put("event_type", "resume");
        requestBody.put("content", dto.getAnswer());

        String responseBody = post(profileResumeUrl, requestBody, headers);

        return parseAgentResponse(responseBody);
    }

    //调用更新学习画像智能体
    public ProfileAgentResultVO updateProfile(UpdateProfileDTO dto, LearningProfile currentProfile) {
        HttpHeaders headers = buildHeaders();

        Map<String, Object> parameters = new HashMap<>();
        parameters.put("AGENT_USER_INPUT", buildUpdateAgentInput(dto, currentProfile));

        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("flow_id", updateFlowId);
        requestBody.put("uid", "pu-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        requestBody.put("parameters", parameters);
        requestBody.put("stream", false);

        String responseBody = post(profileUpdateUrl, requestBody, headers);

        return parseProfileResult(responseBody);
    }

     //把旧画像、新输入、指定更新字段拼成一个给智能体看的提示内容
    private String buildUpdateAgentInput(UpdateProfileDTO dto, LearningProfile currentProfile) {
        String updateFieldsText = "未指定，由系统自动识别";

        if (dto.getUpdateFields() != null && !dto.getUpdateFields().isEmpty()) {
            try {
                updateFieldsText = objectMapper.writeValueAsString(dto.getUpdateFields());
            } catch (Exception e) {
                updateFieldsText = dto.getUpdateFields().toString();
            }
        }

        return """
            你是学习画像更新智能体。
            
            请根据“当前学习画像”和“用户新输入”更新学习画像。
            
            更新规则：
            1. 如果用户新输入与旧画像冲突，以用户新输入为准。
            2. 如果 updateFields 指定了字段，优先只更新这些字段。
            3. 如果 updateFields 未指定，则根据用户新输入自动判断需要更新哪些字段。
            4. 用户没有提到的字段，尽量保持旧画像不变。
            5. weakPoints、errorPreference、resourcePreference 必须输出数组。
            6. courseName 必须输出；无法确定时输出“待确认课程”。
            7. 只能输出完整 JSON，不要输出 Markdown，不要输出解释。
            
            当前学习画像：
            {
              "courseName": "%s",
              "learningGoal": "%s",
              "foundationLevel": "%s",
              "learningHistory": "%s",
              "weakPoints": %s,
              "cognitiveStyle": "%s",
              "errorPreference": %s,
              "resourcePreference": %s,
              "availableTime": "%s"
            }
            
            指定更新字段：
            %s
            
            用户新输入：
            %s
            
            请输出更新后的完整 JSON，字段必须包括：
            {
              "courseName": "",
              "learningGoal": "",
              "foundationLevel": "",
              "learningHistory": "",
              "weakPoints": [],
              "cognitiveStyle": "",
              "errorPreference": [],
              "resourcePreference": [],
              "availableTime": ""
            }
            """.formatted(
                safe(currentProfile.getCourseName()),
                safe(currentProfile.getLearningGoal()),
                safe(currentProfile.getFoundationLevel()),
                safe(currentProfile.getLearningHistory()),
                safeArrayJson(currentProfile.getWeakPoints()),
                safe(currentProfile.getCognitiveStyle()),
                safeArrayJson(currentProfile.getErrorPreference()),
                safeArrayJson(currentProfile.getResourcePreference()),
                safe(currentProfile.getAvailableTime()),
                updateFieldsText,
                dto.getInputText()
        );
    }

    //处理空值
    private String safe(String value) {
        return value == null ? "" : value;
    }

    //处理数组 JSON 字符串
    private String safeArrayJson(String value) {
        if (!StringUtils.hasText(value)) {
            return "[]";
        }
        return value;
    }

    //构建请求头
    private HttpHeaders buildHeaders() {
        engine.requireLegacy();
        if (!StringUtils.hasText(apiKey)
                || !StringUtils.hasText(apiSecret)) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "智能体鉴权配置不完整");
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Authorization", "Bearer " + apiKey + ":" + apiSecret);

        return headers;
    }

    //调用智能体
    private String post(String url, Map<String, Object> requestBody, HttpHeaders headers) {
        HttpEntity<Map<String, Object>> requestEntity = new HttpEntity<>(requestBody, headers);

        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                ResponseEntity<String> response = restTemplate.postForEntity(
                        url,
                        requestEntity,
                        String.class
                );

                String responseBody = response.getBody();

                if (!response.getStatusCode().is2xxSuccessful() || !StringUtils.hasText(responseBody)) {
                    throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "智能体返回异常");
                }

                return responseBody;
            } catch (ResourceAccessException e) {
                if (attempt == 1 && isTlsHandshakeFailure(e)) {
                    log.warn("旧版画像工作流 TLS 握手中断，准备重试一次");
                    sleepBeforeRetry();
                    continue;
                }
                log.warn("旧版画像工作流连接失败，errorType={}", e.getClass().getSimpleName());
                throw new BusinessException(
                        ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                        "智能体服务网络连接中断，请稍后重试"
                );
            } catch (RestClientResponseException e) {
                log.warn("旧版画像工作流请求失败，status={}", e.getStatusCode().value());
                throw new BusinessException(
                        ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                        "旧版画像工作流请求失败（HTTP " + e.getStatusCode().value() + "）"
                );
            } catch (BusinessException e) {
                throw e;
            } catch (Exception e) {
                log.warn("旧版画像工作流返回异常，errorType={}", e.getClass().getSimpleName());
                throw new BusinessException(
                        ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                        "旧版画像工作流返回异常"
                );
            }
        }
        throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "智能体服务网络连接中断，请稍后重试");
    }

    private boolean isTlsHandshakeFailure(Throwable error) {
        Throwable current = error;
        while (current != null) {
            String message = current.getMessage();
            if (current instanceof javax.net.ssl.SSLHandshakeException
                    || (message != null && message.toLowerCase().contains("handshake"))) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private void sleepBeforeRetry() {
        try {
            Thread.sleep(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "智能体请求重试被中断");
        }
    }

    //解析智能体返回的 JSON 字符串
    private ProfileAgentCallResultVO parseAgentResponse(String responseBody) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);

            int code = root.path("code").asInt(-1);
            if (code != 0) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR, "旧版画像工作流拒绝请求");
            }

            String finishReason = root.path("choices")
                    .path(0)
                    .path("finish_reason")
                    .asText();

            ProfileAgentCallResultVO result = new ProfileAgentCallResultVO();

            if ("interrupt".equals(finishReason)) {
                String eventId = root.path("event_data")
                        .path("event_id")
                        .asText();

                boolean needReply = root.path("event_data")
                        .path("need_reply")
                        .asBoolean(false);

                String question = root.path("event_data")
                        .path("value")
                        .path("content")
                        .asText();

                result.setFinished(false);
                result.setNeedReply(needReply);
                result.setEventId(eventId);
                result.setQuestion(question);

                return result;
            }

            if (!"stop".equals(finishReason)) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "智能体未正常结束");
            }

            String content = root.path("choices")
                    .path(0)
                    .path("delta")
                    .path("content")
                    .asText();

            if (!StringUtils.hasText(content)) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "智能体返回内容为空");
            }

            String jsonContent = extractJsonContent(content);

            ProfileAgentResultVO profile = readProfileResult(jsonContent);

            result.setFinished(true);
            result.setNeedReply(false);
            result.setProfile(profile);

            return result;

        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warn("解析旧版画像结果失败，errorType={}", e.getClass().getSimpleName());
            throw new BusinessException(
                    ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                    "旧版画像结果格式无效"
            );
        }
    }

    private ProfileAgentResultVO readProfileResult(String jsonContent) throws JsonProcessingException {
        try {
            return objectMapper.readValue(jsonContent, ProfileAgentResultVO.class);
        } catch (JsonProcessingException firstError) {
            String repairedJson = AgentJsonSanitizer.quoteBareStringValues(jsonContent);
            if (jsonContent.equals(repairedJson)) {
                throw firstError;
            }
            log.warn("尝试修复旧版画像结果的 JSON 语法");
            return objectMapper.readValue(repairedJson, ProfileAgentResultVO.class);
        }
    }

    //从智能体返回内容中提取 JSON
    private String extractJsonContent(String content) {
        if (!StringUtils.hasText(content)) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "智能体返回内容为空");
        }

        String text = content.trim();

        if (text.startsWith("```json")) {
            text = text.replaceFirst("```json", "").trim();
        }

        if (text.startsWith("```")) {
            text = text.replaceFirst("```", "").trim();
        }

        if (text.endsWith("```")) {
            text = text.substring(0, text.length() - 3).trim();
        }

        int start = text.indexOf("{");
        int end = text.lastIndexOf("}");

        if (start == -1 || end == -1 || start > end) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "智能体返回内容不是合法 JSON");
        }

        return text.substring(start, end + 1);
    }

    //解析学习画像更新智能体返回结果
    private ProfileAgentResultVO parseProfileResult(String responseBody) {
        ProfileAgentCallResultVO result = parseAgentResponse(responseBody);

        if (!result.isFinished() || result.getProfile() == null) {
            throw new BusinessException(
                    ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                    "学习画像更新智能体未返回完整画像"
            );
        }

        return result.getProfile();
    }
}

