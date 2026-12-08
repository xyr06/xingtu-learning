package com.a3.multi_agent_backend.service.agent;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class BusinessWorkflowAgentClient {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    @Value("${agent.router-url:${agent.profile-build-url}}")
    private String routerUrl;

    @Value("${agent.learning-path-update-url:${agent.path-generate-url}}")
    private String learningPathUpdateUrl;

    @Value("${agent.daily-plan-update-url:${agent.daily-plan-url}}")
    private String dailyPlanUpdateUrl;

    @Value("${agent.learning-qa-url:${agent.router-url}}")
    private String learningQaUrl;

    @Value("${agent.router-flow-id:}")
    private String routerFlowId;

    @Value("${agent.learning-path-update-flow-id:}")
    private String learningPathUpdateFlowId;

    @Value("${agent.daily-plan-update-flow-id:}")
    private String dailyPlanUpdateFlowId;

    @Value("${agent.learning-qa-flow-id:}")
    private String learningQaFlowId;

    private final XfyunWorkflowClient workflowClient;
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    public BusinessWorkflowAgentClient(XfyunWorkflowClient workflowClient) {
        this.workflowClient = workflowClient;
    }

    public Map<String, Object> route(String requestId, Map<String, Object> routerInput) {
        XfyunWorkflowClient.WorkflowInvokeResult result = invokeWorkflow(
                requestId,
                "router",
                routerFlowId,
                routerUrl,
                "router",
                routerInput,
                "router",
                "default"
        );
        return parseMap(result.getOutputJson(), "router");
    }

    public Map<String, Object> invokeTarget(String requestId,
                                            String targetAgent,
                                            Map<String, Object> agentInput,
                                            String courseName,
                                            String courseVersion) {
        AgentEndpoint endpoint = resolveEndpoint(targetAgent);
        XfyunWorkflowClient.WorkflowInvokeResult result = invokeWorkflow(
                requestId,
                endpoint.agentName(),
                endpoint.flowId(),
                endpoint.url(),
                endpoint.uidPrefix(),
                agentInput,
                courseName,
                courseVersion
        );
        Map<String, Object> output = parseMap(result.getOutputJson(), endpoint.agentName());
        output.putIfAbsent("targetAgent", endpoint.agentName());
        return output;
    }

    private XfyunWorkflowClient.WorkflowInvokeResult invokeWorkflow(String requestId,
                                                                    String agentName,
                                                                    String flowId,
                                                                    String url,
                                                                    String uidPrefix,
                                                                    Map<String, Object> agentInput,
                                                                    String courseName,
                                                                    String courseVersion) {
        if (!StringUtils.hasText(flowId)) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), agentName + " flowId is not configured");
        }

        XfyunWorkflowClient.WorkflowInvokeRequest request = new XfyunWorkflowClient.WorkflowInvokeRequest();
        request.setRequestId(requestId);
        request.setAgentName(agentName);
        request.setWorkflowId(flowId);
        request.setUrl(url);
        request.setUidPrefix(uidPrefix);
        request.setCourseName(courseName);
        request.setCourseVersion(courseVersion);

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("AGENT_USER_INPUT", toJson(agentInput));
        request.setParameters(parameters);
        return workflowClient.invoke(request);
    }

    private AgentEndpoint resolveEndpoint(String targetAgent) {
        String normalized = normalizeAgentName(targetAgent);
        return switch (normalized) {
            case "learning_path_update", "path_update" -> new AgentEndpoint(
                    "learning_path_update",
                    learningPathUpdateFlowId,
                    learningPathUpdateUrl,
                    "path-update"
            );
            case "daily_plan_update" -> new AgentEndpoint(
                    "daily_plan_update",
                    dailyPlanUpdateFlowId,
                    dailyPlanUpdateUrl,
                    "daily-plan-update"
            );
            case "learning_qa", "qa" -> new AgentEndpoint(
                    "learning_qa",
                    learningQaFlowId,
                    learningQaUrl,
                    "learning-qa"
            );
            default -> throw new BusinessException(
                    ErrorCode.PARAMS_ERROR.getCode(),
                    "Unsupported routed agent: " + targetAgent
            );
        };
    }

    public String normalizeAgentName(String targetAgent) {
        if (!StringUtils.hasText(targetAgent)) {
            return "";
        }
        return targetAgent.trim().toLowerCase().replace('-', '_');
    }

    private Map<String, Object> parseMap(String outputJson, String agentName) {
        try {
            JsonNode node = objectMapper.readTree(outputJson);
            JsonNode unwrapped = unwrap(node);
            return objectMapper.convertValue(unwrapped, MAP_TYPE);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(
                    ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                    agentName + " output parse failed"
            );
        }
    }

    private JsonNode unwrap(JsonNode node) throws Exception {
        if (node == null || node.isNull()) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "agent output is empty");
        }
        if (node.isTextual()) {
            return unwrap(objectMapper.readTree(extractJson(node.asText())));
        }
        for (String field : new String[]{"data", "result", "output"}) {
            JsonNode nested = node.get(field);
            if (nested != null && !nested.isNull()) {
                if (nested.isTextual()) {
                    return unwrap(objectMapper.readTree(extractJson(nested.asText())));
                }
                if (nested.isObject()) {
                    return nested;
                }
            }
        }
        return node;
    }

    private String extractJson(String text) {
        String value = text == null ? "" : text.trim();
        if (value.startsWith("```json")) {
            value = value.replaceFirst("```json", "").trim();
        }
        if (value.startsWith("```")) {
            value = value.replaceFirst("```", "").trim();
        }
        if (value.endsWith("```")) {
            value = value.substring(0, value.length() - 3).trim();
        }
        int start = value.indexOf("{");
        int end = value.lastIndexOf("}");
        if (start < 0 || end <= start) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "agent output is not JSON");
        }
        return value.substring(start, end + 1);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "agent input serialization failed");
        }
    }

    private record AgentEndpoint(String agentName, String flowId, String url, String uidPrefix) {
    }
}
