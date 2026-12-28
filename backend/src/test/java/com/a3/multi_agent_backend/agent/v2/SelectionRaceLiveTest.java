package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import com.fasterxml.jackson.databind.node.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;
import static org.junit.jupiter.api.Assertions.*;

import java.net.http.*;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.*;
import org.springframework.boot.test.web.server.LocalServerPort;
import com.a3.multi_agent_backend.utils.JwtUtil;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties={"server.address=127.0.0.1","agent.runtime.worker-enabled=false"})
@ActiveProfiles("demo")
@EnabledIfEnvironmentVariable(named="XINGTU_R3_LIVE",matches="isolated")
class SelectionRaceLiveTest {
    @Autowired ProjectStore store;
    @Autowired JwtUtil jwt;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean AgentModelClients client;
    @LocalServerPort int port;
    final HttpClient http=HttpClient.newHttpClient();
    final String user=id(), uid=id(), day=id(), bid=id();
    ObjectNode post(String path,ObjectNode input) {
        try {
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path))
                .header("Token",jwt.genToken(Map.of("id",user))).header("Content-Type","application/json")
                .header("X-Xingtu-Version","2").POST(HttpRequest.BodyPublishers.ofString(input.toString())).build();
            var response=http.send(request,HttpResponse.BodyHandlers.ofString());
            return store.parse(response.body()).put("http",response.statusCode());
        } catch(Exception e) {throw new IllegalStateException(e);}
    }
    @Test void race() throws Exception {
        assertEquals("xingtu_be14",store.db.queryForObject("select database()",String.class));
        var issues=obj().arrayNode();
        org.mockito.Mockito.doAnswer(invocation->{
            var response=(com.fasterxml.jackson.databind.JsonNode)invocation.callRealMethod();
            String text=response.path("answer").asText("");
            String issue=LessonChecks.concept(text);
            if(issue!=null) issues.addObject().put("answer",text).put("issue",issue);
            return response;
        }).when(client).decision(org.mockito.Mockito.anyString(),org.mockito.Mockito.anyString(),org.mockito.Mockito.any());
        var created=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","ACTIVE").put("planRev",1).put("title","计量经济学");
            var d=p.putObject("plan").putArray("days").addObject().put("dayId",day).put("status","IN_PROGRESS");
            d.putObject("assessment").put("status","PENDING");
            var units=d.putArray("units");
            units.addObject().put("unitId",uid).put("title","残差").put("status","IN_PROGRESS");
            units.addObject().put("unitId",id()).put("title","平方和").put("status","NOT_STARTED");
            return obj();
        });
        String pid=required(created,"projectId");
        var lesson=obj();
        lesson.putArray("blocks").addObject().put("origin","supplement").put("type","case").put("id",bid)
            .putObject("body").put("text","实际19人，预测19人，残差为0。");
        store.db.update("insert into lesson_snapshot values(?,?,?,?,utc_timestamp(6))",uid,1,hash(lesson),lesson.toString());
        var ask=obj().put("requestId",id()).put("projectId",pid).put("expectedVersion",1)
                .put("content","这里残差的平方一定是正数吗？用这个例子说明。");
        ask.putObject("contextRef").put("projectId",pid).put("unitId",uid).put("unitRev",1).put("blockId",bid);
        var complete=obj().put("projectId",pid).put("dayId",day).put("unitId",uid).put("kind","COMPLETE_UNIT")
                .put("eventId",id()).put("expectedVersion",1);
        long start=System.nanoTime();
        var original=ask;
        var first=CompletableFuture.supplyAsync(()->post("/chat/send",original));
        Thread.sleep(700);
        var trace=obj().put("delayMs",(System.nanoTime()-start)/1000000).put("chatDoneBeforeEvent",first.isDone());
        trace.set("ask",ask);
        trace.set("event",complete);
        trace.set("complete",post("/v2/study-events",complete));
        var answer=first.get(100,TimeUnit.SECONDS);
        trace.set("answer",answer);
        trace.set("rejected",issues);
        if(answer.path("http").asInt()==409&&answer.at("/data/latest/version").asInt()==2) {
            ask=ask.deepCopy();
            ask.put("expectedVersion",2);
            trace.set("retry",post("/chat/send",ask));
        }
        trace.set("replay",post("/chat/send",ask));
        var read=store.read(user,pid,false);
        trace.put("version",read.path("version").asInt()).set("units",read.at("/plan/days/0/units"));
        trace.put("turns",store.db.queryForObject("select count(*) from project_turn where project_id=?",Integer.class,pid));
        java.nio.file.Files.writeString(java.nio.file.Path.of("target/r6-race.json"),trace.toString());
        assertEquals(1,trace.path("turns").asInt());
        assertEquals(3,trace.path("version").asInt());
        assertEquals("COMPLETED",trace.at("/units/0/status").asText());
        assertEquals(200,answer.path("http").asInt());
        assertEquals(answer,trace.get("replay"));
    }
}
