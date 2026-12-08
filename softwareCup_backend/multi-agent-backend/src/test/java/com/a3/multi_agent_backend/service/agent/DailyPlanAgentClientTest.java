package com.a3.multi_agent_backend.service.agent;

import com.a3.multi_agent_backend.model.vo.DailyPlanAgentResultVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DailyPlanAgentClientTest {

    @Mock
    private XfyunWorkflowClient workflowClient;

    @Test
    void parsesSnakeCaseDailyPlanResult() {
        DailyPlanAgentClient client = new DailyPlanAgentClient(workflowClient);
        ReflectionTestUtils.setField(client, "dailyPlanUrl", "https://example.test");
        ReflectionTestUtils.setField(client, "dailyPlanFlowId", "flow-1");

        XfyunWorkflowClient.WorkflowInvokeResult invokeResult =
                new XfyunWorkflowClient.WorkflowInvokeResult();
        invokeResult.setOutputJson("""
                {
                  "is_valid": true,
                  "daily_plans": [
                    {
                      "date": "2026-06-16",
                      "milestone_key": "start",
                      "title": "第一天",
                      "knowledge_point": "基础概念",
                      "tasks": [
                        {
                          "type": "reading",
                          "title": "阅读",
                          "description": "阅读基础材料",
                          "estimated_minutes": 30
                        }
                      ],
                      "expected_outcome": "理解基础概念",
                      "resource_suggestions": []
                    }
                  ]
                }
                """);
        when(workflowClient.invoke(any())).thenReturn(invokeResult);

        DailyPlanAgentResultVO result = client.generate(
                "REQ1", Map.of("plannedDays", 1), "数据结构", "v1"
        );

        assertEquals(true, result.getIsValid());
        assertEquals(1, result.getDailyPlans().size());
        assertEquals("基础概念", result.getDailyPlans().get(0).getKnowledgePoint());
    }
}
