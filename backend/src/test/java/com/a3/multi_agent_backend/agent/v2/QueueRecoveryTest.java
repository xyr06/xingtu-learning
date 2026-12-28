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
import com.a3.multi_agent_backend.agent.AgentModelClients;

@SpringBootTest(properties={"app.env-imports=optional:file:./.env.m4-unused[.properties]", "agent.runtime.worker-enabled=false"})
@ActiveProfiles("demo")
class QueueRecoveryTest {
    @Autowired ProjectStore store;
    @Autowired LessonQueue queue;
    @org.springframework.test.context.bean.override.mockito.MockitoBean AgentModelClients models;
    @Autowired StudyEvents study;

    @Autowired ProjectController controller;

    @Test void todayUsesOneInstantAcrossTwoTimeZonesAndOwners() {
        var time=Clock.fixed(Instant.parse("2026-12-16T16:01:00Z"),ZoneOffset.UTC);
        String owner=id(),other=id();
        var projects=new ArrayList<String>();
        for(int n:List.of(120,180,240)) {
            String user=n==240?other:owner;
            var created=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
                p.put("status","ACTIVE").put("title","项目"+n).put("timezone",n==180?"UTC":"Asia/Shanghai");
                var day=p.putObject("plan").putArray("days").addObject().put("dayId",id()).put("title","日目标")
                        .put("minutes",n).put("date",n==180?"2026-12-16":"2026-12-17");
                day.putArray("units").addObject().put("unitId",id()).put("title","练习").put("minutes",n).put("status","NOT_STARTED");
                return obj();
            });
            projects.add(required(created,"projectId"));
        }
        var data=controller.todayFor(owner,time);
        assertEquals(2,data.get("projects").size());
        assertEquals(300,data.get("totalMinutesPlanned").asInt());
        assertFalse(data.toString().contains(projects.get(2)));
        assertEquals(240,controller.todayFor(other,time).get("totalMinutesPlanned").asInt());
        assertThrows(BusinessException.class,()->store.read(other,projects.get(0),false));
        store.mutate(owner,"study",obj().put("requestId",id()).put("projectId",projects.get(0)),1,p->{
            ((ObjectNode)p.at("/plan/days/0")).put("minutesDone",20);
            return obj();
        });
        assertEquals(20,controller.todayFor(owner,time).path("totalMinutesDone").asInt());
        assertEquals(1,store.read(owner,projects.get(1),false).path("version").asInt());
    }

    @Autowired UnitAuthor author;

    @Test void masteryChangeDuringWritingRequiresFreshLesson() { writeLesson(false); }
    @Test void concurrentRetryOfFailedLesson() { writeLesson(true); }

    private void writeLesson(boolean retry) {
        String user=id(),uid=id();
        var initial=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("title","统计入门").put("status","ACTIVE").put("planRev",1);
            var day=p.putObject("plan").putArray("days").addObject().put("dayId",id());
            day.putArray("units").addObject().put("unitId",uid).put("minutes",15).put("criterion","自查")
                    .put("status","NOT_STARTED").putArray("nodeIds").add("n");
            return obj().put("job",store.prepareLesson(p,uid,1));
        });
        String pid=required(initial,"projectId"),job=required(initial,"job");
        var changed=new java.util.concurrent.atomic.AtomicBoolean();
        var malformed=new java.util.concurrent.atomic.AtomicInteger();
        org.mockito.Mockito.when(models.json(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyList())).thenAnswer(call->{
            if(call.<String>getArgument(1).contains("approved")) {
                var verdict=obj().put("approved",true).put("checks","已逐步验算").put("soloReady",true).put("criterionAligned",true).put("pythonRequired",false);
                verdict.putArray("issues");
                var marks=verdict.putArray("scores");
                for(int i=0;i<6;i++) marks.add(2);
                return verdict;
            }
            if(retry&&malformed.getAndIncrement()<2) return null;
            if(!retry&&changed.compareAndSet(false,true)) store.mutate(user,"study",obj().put("projectId",pid).put("requestId",id()),1,p->{
                p.putObject("mastery").put("n","REVIEW");
                return obj();
            });
            var lesson=obj();
            var blocks=lesson.putArray("blocks");
            for(int i=0;i<4;i++) blocks.addObject().put("type",i==2?"practice":"paragraph").put("origin","supplement")
                    .putObject("body").put("text","教学内容"+i);
            return lesson;
        });
        if(retry) {
            store.db.update("update generation_outbox set state='FAILED', attempts=3 where id=?",job);
            var expected=obj().put("revision",1).put("manualRetries",0);
            assertThrows(BusinessException.class,()->controller.retryJob(id(),job,expected));
            assertThrows(BusinessException.class,()->controller.retryJob(user,job,expected.deepCopy().put("revision",2)));
            Runnable run=()->{
                assertEquals(1,controller.retryJob(user,job,expected).path("manualRetries").asInt());
                queue.consume(pid);
            };
            var first=java.util.concurrent.CompletableFuture.runAsync(run);
            var second=java.util.concurrent.CompletableFuture.runAsync(run);
            java.util.concurrent.CompletableFuture.allOf(first,second).join();
            var ready=controller.snapshot(user,job);
            assertEquals("READY",required(ready,"state"));
            assertEquals(4,ready.path("attempts").asInt());
            assertFalse(ready.has("diagnostics"));
            assertEquals(3,malformed.get());
            assertTrue(store.db.queryForObject("select payload from generation_outbox where id=?",String.class,job).contains("INVALID_JSON"));
            assertEquals(1,store.db.queryForObject("select count(*) from lesson_snapshot where unit_id=?",Integer.class,uid));
            store.db.update("update generation_outbox set state='FAILED',payload=json_set(payload,'$.manualRetries',2) where id=?",job);
            assertFalse(controller.retryJob(user,job).path("canRetry").asBoolean());
            assertEquals("FAILED",required(controller.snapshot(user,job),"state"));
            store.db.update("update generation_outbox set input_rev=0 where id=?",job);
            assertEquals("STALE",required(controller.snapshot(user,job),"state"));
            assertThrows(BusinessException.class,()->controller.retryJob(user,job));
            return;
        }
        queue.consume(pid);
        assertTrue(changed.get());
        assertEquals("PENDING",store.db.queryForObject("select state from generation_outbox where id=?",String.class,job));
        assertEquals(0,store.db.queryForObject("select count(*) from lesson_snapshot where unit_id=?",Integer.class,uid));
        queue.consume(pid);
        var expected=hash(author.inputs(store.read(user,pid,false),uid));
        assertEquals(expected,store.db.queryForObject("select input_hash from lesson_snapshot where unit_id=?",String.class,uid));
    }

    @Test void cancelAndRetryOnlyOwnedWorkWithoutLosingDays() {
        String user=id();
        var initial=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","PLANNING");
            p.putObject("calendar").put("days",14);
            var payload=obj();
            payload.putArray("days").addObject().put("title","第一天");
            return obj().put("job",store.enqueue(p,"plan",payload,10));
        });
        String job=required(initial,"job"),pid=required(initial,"projectId");
        var pending=controller.snapshot(user,job);
        assertEquals(1,pending.get("done").asInt());
        assertEquals(404,assertThrows(BusinessException.class,()->controller.cancelJob(id(),job)).getCode());
        store.db.update("update generation_outbox set state='RUNNING',attempts=1,lease_until=utc_timestamp(6)+interval 1 minute where id=?",job);
        var running=controller.snapshot(user,job);
        var cancelled=controller.cancelJob(user,job);
        assertEquals("CANCELLED",cancelled.get("state").asText());
        assertEquals("CANCELLED",controller.cancelJob(user,job).get("state").asText());
        assertTrue(cancelled.get("canRetry").asBoolean());
        queue.consume(pid);
        assertEquals("PLANNING",store.read(user,pid,false).get("status").asText());
        assertThrows(BusinessException.class,()->controller.retryJob(id(),job));
        var retry=controller.retryJob(user,job);
        assertEquals("PENDING",retry.get("state").asText());
        long last=0;
        for(var jobState:List.of(pending,running,cancelled,retry)) {
            assertEquals(1,jobState.get("done").asInt());
            assertTrue(jobState.get("lastEventId").asLong()>last);
            last=jobState.get("lastEventId").asLong();
        }
        store.db.update("update generation_outbox set state='READY' where id=?",job);
        assertEquals(409,assertThrows(BusinessException.class,()->controller.cancelJob(user,job)).getCode());
    }

    @Test void rollingWindowUsesPlanRevision() {
        var user=id();
        var initial=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","ACTIVE").put("planRev",1);
            var days=p.putObject("plan").putArray("days");
            for(int i=0;i<6;i++) {
                var d=days.addObject().put("dayId","d"+i);
                d.putObject("assessment").put("status","PENDING");
                d.putArray("units").addObject().put("unitId","u"+i).put("status","NOT_STARTED");
                if(i<4) store.enqueue(p,"lesson",obj().put("unitId","u"+i),i+10);
            }
            return obj();
        });
        var pid=required(initial,"projectId");
        var cmd=obj().put("projectId",pid).put("dayId","d0").put("unitId","u0").put("eventId",id()).put("kind","COMPLETE_UNIT");
        assertEquals(4,study.apply(user,cmd).get("jobIds").size());
        study.apply(user,cmd.deepCopy().put("eventId",id()).put("requestId",id()));
        var units=store.db.queryForList("select payload->>'$.unitId' from generation_outbox where project_id=? and input_rev=1 order by 1",
                String.class,pid);
        assertEquals(List.of("u0","u1","u2","u3","u4"),units);
    }

    @Test void pauseDuringGenerationResumesFromCheckpoint() {
        var user=id();
        var initial=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","PLANNING");
            p.putObject("calendar").put("days",2).put("minutes",120);
            var phase=p.putObject("path").putArray("phases").addObject().put("phaseId","a").put("title","阶段一");
            phase.putArray("nodes").addObject().put("nodeId","n1");
            var dates=phase.putArray("days");
            for(int i=0;i<2;i++) dates.addObject().put("date","2027-01-0"+(i+1)).put("minutes",60);
            return obj().put("job",store.enqueue(p,"plan",obj(),10));
        });
        var pid=required(initial,"projectId");
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        org.mockito.Mockito.when(models.json(org.mockito.Mockito.any(),org.mockito.Mockito.anyString(),org.mockito.Mockito.anyString(),
                org.mockito.Mockito.anyList())).thenAnswer(inv->{
            if(inv.<String>getArgument(1).contains("feasible"))
                return store.parse("{\"checks\":[{\"feasible\":true,\"proof\":\"独立算例核对\"}],\"issues\":[]}");
            if(calls.incrementAndGet()==1)
                store.mutate(user,"chat",obj().put("requestId",id()).put("projectId",pid),1,p->{p.put("status","PAUSED");return obj();});
            var answer=obj().put("title","第"+calls.get()+"日").put("objective","达标");
            answer.putArray("units").addObject().put("title","解题").put("objective","计算").put("practiceType","数值")
                    .put("criterion","独立算对").putArray("activities").add("算例");
            return answer;
        });
        queue.consume(pid);
        queue.consume(pid);
        assertEquals(1,calls.get());
        assertEquals("PENDING",store.db.queryForObject("select state from generation_outbox where id=?",String.class,required(initial,"job")));
        store.mutate(user,"chat",obj().put("requestId",id()).put("projectId",pid),2,p->{p.put("status","PLANNING");return obj();});
        queue.consume(pid);
        assertEquals("PLAN_REVIEW",store.read(user,pid,false).path("status").asText());
        assertEquals(2,calls.get());
    }

    @Test void longPlanRecovers() {
        var user=id();
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        org.mockito.Mockito.when(models.json(org.mockito.Mockito.any(),org.mockito.Mockito.anyString(),org.mockito.Mockito.anyString(),
                org.mockito.Mockito.anyList())).thenAnswer(inv->{
            if(inv.<String>getArgument(1).contains("feasible"))
                return store.parse("{\"checks\":[{\"feasible\":true,\"proof\":\"独立算例核对\"}],\"issues\":[]}");
            int count=calls.incrementAndGet();
            if(count==13) throw new BusinessException(503,"模拟断线");
            var input=store.parse(inv.getArgument(2));
            var answer=obj().put("title","学习日 "+input.get("phaseDay")).put("objective","达标");
            answer.putArray("units").addObject().put("title","解题").put("objective","计算").put("practiceType","数值")
                    .put("criterion","独立算对").putArray("activities").add("算例");
            return answer;
        });
        var initial=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","PLANNING");
            p.putObject("calendar").put("days",30).put("minutes",1800);
            var phase=p.putObject("path").putArray("phases").addObject().put("phaseId","a").put("title","第一阶段");
            phase.putArray("nodes").addObject().put("nodeId","n1");
            var dates=phase.putArray("days");
            for(int i=0;i<30;i++) dates.addObject().put("date",LocalDate.of(2027,1,1).plusDays(i).toString()).put("minutes",60);
            return obj().put("job",store.enqueue(p,"plan",obj(),10));
        });
        var pid=required(initial,"projectId");
        var job=required(initial,"job");
        queue.consume(pid);
        assertEquals(12,store.db.queryForObject("select json_length(payload,'$.days') from generation_outbox where id=?",Integer.class,job));
        assertEquals("PLANNING",store.read(user,pid,false).path("status").asText());
        store.db.update("update generation_outbox set state='RUNNING',lease_until=utc_timestamp(6)-interval 1 second where id=?",job);
        queue.consume(pid);
        var p=store.read(user,pid,false);
        assertEquals("PLAN_REVIEW",p.get("status").asText());
        assertEquals(31,calls.get());
        assertEquals(30,p.at("/pending/days").size());
        for(var d:p.at("/pending/days"))
            assertEquals(60,d.at("/units/0/minutes").asInt()+d.at("/assessment/minutes").asInt()+d.path("reviewMinutes").asInt());
        assertEquals("final",p.at("/pending/days/29/assessment/scope").asText());
    }
}
