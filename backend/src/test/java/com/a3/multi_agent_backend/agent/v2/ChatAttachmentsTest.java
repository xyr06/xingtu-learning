package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import static com.a3.multi_agent_backend.agent.AgentModelClients.Role.STAR;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"app.env-imports=optional:file:./.env.m4-unused[.properties]", "agent.runtime.worker-enabled=false"})
@ActiveProfiles("demo")
class ChatAttachmentsTest {
    @Autowired ProjectStore store;
    @Autowired ProjectWorkflow workflow;
    @Autowired ChatAttachments attachments;
    @MockitoBean AgentModelClients client;
    final String user=id(),source=id(),rev=hash(obj().put("source",source));

    ObjectNode setup() {
        store.db.update("""
            insert into agent_material(id,user_id,file_name,file_ext,byte_size,checksum,title,status,page_count)
            values(?,?,'scan.png','png',123,?,'scan','READY',1)
            """,source,user,rev);
        var data=obj();
        data.putArray("regions").addObject().put("text","已知实际值10，预测12，求残差").put("privateField","hidden");
        store.db.update("insert into material_page values(?,?,1,'OCR','READY',?)",source,rev,data.toString());
        var input=obj().put("requestId",id()).put("content","请解释附件里的题");
        input.putArray("attachmentIds").add(source);
        return input;
    }

    @Test void ownerOnlyReplayAndRevocation() {
        var input=setup();
        assertEquals(404,assertThrows(BusinessException.class,()->workflow.chat(id(),input)).getCode());
        when(client.decision(anyString(),anyString(),any())).thenAnswer(call->{
            String context=call.getArgument(1);
            assertTrue(context.contains("已知实际值10"));
            assertFalse(context.contains("privateField"));
            return obj().put("action","answer").put("answer","文件1第1页，10减去12等于负二");
        });
        var receipt=workflow.chat(user,input);
        assertFalse(receipt.has("attachmentHash"));
        assertEquals(receipt,workflow.chat(user,input));
        verify(client,times(1)).decision(anyString(),anyString(),any());
        var turn=store.parse(store.db.queryForObject("select turn_json from project_turn where owner_id=? and session_id=?",
                String.class,user,required(receipt,"sessionId")));
        assertFalse(turn.toString().contains("privateField"));
        store.db.update("update material_page set state='EXCLUDED' where material_id=?",source);
        assertThrows(BusinessException.class,()->workflow.chat(user,input));
        attachments.redact(user,turn);
        assertTrue(turn.path("sourceUnavailable").asBoolean());
        assertFalse(turn.toString().contains("负二"));
    }

    @Test void noCommitIfContentChangesWhileGenerating() {
        var input=setup();
        when(client.decision(anyString(),anyString(),any())).thenAnswer(call->{
            store.db.update("update material_page set regions=json_set(regions,'$.regions[0].text','changed') where material_id=?",source);
            return obj().put("action","answer").put("answer","旧答复");
        });
        assertEquals(409,assertThrows(BusinessException.class,()->workflow.chat(user,input)).getCode());
        assertEquals(0,store.db.queryForObject("select count(*) from project_turn where owner_id=?",Integer.class,user));
    }

    @Test void examPromptInsideImageBlockedBeforeModel() {
        var input=setup();
        var paper=obj().put("practiceId",id());
        paper.putArray("questions").addObject().put("questionId",id()).put("prompt","已知实际值10，预测12，求残差");
        store.db.update("insert into practice_instance values(?,?,?,null,?,?,?,?,?)",paper.get("practiceId").asText(),id(),user,
                id(),hash(paper),paper.toString(),"[]",obj().put("state","IN_PROGRESS").toString());
        assertEquals(403,assertThrows(BusinessException.class,()->workflow.chat(user,input)).getCode());
        verify(client,never()).decision(anyString(),anyString(),any());
    }
}
