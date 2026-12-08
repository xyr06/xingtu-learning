package com.a3.multi_agent_backend.service.agent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BusinessWorkflowAgentClientTest {

    @Mock
    private XfyunWorkflowClient workflowClient;

    @Test
    void forwardsCourseVersionToLearningQaWorkflow() {
        BusinessWorkflowAgentClient client = new BusinessWorkflowAgentClient(workflowClient);
        ReflectionTestUtils.setField(client, "learningQaUrl", "https://example.test");
        ReflectionTestUtils.setField(client, "learningQaFlowId", "qa-flow-1");

        XfyunWorkflowClient.WorkflowInvokeResult invokeResult =
                new XfyunWorkflowClient.WorkflowInvokeResult();
        invokeResult.setOutputJson("{}");
        when(workflowClient.invoke(any())).thenReturn(invokeResult);

        client.invokeTarget(
                "REQ1",
                "learning_qa",
                Map.of("question", "TCP 三次握手的过程是什么？"),
                "计算机网络",
                "v1"
        );

        ArgumentCaptor<XfyunWorkflowClient.WorkflowInvokeRequest> captor =
                ArgumentCaptor.forClass(XfyunWorkflowClient.WorkflowInvokeRequest.class);
        verify(workflowClient).invoke(captor.capture());
        assertEquals("v1", captor.getValue().getCourseVersion());
    }
}
