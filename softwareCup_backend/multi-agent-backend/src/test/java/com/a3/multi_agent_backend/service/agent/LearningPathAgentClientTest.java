package com.a3.multi_agent_backend.service.agent;

import com.a3.multi_agent_backend.agent.AgentEngineSelection;
import com.a3.multi_agent_backend.model.vo.PathAgentCallResultVO;
import com.a3.multi_agent_backend.service.AgentCallLogService;
import com.a3.multi_agent_backend.service.AgentCallLogService.Outcome;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class LearningPathAgentClientTest {

    @Test
    void retriesOnceWhenWorkflowReturnsSuccessfulButEmptyContent() {
        AgentCallLogService logService = mock(AgentCallLogService.class);
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        LearningPathAgentClient client = new LearningPathAgentClient(logService, restTemplate, new AgentEngineSelection("legacy"));
        ReflectionTestUtils.setField(client, "pathGenerateUrl", "https://example.test/path");
        ReflectionTestUtils.setField(client, "apiKey", "key");
        ReflectionTestUtils.setField(client, "apiSecret", "secret");
        ReflectionTestUtils.setField(client, "pathFlowId", "flow-1");

        String emptyResponse = """
                {
                  "code": 0,
                  "message": "Success",
                  "choices": [{
                    "delta": {"role": "assistant", "content": "", "reasoning_content": ""},
                    "index": 0,
                    "finish_reason": "stop"
                  }],
                  "usage": {"completion_tokens": 3069}
                }
                """;
        String resultJson = """
                {
                  "phaseGoal": {
                    "courseName": "计算机网络",
                    "title": "网络学习路径",
                    "goal": "掌握核心知识",
                    "foundationLevel": "一般",
                    "plannedDays": 14
                  },
                  "learningPath": {
                    "overview": "分阶段学习",
                    "startDate": "2026-06-15",
                    "endDate": "2026-06-28",
                    "milestones": []
                  }
                }
                """;
        String successResponse = """
                {
                  "code": 0,
                  "message": "Success",
                  "choices": [{
                    "delta": {"role": "assistant", "content": %s},
                    "index": 0,
                    "finish_reason": "stop"
                  }]
                }
                """.formatted(toJsonString(resultJson));

        server.expect(requestTo("https://example.test/path"))
                .andRespond(withSuccess(emptyResponse, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://example.test/path"))
                .andRespond(withSuccess(successResponse, MediaType.APPLICATION_JSON));

        PathAgentCallResultVO result = client.generatePath(
                "REQ1",
                Map.of("courseName", "计算机网络")
        );

        assertEquals("计算机网络", result.getResult().getPhaseGoal().getCourseName());
        server.verify();
        verify(logService).record(eq("REQ1"), anyString(), anyString(), anyString(), eq(Outcome.EMPTY_OUTPUT), anyLong());
        verify(logService).record(eq("REQ1"), anyString(), anyString(), anyString(), eq(Outcome.SUCCEEDED), anyLong());
    }

    private static String toJsonString(String value) {
        return "\"" + value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "\\r")
                .replace("\n", "\\n") + "\"";
    }
}
