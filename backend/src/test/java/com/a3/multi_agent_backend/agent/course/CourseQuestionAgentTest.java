package com.a3.multi_agent_backend.agent.course;

import com.a3.multi_agent_backend.agent.AgentExecutor;
import com.a3.multi_agent_backend.agent.AgentRequest.ExecutionContext;
import com.a3.multi_agent_backend.agent.AgentResult;
import com.a3.multi_agent_backend.agent.ModelGateway;
import com.a3.multi_agent_backend.agent.ModelGateway.Answer;
import com.a3.multi_agent_backend.agent.ModelGateway.SystemMessage;
import com.a3.multi_agent_backend.agent.ModelGateway.ToolCall;
import com.a3.multi_agent_backend.agent.ModelGateway.ToolCalls;
import com.a3.multi_agent_backend.agent.ModelGateway.ToolResult;
import com.a3.multi_agent_backend.agent.ModelGateway.UserMessage;
import com.a3.multi_agent_backend.agent.ToolRegistry;
import com.a3.multi_agent_backend.agent.course.CourseQuestionAgent.CourseAccess;
import com.a3.multi_agent_backend.service.CourseEvidenceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CourseQuestionAgentTest {
    private static final String TOOL = "search_course_material";
    private static final String QUESTION = "TCP 如何处理数据丢失？";
    private static final CourseAccess COURSE = new CourseAccess("learner-a", "计算机网络", "spring-term");
    private final ObjectMapper json = new ObjectMapper();
    private final CourseEvidenceService evidence = mock(CourseEvidenceService.class);

    @Test
    void looksUpOnlyTheServerAuthorizedCourseAndVersion() {
        when(evidence.retrieve("计算机网络", "spring-term", "TCP 重传", 2)).thenReturn(List.of(Map.of(
                "sourceId", "knowledge-point:example-1", "title", "TCP", "content", "到期未确认时重传。")));
        ModelGateway gateway = () -> (history, tools, control) -> {
            assertThat(history.get(0)).isInstanceOf(SystemMessage.class);
            assertThat(history.get(1)).isEqualTo(new UserMessage(QUESTION));
            assertThat(tools).extracting(ToolRegistry.Definition::name).containsExactly(TOOL);
            if (history.size() == 2) {
                return request("{\"query\":\" TCP 重传 \",\"limit\":2}");
            }
            var result = (ToolResult) history.get(3);
            assertThat(result.callId()).isEqualTo("lookup-1");
            assertThat(result.contentJson()).contains("knowledge-point:example-1", "到期未确认时重传。");
            return new Answer("TCP 会重传未确认的数据。knowledge-point:example-1");
        };

        var result = new CourseQuestionAgent(gateway, evidence, json).answer(COURSE, QUESTION, () -> false, event -> {});

        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCEEDED);
        assertThat(result.toolCalls()).isEqualTo(1);
        verify(evidence).retrieve("计算机网络", "spring-term", "TCP 重传", 2);
    }

    @Test
    void rejectsModelSuppliedIdentityCourseAndVersionBeforeQuerying() {
        ModelGateway gateway = () -> (history, tools, control) -> {
            if (history.size() == 2) {
                return request("{\"query\":\"TCP\",\"courseName\":\"private\",\"courseVersion\":\"latest\",\"userId\":\"learner-b\"}");
            }
            assertThat(history.get(3)).isEqualTo(new ToolResult("lookup-1", "{\"error\":\"INVALID_ARGUMENT\"}"));
            return new Answer("当前无法查询课程资料。");
        };
        var result = new CourseQuestionAgent(gateway, evidence, json).answer(COURSE, QUESTION, () -> false, event -> {});

        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCEEDED);
        verifyNoInteractions(evidence);
    }

    @Test
    void rejectsReuseOfCourseGrantByAnotherUser() {
        var registry = new ToolRegistry(json, List.of(new SearchCourseMaterialTool(COURSE, evidence, json)));
        ModelGateway gateway = () -> (history, tools, control) -> {
            if (history.size() == 1) {
                return request("{\"query\":\"TCP\"}");
            }
            assertThat(history.get(2)).isEqualTo(new ToolResult("lookup-1", "{\"error\":\"FORBIDDEN\"}"));
            return new Answer("当前无法查询课程资料。");
        };
        var request = new com.a3.multi_agent_backend.agent.AgentRequest(
                QUESTION, new ExecutionContext("learner-b", Set.of(TOOL)));

        var result = new AgentExecutor(gateway, registry, AgentExecutor.Limits.defaults())
                .execute(request, () -> false, event -> {});

        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCEEDED);
        verifyNoInteractions(evidence);
    }

    private static ToolCalls request(String arguments) {
        return new ToolCalls(List.of(new ToolCall("lookup-1", TOOL, arguments)));
    }
}
