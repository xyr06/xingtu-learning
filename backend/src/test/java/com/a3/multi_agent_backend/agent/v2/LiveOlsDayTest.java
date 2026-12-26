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

@SpringBootTest(properties={"app.env-imports=optional:file:./.env.m4-unused[.properties]", "agent.runtime.worker-enabled=false"})
@ActiveProfiles("demo")
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="XINGTU_LIVE",matches="true")
@org.junit.jupiter.api.TestInstance(org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS)
class LiveOlsDayTest {
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean(reset=org.springframework.test.context.bean.override.mockito.MockReset.NONE)
    com.a3.multi_agent_backend.agent.AgentModelClients models;
    private final java.util.Set<String> synthetic=java.util.concurrent.ConcurrentHashMap.newKeySet();

    @org.junit.jupiter.api.BeforeAll void captureReviewsOnlyForSyntheticUnits() throws Exception {
        org.mockito.Mockito.doAnswer(call->{
            JsonNode result=(JsonNode)call.callRealMethod();
            var input=store.json.readTree(call.<String>getArgument(2));
            String uid=input.at("/unit/unitId").asText();
            if(synthetic.contains(uid)) {
                var info=obj().put("unitId",uid).put("title",input.at("/unit/title").asText());
                if(input.has("lesson")||input.has("visibleQuestion")) {
                    info.put("stage",input.has("lesson")?"lesson":"question");
                    info.set("review",result);
                } else {
                    info.put("stage","draft").put("blocks",result.path("blocks").size()).put("questionType",result.path("questionType").asText());
                    var kinds=info.putArray("formats");
                    for(var b:result.path("blocks")) kinds.add(b.path("type").asText()+"/"+b.path("origin").asText());
                }
                var folder=java.nio.file.Files.createDirectories(java.nio.file.Path.of("target","ols-reviews",uid));
                store.json.writeValue(folder.resolve(System.nanoTime()+".json").toFile(),info);
            }
            return result;
        }).when(models).json(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyList());
    }
    @Autowired ProjectStore store;
    @Autowired ProjectWorkflow workflow;
    @Autowired LessonQueue queue;
    @Autowired PracticeSession practice;

    private void drain(String pid,int maxAttempts) throws Exception {
        // SKIP LOCKED may return no row when another worker is acquiring a neighbouring project.
        // A poll without a claim must not count as a model attempt.
        long deadline=System.nanoTime()+java.time.Duration.ofMinutes(15).toNanos();
        while(System.nanoTime()<deadline) {
            var pending=store.db.queryForList("select id from generation_outbox where project_id=? and state='PENDING'",String.class,pid);
            if(pending.isEmpty()) return;
            int attempts=store.db.queryForObject("select sum(attempts) from generation_outbox where project_id=?",Integer.class,pid);
            assertTrue(attempts<maxAttempts,"任务未在尝试上限内终止");
            store.db.update("update generation_outbox set next_at=utc_timestamp(6) where project_id=? and state='PENDING'",pid);
            queue.consume(pid);
            Thread.sleep(120);
        }
        fail("任务未在期限内完成");
    }

    @org.junit.jupiter.api.parallel.Execution(org.junit.jupiter.api.parallel.ExecutionMode.CONCURRENT)
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"零基础，没学过回归","能代公式但不理解平方和","已会求解，希望诊断模型并迁移"})
    void fullDay(String level) throws Exception {
        String user=id();
        var project=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("title","一元线性回归 OLS").put("status","PLANNING");
            p.putArray("facts").addObject().put("label","基础").put("typedValue",level);
            p.putObject("calendar").put("minutes",180).put("days",1);
            var phase=p.putObject("path").putArray("phases").addObject().put("title","从散点到回归诊断")
                    .put("goal","拟合带截距的一元最小二乘直线，解释局限").put("phaseId",id());
            var nodes=phase.putArray("nodes");
            for(String task:List.of("画散点并判断方向","计算带符号残差与平方和","计算最小二乘斜率和截距","独立预测并区分相关和因果"))
                nodes.addObject().put("nodeId",id()).put("title",task).put("acceptance",task);
            phase.putArray("days").addObject().put("date","2027-01-01").put("minutes",180);
            return obj().put("job",store.enqueue(p,"plan",obj(),10));
        });
        String pid=required(project,"projectId");
        drain(pid,3);
        var draft=store.read(user,pid,false);
        assertEquals("PLAN_REVIEW",draft.path("status").asText());
        var confirm=((ObjectNode)draft.get("pending")).deepCopy().put("requestId",id());
        workflow.confirm(user,confirm);
        var state=store.read(user,pid,false);
        var day=state.at("/plan/days/0");
        var audit=obj().put("level",level);
        audit.set("day",day);
        var lessons=audit.putArray("lessons");
        var path=java.nio.file.Path.of("target","ols-"+pid+".json").toFile();
        int minutes=day.path("reviewMinutes").asInt()+day.at("/assessment/minutes").asInt();
        assertEquals(4,day.get("units").size());
        for(var unit:day.get("units")) synthetic.add(required(unit,"unitId"));
        drain(pid,15);
        audit.set("jobs",store.json.valueToTree(store.db.queryForList("select state,attempts from generation_outbox where project_id=?",pid)));
        for(var unit:day.get("units")) {
            String uid=required(unit,"unitId");
            var rows=store.db.queryForList("select blocks_json from lesson_snapshot where unit_id=? and rev=?",
                    String.class,uid,state.get("planRev").asLong());
            if(rows.isEmpty()) continue;
            var lesson=store.parse(rows.get(0));
            lessons.add(lesson);
            int sum=0;
            for(var part:lesson.path("timing")) sum+=part.asInt();
            assertEquals(unit.path("minutes").asInt(),sum);
            minutes+=sum;
        }
        audit.put("minutes",minutes);
        store.json.writeValue(path,audit);
        assertEquals(4,lessons.size());
        assertEquals(180,minutes);
        var exam=practice.create(user,obj().put("projectId",pid).put("dayId",required(day,"dayId"))
                .put("requestId",id()).put("scope","day"));
        assertEquals("final",required(exam,"scope"));
        assertEquals(4,exam.get("questions").size());
        assertFalse(exam.toString().contains("expectedAnswer"));
        audit.set("paper",exam);
        store.json.writeValue(path,audit);
    }
}
