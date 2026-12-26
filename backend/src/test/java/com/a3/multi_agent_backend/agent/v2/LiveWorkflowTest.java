package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import org.springframework.test.web.servlet.MockMvc;
import com.a3.multi_agent_backend.utils.JwtUtil;

@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="XINGTU_LIVE",matches="true")
@SpringBootTest(properties={"app.env-imports=optional:file:./.env.m4-unused[.properties]", "agent.runtime.worker-enabled=false"})
@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
@ActiveProfiles("demo")
class LiveWorkflowTest {
    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwt;
    @Autowired ProjectStore store;
    @Autowired LessonQueue queue;
    String user=id();
    @Test void realQuestion() throws Exception {
        var project=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("title","统计学").put("status","ACTIVE");
            var day=p.putObject("plan").putArray("days").addObject().put("dayId","d");
            day.putArray("units").addObject().put("unitId","a").put("title","手算残差")
                    .put("criterion","会用实际值减预测值，独立给出带符号的数值").put("practiceType","数值").putArray("nodeIds").add("residual");
            return obj();
        });
        var request=obj().put("projectId",required(project,"projectId")).put("scope","unit").put("unitId","a").put("dayId","d");
        var prompts=new HashSet<String>();
        for(int i=0;i<6;i++) {
            var q=postJson("/v2/practices",request.deepCopy().put("requestId",id()));
            assertFalse(q.has("expectedAnswer"));
            assertTrue(prompts.add(q.get("prompt").asText()));
            postJson("/v2/practices/"+required(q,"practiceId")+"/hints",obj().put("requestId",id()).put("level",1));
        }
        store.json.writeValue(new java.io.File("target/live-questions.json"),log);
    }
    @Test void twoDays() throws Exception {
        store.db.update("insert into user(id,mobile,password) values(?,?,?)",user,user.substring(0,18),"isolated-test");
        var input=obj().put("content","建学习画像，我有高中数学基础，目标是能手算残差和残差平方和。从今天开始只学两天，每天30分钟。").put("requestId",id());
        var profile=postJson("/chat/send",input);
        String pid=required(profile,"projectId");
        assertEquals("PROFILE_REVIEW",profile.path("status").asText());
        button(profile.get("pending"));
        var materials=postJson("/chat/send",obj().put("projectId",pid).put("content","没有资料，按星图补充继续设计路径。").put("requestId",id()));
        assertEquals("DESIGNING",materials.path("status").asText());
        queue.consume(pid);
        var path=store.read(user,pid,false);
        assertEquals("PATH_REVIEW",path.get("status").asText());
        button(path.get("pending"));
        queue.consume(pid);
        var plan=store.read(user,pid,false);
        assertEquals("PLAN_REVIEW",plan.get("status").asText());
        assertEquals(2,plan.at("/pending/days").size());
        assertEquals(0,store.db.queryForObject("select count(*) from study_unit where project_id=?",Integer.class,pid));
        button(plan.get("pending"));
        queue.consume(pid);
        var lessons=store.db.queryForList("select blocks_json from lesson_snapshot l join study_unit u on u.id=l.unit_id where project_id=?",String.class,pid);
        assertEquals(1,lessons.size());
        log.add(store.parse(lessons.get(0)));
        var first=plan.at("/pending/days/0");
        for(String url:List.of("/v2/today","/v2/projects","/v2/projects/"+pid,"/v2/projects/"+pid+"/calendar",
                "/v2/projects/"+pid+"/path","/v2/days/"+required(first,"dayId"),
                "/v2/units/"+first.at("/units/0/unitId").asText())) {
            var response=mvc.perform(get(url).header("Token",jwt.genToken(Map.of("id",user)))).andReturn().getResponse();
            var data=store.json.readTree(response.getContentAsByteArray());
            assertEquals(200,data.path("code").asInt(),url);
            if(url.startsWith("/v2/units/")) {
                int total=0;
                for(var part:data.at("/data/timing")) total+=part.asInt();
                assertEquals(first.at("/units/0/minutes").asInt(),total);
            }
            log.addObject().put("url",url).set("result",data);
        }
        store.json.writeValue(new java.io.File("target/live-two-days.json"),log);
        var practice=obj().put("requestId",id()).put("projectId",pid).put("scope","unit")
                .put("dayId",required(first,"dayId")).put("unitId",first.at("/units/0/unitId").asText());
        var item=postJson("/v2/practices",practice);
        assertFalse(item.has("expectedAnswer"));
        assertEquals(item,postJson("/v2/practices",practice));
        postJson("/v2/practices/"+required(item,"practiceId")+"/hints",obj().put("requestId",id()).put("level",1));
        store.json.writeValue(new java.io.File("target/live-practice.json"),log);
    }
    void button(JsonNode draft) throws Exception {
        var input=obj().put("requestId",id());
        for(String k:List.of("projectId","draftId","kind","expectedVersion","contentHash")) input.set(k,draft.get(k));
        var result=postJson("/agent/runs/"+required(input,"draftId")+"/confirm",input);
        assertTrue(result.path("confirmed").asBoolean());
        log.add(draft);
    }
    ArrayNode log=JsonNodeFactory.instance.arrayNode();

    JsonNode postJson(String route,ObjectNode data) throws Exception {
        long start=System.nanoTime();
        var res=mvc.perform(post(route).header("Token",jwt.genToken(Map.of("id",user)))
                .header("X-Xingtu-Version","2").contentType("application/json").content(data.toString())).andReturn().getResponse();
        var result=store.json.readTree(res.getContentAsByteArray());
        var record=log.addObject().put("route",route).put("ms",(System.nanoTime()-start)/1000000);
        record.set("input",data);
        record.set("result",result);
        store.json.writeValue(new java.io.File("target/live-workflow.json"),log);
        assertEquals(200,result.path("code").asInt(),result.path("message").asText());
        return result.path("data");
    }

    @org.junit.jupiter.api.RepeatedTest(3) void profileAsideAndAccept() throws Exception {
        store.db.update("insert into user(id,mobile,password) values(?,?,?)",user,user.substring(0,18),"isolated-test");
        var input=obj().put("content","请帮我建计量经济学备考画像，学过概率论但计量零基础，两周后要及格，每天60分钟。").put("requestId",id());
        var r=postJson("/chat/send",input);
        assertEquals("PROFILE_REVIEW",r.path("status").asText());
        var next=obj().put("projectId",required(r,"projectId")).put("sessionId",required(r,"sessionId"));
        var aside=postJson("/chat/send",next.deepCopy().put("content","先插问一句，残差是什么？").put("requestId",id()));
        assertEquals(r.get("pending"),aside.get("pending"));
        assertTrue(aside.path("message").asText().contains("残差"));
        var confirmed=postJson("/chat/send",next.deepCopy().put("content","可以，继续").put("requestId",id()));
        assertEquals("MATERIALS",confirmed.path("status").asText(),confirmed.path("action").asText()+" "+confirmed.path("message").asText());
        var stream=mvc.perform(post("/chat/send/stream").header("Token",jwt.genToken(Map.of("id",user)))
                .header("X-Xingtu-Version","2").contentType("application/json").content(input.toString())).andReturn();
        stream.getAsyncResult(60000);
        var text=stream.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(text.contains("event:done")&&text.contains(required(r,"traceId")));
        var history=mvc.perform(get("/chat/messages").header("Token",jwt.genToken(Map.of("id",user)))
                .header("X-Xingtu-Version","2").param("sessionId",required(r,"sessionId"))).andReturn();
        assertEquals(3,store.json.readTree(history.getResponse().getContentAsByteArray()).get("data").size());
        store.json.writeValue(new java.io.File("target/live-aside.json"),log);
    }
}
