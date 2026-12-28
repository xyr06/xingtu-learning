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
class ReaderRaceTest {
    @Autowired ProjectStore store;
    @Autowired JwtUtil jwt;
    @LocalServerPort int port;
    final HttpClient http=HttpClient.newHttpClient();
    String user,uid,day,bid,second;
    ObjectNode post(String path,ObjectNode input) {
        try {
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path))
                .header("Token",jwt.genToken(Map.of("id",user))).header("Content-Type","application/json")
                .header("X-Xingtu-Version","2").POST(HttpRequest.BodyPublishers.ofString(input.toString())).build();
            var response=http.send(request,HttpResponse.BodyHandlers.ofString());
            return store.parse(response.body()).put("http",response.statusCode());
        } catch(Exception e) {throw new IllegalStateException(e);}
    }
    @Test void sessionRecovery() throws Exception {
        run("RECOVER");
    }
    @Test void race() throws Exception {
        var results=obj().putArray("runs");
        for(String order:java.util.List.of("OVERLAP","ANSWER_FIRST","COMPLETE_FIRST")) {
            for(int n=0;n<3;n++) {
                results.add(run(order));
                java.nio.file.Files.writeString(java.nio.file.Path.of("target/r7-race.json"),results.toString());
            }
        }
        for(var trace:results) {
            assertEquals(200,trace.at("/answer/http").asInt(),trace.toString());
            assertEquals(1,trace.path("turns").asInt());
            assertEquals(1,trace.path("completions").asInt());
            assertEquals("COMPLETED",trace.at("/units/0/status").asText());
            assertEquals("IN_PROGRESS",trace.at("/units/1/status").asText());
            assertEquals(trace.get("answer"),trace.get("replay"));
            assertEquals(trace.at("/ask/contextRef/unitId"),trace.get("boundUnit"));
            assertEquals("REQUEST_ID_REUSED",trace.at("/reuse/data/reason").asText());
            assertEquals("SELECTION_INVALID",trace.at("/invalid/data/reason").asText());
            assertEquals("VERSION_CONFLICT",trace.at("/stale/data/reason").asText());
            assertEquals("ARCHIVED",trace.at("/archived/data/reason").asText());
            assertEquals(404,trace.at("/other/http").asInt());
        }
    }
    ObjectNode event(String pid,String kind,String unit,ObjectNode trace) {
        var req=obj().put("eventId",id()).put("projectId",pid).put("dayId",day).put("kind",kind).put("unitId",unit);
        var payload=req.putObject("payload");
        if(kind.equals("EXTERNAL_TIME")) {
            var end=java.time.Instant.now().minusSeconds(1);
            payload.put("start",end.minusSeconds(6).toString()).put("end",end.toString());
        }
        var response=post("/v2/study-events",req);
        trace.withArray("events").addObject().put("code",response.path("code").asInt()).put("revision",response.at("/data/revision").asInt()).set("request",req);
        if(kind.equals("COMPLETE_UNIT")) assertEquals(response,post("/v2/study-events",req));
        return response;
    }
    ObjectNode run(String order) throws Exception {
        user=id();uid=id();day=id();bid=id();second=id();
        assertEquals("xingtu_be14",store.db.queryForObject("select database()",String.class));
        var created=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","ACTIVE").put("planRev",1).put("title","计量经济学");
            var d=p.putObject("plan").putArray("days").addObject().put("dayId",day).put("status","IN_PROGRESS");
            d.putObject("assessment").put("status","PENDING");
            var units=d.putArray("units");
            units.addObject().put("unitId",uid).put("title","残差").put("status","IN_PROGRESS");
            units.addObject().put("unitId",second).put("title","平方和").put("status","NOT_STARTED");
            return obj();
        });
        String pid=required(created,"projectId");
        var lesson=obj();
        lesson.putArray("blocks").addObject().put("origin","supplement").put("type","case").put("id",bid)
            .putObject("body").put("text","青湖实际23人，预测19人，残差为4。");
        store.db.update("insert into lesson_snapshot values(?,?,?,?,utc_timestamp(6))",uid,1,hash(lesson),lesson.toString());
        var trace=obj().put("order",order);
        event(pid,"START_UNIT",uid,trace);
        var ask=obj().put("requestId",id()).put("projectId",pid).put("content","只用青湖这条线路举例，残差为什么为正？");
        ask.putObject("contextRef").put("projectId",pid).put("unitId",uid).put("dayId",day).put("unitRev",1).put("blockId",bid);
        ask.put("expectedVersion",1);
        if(order.equals("RECOVER")) {
            String sid=id();
            store.db.update("insert into project_session(session_id,project_id,owner_id,scope,unit_id,title,updated) values(?,?,?,'project',null,'项目会话',utc_timestamp(6))",sid,pid,user);
            var version=store.read(user,pid,false).path("version").asLong();
            store.mutate(user,"lifecycle",obj().put("projectId",pid).put("requestId",id()),version,p->{p.put("sessionId",sid);return obj();});
            trace.set("conflict",post("/chat/send",ask));
            assertEquals("VERSION_CONFLICT",trace.at("/conflict/data/reason").asText(),trace.toString());
            ask.put("expectedVersion",store.read(user,pid,false).path("version").asLong()).put("requestId",id());
            trace.set("wrongSession",post("/chat/send",ask.deepCopy().put("sessionId",sid)));
            assertEquals("SESSION_MISMATCH",trace.at("/wrongSession/data/reason").asText(),trace.toString());
            assertEquals("STOP",trace.at("/wrongSession/data/recovery").asText());
            ask.put("requestId",id());
            for(String key:new String[]{"first","follow"}) {
                trace.set(key+"Input",ask.deepCopy());
                var reply=post("/chat/send",ask);
                trace.set(key,reply);
                assertEquals(200,reply.path("http").asInt(),reply.toString());
                assertEquals(reply,post("/chat/send",ask));
                ask.put("requestId",id()).put("sessionId",reply.at("/data/sessionId").asText())
                        .put("expectedVersion",store.read(user,pid,false).path("version").asLong()).put("content","那如果实际只有18人呢？");
                int turns=store.db.queryForObject("select count(*) from project_turn where project_id=?",Integer.class,pid);
                trace.put(key+"Turns",turns);
                assertEquals(key.equals("first")?1:2,turns);
            }
            assertEquals(trace.at("/first/data/sessionId"),trace.at("/follow/data/sessionId"));
            assertEquals(uid,store.db.queryForObject("select unit_id from project_session where session_id=?",String.class,ask.path("sessionId").asText()));
            java.nio.file.Files.writeString(java.nio.file.Path.of("target/r9-session.json"),trace.toString());
            return trace;
        }
        trace.set("ask",ask);
        long start=System.nanoTime();
        var first=new CompletableFuture<ObjectNode>();
        if(!order.equals("COMPLETE_FIRST")) {
            trace.put("askVersion",store.read(user,pid,false).get("version").asInt());
            first=CompletableFuture.supplyAsync(()->post("/chat/send",ask));
            if(order.equals("ANSWER_FIRST")) first.get(90,TimeUnit.SECONDS);
            else Thread.sleep(450);
        }
        trace.put("beforeEventsMs",(System.nanoTime()-start)/1000000).put("answered",first.isDone());
        event(pid,"EXTERNAL_TIME",uid,trace);
        event(pid,"COMPLETE_UNIT",uid,trace);
        event(pid,"START_UNIT",second,trace);
        if(order.equals("COMPLETE_FIRST")) {
            trace.put("askVersion",store.read(user,pid,false).get("version").asInt());
            first.complete(post("/chat/send",ask));
        }
        trace.set("answer",first.get(90,TimeUnit.SECONDS));
        trace.set("replay",post("/chat/send",ask));
        var read=store.read(user,pid,false);
        trace.put("version",read.path("version").asInt()).set("units",read.at("/plan/days/0/units"));
        trace.put("turns",store.db.queryForObject("select count(*) from project_turn where project_id=?",Integer.class,pid));
        trace.put("completions",store.db.queryForObject("select count(*) from study_event where project_id=? and payload->>'$.kind'='COMPLETE_UNIT'",Integer.class,pid));
        var sessions=store.db.queryForList("select unit_id from project_session where project_id=? and session_id=?",String.class,pid,trace.at("/answer/data/sessionId").asText());
        if(!sessions.isEmpty()) trace.put("boundUnit",sessions.get(0));
        trace.set("reuse",post("/chat/send",ask.deepCopy().put("content","更改问题").put("expectedVersion",0)));
        var invalid=ask.deepCopy().put("requestId",id()).put("expectedVersion",read.path("version").asLong());
        invalid.withObject("/contextRef").put("quote","无效选区");
        trace.set("invalid",post("/chat/send",invalid));
        trace.set("stale",post("/chat/send",ask.deepCopy().put("requestId",id()).put("expectedVersion",1)));
        String owner=user;
        user=id();
        trace.set("other",post("/chat/send",ask));
        user=owner;
        store.mutate(user,"lifecycle",obj().put("projectId",pid).put("requestId",id()),read.path("version").asLong(),p->{p.put("status","ARCHIVED");return obj();});
        trace.set("archived",post("/chat/send",ask.deepCopy().put("requestId",id())));
        return trace;
    }
}
