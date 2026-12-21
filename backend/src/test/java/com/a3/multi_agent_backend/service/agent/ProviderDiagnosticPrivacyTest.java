package com.a3.multi_agent_backend.service.agent;

import com.a3.multi_agent_backend.agent.AgentEngineSelection;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.mapper.AgentCallLogMapper;
import com.a3.multi_agent_backend.model.dto.BuildProfileDTO;
import com.a3.multi_agent_backend.model.entity.AgentCallLog;
import com.a3.multi_agent_backend.service.AgentCallLogService;
import com.a3.multi_agent_backend.service.impl.ModelRouterServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@ExtendWith(OutputCaptureExtension.class)
class ProviderDiagnosticPrivacyTest {
    private static final String PRIVATE_INPUT = "SYNTHETIC-CLIENT-TEXT-174";
    private static final String PRIVATE_OUTPUT = "SYNTHETIC-PROVIDER-TEXT-832";
    private static final String LEGACY_URL = "http://127.0.0.1/workflow";
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void workflowKeepsCompatibilityRetryAndRecordsOnlyPayloadFingerprints(CapturedOutput console) throws Exception {
        AgentCallLogMapper mapper = mock(AgentCallLogMapper.class);
        var client = new XfyunWorkflowClient(new AgentCallLogService(mapper), new AgentEngineSelection("legacy"));
        var server = mockServer(client);
        var request = new XfyunWorkflowClient.WorkflowInvokeRequest();
        request.setUrl(LEGACY_URL);
        request.setRequestId("fixture-request");
        request.setAgentName("fixture-workflow");
        request.setWorkflowId("fixture-flow");
        request.setCourseName(PRIVATE_INPUT);
        request.setParameters(Map.of("content", PRIVATE_INPUT, "old_field", PRIVATE_INPUT));

        server.expect(requestTo(LEGACY_URL)).andExpect(jsonPath("$.parameters.old_field").exists())
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .body("old_field does not exist: " + PRIVATE_OUTPUT));
        server.expect(requestTo(LEGACY_URL)).andExpect(jsonPath("$.parameters.old_field").doesNotExist())
                .andRespond(withSuccess(json.writeValueAsString(Map.of("answer", PRIVATE_OUTPUT)), MediaType.APPLICATION_JSON));
        server.expect(requestTo(LEGACY_URL)).andExpect(jsonPath("$.parameters.old_field").doesNotExist())
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body("rate limit: " + PRIVATE_OUTPUT));
        server.expect(requestTo(LEGACY_URL)).andExpect(jsonPath("$.parameters.old_field").doesNotExist())
                .andRespond(withSuccess(json.writeValueAsString(Map.of("code", 77, "message", PRIVATE_OUTPUT)),
                        MediaType.APPLICATION_JSON));

        assertThat(client.invoke(request).getOutputJson()).contains(PRIVATE_OUTPUT);
        assertThatThrownBy(() -> client.invoke(request)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("限流").hasMessageNotContaining(PRIVATE_OUTPUT);
        assertThatThrownBy(() -> client.invoke(request)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("77").hasMessageNotContaining(PRIVATE_OUTPUT);
        server.verify();

        var rows = ArgumentCaptor.forClass(AgentCallLog.class);
        verify(mapper, times(3)).insert(rows.capture());
        var success = rows.getAllValues().get(0);
        var failure = rows.getAllValues().get(1);
        assertThat(success.getStatus()).isEqualTo("success");
        assertThat(json.readTree(success.getInputJson()).path("sha256").asText()).matches("[a-f0-9]{64}");
        assertThat(json.readTree(success.getOutputJson()).path("sha256").asText()).matches("[a-f0-9]{64}");
        assertThat(success.getCourseName()).isNull();
        assertThat(success.getWorkflowId()).isNull();
        assertThat(failure.getErrorMessage()).isEqualTo("HTTP_FAILURE");
        assertThat(failure.getOutputJson()).isNull();
        assertThat(rows.getAllValues().get(2).getErrorMessage()).isEqualTo("WORKFLOW_REJECTED");
        assertThat(rows.getAllValues().toString()).doesNotContain(PRIVATE_INPUT, PRIVATE_OUTPUT);
        assertThat(console.getAll()).doesNotContain(PRIVATE_INPUT, PRIVATE_OUTPUT);
    }

    @Test
    void profileKeepsBusinessContentOutOfLogsAcrossSuccessAndHttpFailure(CapturedOutput console) throws Exception {
        var client = new ProfileAgentClient(new AgentEngineSelection("legacy"));
        ReflectionTestUtils.setField(client, "profileBuildUrl", LEGACY_URL);
        ReflectionTestUtils.setField(client, "flowId", "fixture-flow");
        var server = mockServer(client);
        var dto = new BuildProfileDTO();
        dto.setInputText(PRIVATE_INPUT);
        String profile = json.writeValueAsString(Map.of("learningGoal", PRIVATE_OUTPUT));
        String success = json.writeValueAsString(Map.of("code", 0, "choices", new Object[] {
                Map.of("finish_reason", "stop", "delta", Map.of("content", profile))
        }));
        server.expect(requestTo(LEGACY_URL)).andRespond(withSuccess(success, MediaType.APPLICATION_JSON));
        server.expect(requestTo(LEGACY_URL)).andRespond(withStatus(HttpStatus.BAD_GATEWAY).body(PRIVATE_OUTPUT));
        assertThat(client.buildProfile(dto).getProfile().getLearningGoal()).isEqualTo(PRIVATE_OUTPUT);
        assertThatThrownBy(() -> client.buildProfile(dto)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("502").hasMessageNotContaining(PRIVATE_OUTPUT);
        assertThat(console.getAll()).doesNotContain(PRIVATE_INPUT, PRIVATE_OUTPUT);
        server.verify();
    }

    @Test
    void visionFailureReturnsStatusWithoutProviderResponseBody(CapturedOutput console) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = PRIVATE_OUTPUT.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(502, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            var service = new ModelRouterServiceImpl(json);
            ReflectionTestUtils.setField(service, "qwenVlApiKey", "fixture-key");
            ReflectionTestUtils.setField(service, "qwenVlBaseUrl", "http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
            assertThatThrownBy(() -> service.answerPhotoQuestion("data:image/png;base64," + PRIVATE_INPUT, null))
                    .isInstanceOf(BusinessException.class).hasMessageContaining("502").hasMessageNotContaining(PRIVATE_OUTPUT);
            assertThat(console.getAll()).doesNotContain(PRIVATE_INPUT, PRIVATE_OUTPUT);
        } finally {
            server.stop(0);
        }
    }

    private static MockRestServiceServer mockServer(Object client) {
        ReflectionTestUtils.setField(client, "apiKey", "fixture-key");
        ReflectionTestUtils.setField(client, "apiSecret", "fixture-secret");
        return MockRestServiceServer.bindTo((RestTemplate) ReflectionTestUtils.getField(client, "restTemplate")).build();
    }
}
