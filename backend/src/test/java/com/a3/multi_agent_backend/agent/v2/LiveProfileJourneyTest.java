package com.a3.multi_agent_backend.agent.v2;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.nio.file.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

@SpringBootTest(properties={"app.env-imports=optional:file:./.env.m4-unused[.properties]", "agent.runtime.worker-enabled=false"})
@ActiveProfiles("demo")
@EnabledIfEnvironmentVariable(named="XINGTU_LIVE",matches="true")
class LiveProfileJourneyTest {
    @Autowired ProjectWorkflow workflow;
    @Autowired ProjectStore store;
    @MockitoSpyBean ConversationStep decisions;
    @MockitoSpyBean com.a3.multi_agent_backend.agent.AgentModelClients clients;
    private final String user=id();
    private final Path path=Path.of("target","profile-journey-"+System.currentTimeMillis()+".jsonl");

    private ObjectNode send(String pid,String text) throws Exception {
        var message=obj().put("requestId",id()).put("content",text);
        if(pid!=null) message.put("projectId",pid);
        var result=workflow.chat(user,message);
        Files.writeString(path,obj().put("text",text).set("response",result)+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
        return result;
    }

    @org.junit.jupiter.api.RepeatedTest(3) void incrementalAndSingleTurn() throws Exception {
        doAnswer(call->{
            var output=(com.fasterxml.jackson.databind.JsonNode)call.callRealMethod();
            Files.writeString(path,obj().set("modelOutput",output).toString()+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
            return output;
        }).when(clients).decision(anyString(),anyString(),any());
        doAnswer(call->{
            call.<ObjectNode>getArgument(0).put("today","2026-12-14");
            var decision=(ObjectNode)call.callRealMethod();
            Files.writeString(path,obj().set("decision",decision).toString()+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
            return decision;
        }).when(decisions).decide(any());
        String goal="我概率论学过，计量刚开始，月底考，及格就行。";
        String time="12月30日考，工作日两小时。";
        String more="周六也能学三小时，其他不变。";
        var first=send(null,goal);
        String pid=required(first,"projectId");
        assertEquals("ask",first.path("action").asText());
        assertTrue(store.read(user,pid,false).path("title").asText().contains("计量"));
        var draft=send(pid,time);
        assertEquals(1440,draft.at("/pending/calendar/minutes").asInt());
        var aside=send(pid,"先问一句，残差是什么？");
        assertEquals("answer",aside.path("action").asText());
        assertEquals(draft.get("pending"),aside.get("pending"));
        var edited=send(pid,more);
        assertEquals(1800,edited.at("/pending/calendar/minutes").asInt());
        assertEquals(14,edited.at("/pending/calendar/days").asInt());
        assertEquals("MATERIALS",send(pid,"可以，继续").path("status").asText());
        var approved=store.read(user,pid,false);
        var extra=send(pid,"不是要换课，我是说线代也忘了。");
        assertTrue(extra.at("/addedFact/typedValue").asText().contains("线代"));
        var updated=store.read(user,pid,false);
        for(String key:new String[]{"profile","title","calendar","status"}) assertEquals(approved.get(key),updated.get(key));
        var once=send(null,goal+time+more);
        assertEquals("PROFILE_REVIEW",once.path("status").asText());
        assertTrue(approved.path("title").asText().contains("计量"));
        var combined=store.read(user,required(once,"projectId"),false);
        assertTrue(combined.path("title").asText().contains("计量"),combined.path("title").asText());
        assertEquals(edited.at("/pending/calendar/dates"),once.at("/pending/calendar/dates"));
        for(var r:new ObjectNode[]{edited,once}) {
            String facts=r.at("/pending/facts").toString();
            assertTrue(facts.contains("概率"));
            assertTrue(facts.contains("及格")||facts.contains("通过"));
        }
    }
}
