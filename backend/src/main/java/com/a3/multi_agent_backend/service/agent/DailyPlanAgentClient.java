package com.a3.multi_agent_backend.service.agent;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.model.vo.DailyPlanAgentResultVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class DailyPlanAgentClient {

    private static final String AGENT_NAME = "每日计划智能体";

    @Value("${agent.daily-plan-url:${agent.path-generate-url}}")
    private String dailyPlanUrl;

    @Value("${agent.daily-plan-flow-id:}")
    private String dailyPlanFlowId;

    private final XfyunWorkflowClient workflowClient;
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    public DailyPlanAgentClient(XfyunWorkflowClient workflowClient) {
        this.workflowClient = workflowClient;
    }

    public DailyPlanAgentResultVO generate(String requestId,
                                           Map<String, Object> agentInput,
                                           String courseName,
                                           String courseVersion) {
        if (!StringUtils.hasText(dailyPlanFlowId)) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "每日计划智能体 flowId 未配置");
        }

        XfyunWorkflowClient.WorkflowInvokeRequest request =
                new XfyunWorkflowClient.WorkflowInvokeRequest();
        request.setRequestId(requestId);
        request.setAgentName(AGENT_NAME);
        request.setWorkflowId(dailyPlanFlowId);
        request.setUrl(dailyPlanUrl);
        request.setUidPrefix("daily-plan");
        request.setCourseName(courseName);
        request.setCourseVersion(courseVersion);

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("AGENT_USER_INPUT", toJson(agentInput));
        request.setParameters(parameters);

        XfyunWorkflowClient.WorkflowInvokeResult invokeResult = workflowClient.invoke(request);
        return parseResult(invokeResult.getOutputJson());
    }

    private DailyPlanAgentResultVO parseResult(String outputJson) {
        try {
            JsonNode node = unwrap(objectMapper.readTree(outputJson));
            DailyPlanAgentResultVO result = objectMapper.treeToValue(node, DailyPlanAgentResultVO.class);
            if (result.getDailyPlans() == null && node.has("learningPath")) {
                result.setDailyPlans(objectMapper.convertValue(
                        node.path("learningPath").path("dailyPlans"),
                        objectMapper.getTypeFactory().constructCollectionType(
                                java.util.List.class,
                                com.a3.multi_agent_backend.model.vo.PathAgentResultVO.DailyPlanItem.class
                        )
                ));
            }
            return result;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(
                    ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                    "每日计划智能体输出格式无效"
            );
        }
    }

    private JsonNode unwrap(JsonNode node) throws Exception {
        if (node == null || node.isNull()) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "每日计划智能体结果为空");
        }
        if (node.isTextual()) {
            return unwrap(objectMapper.readTree(extractJson(node.asText())));
        }
        if (node.isArray()) {
            ObjectNode wrapper = objectMapper.createObjectNode();
            wrapper.set("dailyPlans", node);
            return wrapper;
        }
        if (node.has("dailyPlans") || node.has("daily_plans")) {
            return node;
        }
        JsonNode nestedPlans = findDailyPlans(node, 0);
        if (nestedPlans != null && nestedPlans.isArray()) {
            ObjectNode wrapper = node.isObject() ? (ObjectNode) node : objectMapper.createObjectNode();
            wrapper.set("dailyPlans", nestedPlans);
            return wrapper;
        }
        if (node.has("learningPath") || node.has("learning_path")) {
            JsonNode path = node.has("learningPath") ? node.path("learningPath") : node.path("learning_path");
            JsonNode plans = path.has("dailyPlans") ? path.path("dailyPlans") : path.path("daily_plans");
            if (plans.isArray()) {
                ((ObjectNode) node).set("dailyPlans", plans);
                return node;
            }
        }
        for (String field : new String[]{"data", "result", "output"}) {
            if (node.has(field)) {
                return unwrap(node.path(field));
            }
        }
        throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "每日计划智能体缺少 dailyPlans");
    }

    private JsonNode findDailyPlans(JsonNode node, int depth) {
        if (node == null || node.isNull() || depth > 6) {
            return null;
        }
        if (node.isTextual()) {
            try {
                return findDailyPlans(objectMapper.readTree(extractJson(node.asText())), depth + 1);
            } catch (Exception ignored) {
                return null;
            }
        }
        for (String field : new String[]{
                "dailyPlans", "daily_plans", "dailyPlanList", "daily_plan_list",
                "plans", "planList", "plan_list", "items"
        }) {
            JsonNode value = node.path(field);
            if (value.isArray()) {
                return value;
            }
        }
        if (node.isObject()) {
            var fields = node.fields();
            while (fields.hasNext()) {
                JsonNode found = findDailyPlans(fields.next().getValue(), depth + 1);
                if (found != null && found.isArray()) {
                    return found;
                }
            }
        }
        if (node.isArray()) {
            for (JsonNode item : node) {
                JsonNode found = findDailyPlans(item, depth + 1);
                if (found != null && found.isArray()) {
                    return found;
                }
            }
        }
        return null;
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
        int objectStart = value.indexOf("{");
        int objectEnd = value.lastIndexOf("}");
        int arrayStart = value.indexOf("[");
        int arrayEnd = value.lastIndexOf("]");
        if (objectStart >= 0 && objectEnd > objectStart
                && (arrayStart < 0 || objectStart < arrayStart)) {
            return value.substring(objectStart, objectEnd + 1);
        }
        if (arrayStart >= 0 && arrayEnd > arrayStart) {
            return value.substring(arrayStart, arrayEnd + 1);
        }
        return value;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "每日计划请求序列化失败");
        }
    }
}
