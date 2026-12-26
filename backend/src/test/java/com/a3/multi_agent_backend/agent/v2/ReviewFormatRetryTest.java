package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.obj;

class ReviewFormatRetryTest {
    private static com.fasterxml.jackson.databind.node.ObjectNode passing() {
        var ok=obj();
        ok.putArray("issues");
        ok.putArray("checks").addObject().put("proof","独立核对").put("feasible",true);
        return ok;
    }
    private static com.fasterxml.jackson.databind.node.ObjectNode malformed() {
        var bad=obj();
        bad.putArray("issues");
        bad.putArray("checks");
        return bad;
    }
    private static com.fasterxml.jackson.databind.node.ArrayNode content() {
        var units=obj().putArray("units");
        units.addObject().put("title","单元");
        return units;
    }

    @Test void malformedThenValidIsAcceptedAndPromptStatesExpectedCount() {
        var client=mock(AgentModelClients.class);
        when(client.json(any(),anyString(),anyString(),anyList())).thenReturn(malformed(),passing());
        assertNull(SelfStudy.audit(client,obj(),content(),"units"));
        var prompts=ArgumentCaptor.forClass(String.class);
        verify(client,times(2)).json(any(),prompts.capture(),anyString(),anyList());
        assertTrue(prompts.getAllValues().get(1).contains("应为 1 项"),
                "expected retry prompt to state expected count, got: "+prompts.getAllValues().get(1));
    }

    @Test void malformedTwiceStillFails() {
        var client=mock(AgentModelClients.class);
        when(client.json(any(),anyString(),anyString(),anyList())).thenReturn(malformed());
        assertEquals(SelfStudy.FORMAT_ISSUE,SelfStudy.audit(client,obj(),content(),"units"));
        verify(client,times(2)).json(any(),anyString(),anyString(),anyList());
    }

    @Test void contentVerdictIsNotAskedAgain() {
        var client=mock(AgentModelClients.class);
        var rejected=obj();
        rejected.putArray("issues").add("示范与自测数据相同");
        rejected.putArray("checks").addObject().put("proof","x").put("feasible",false);
        when(client.json(any(),anyString(),anyString(),anyList())).thenReturn(rejected,passing());
        assertNotNull(SelfStudy.audit(client,obj(),content(),"units"));
        verify(client,times(1)).json(any(),anyString(),anyString(),anyList());
    }
}
