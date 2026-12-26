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

class AdjustmentsTest {
    @Autowired ProjectStore store;
    @Autowired Adjustments adjustments;
    @Autowired ProjectController controller;
    @Autowired ProjectRecords records;

    private ObjectNode rules(String end) {
        var rules=obj().put("start","2027-01-01").put("end",end);
        rules.putArray("rules").addObject().put("minutes",60);
        return rules;
    }

    private String initial(String user) {
        var result=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","ACTIVE").put("planRev",1);
            p.set("calendar",CalendarCompiler.compile(rules("2027-01-03")));
            var days=p.putObject("plan").putArray("days");
            var phase=p.putObject("path").putArray("phases").addObject();
            phase.set("days",p.at("/calendar/dates").deepCopy());
            for(int i=1;i<=3;i++) {
                var d=days.addObject().put("dayId","d"+i).put("date","2027-01-0"+i).put("title","第"+i+"天").put("minutes",60).put("reviewMinutes",3);
                d.putObject("assessment").put("status",i==1?"GRADED":"PENDING");
                d.putArray("units").addObject().put("unitId","u"+i).put("title","单元"+i).put("minutes",30).put("status",i==1?"COMPLETED":"NOT_STARTED");
                if(i==1) d.put("noteId","preserved").put("status","COMPLETED");
            }
            return obj();
        });
        return required(result,"projectId");
    }

    @Test void delayNeedsConfirmationAndProtectsHistory() {
        String user=id(),pid=initial(user);
        var request=obj().put("requestId",id()).put("expectedVersion",1).put("reason","请假");
        var calendar=rules("2027-01-04");
        request.set("calendar",calendar);
        calendar.putArray("off").add("2027-01-01");
        assertThrows(BusinessException.class,()->adjustments.propose(user,pid,request));
        calendar.putArray("off").add("2027-01-02");
        var preview=adjustments.propose(user,pid,request);
        assertEquals(2,preview.get("affected").size());
        assertEquals("2027-01-02",store.read(user,pid,false).at("/plan/days/1/date").asText());
        String aid=required(preview,"adjustmentId");
        var submit=obj().put("projectId",pid).put("requestId",id()).put("expectedVersion",2).put("contentHash","stale");
        assertThrows(BusinessException.class,()->adjustments.confirm(user,aid,submit));
        submit.set("contentHash",preview.get("contentHash"));
        assertThrows(BusinessException.class,()->adjustments.confirm(id(),aid,submit));
        var response=adjustments.confirm(user,aid,submit);
        assertEquals(response,adjustments.confirm(user,aid,submit));
        var project=store.read(user,pid,false);
        assertEquals(3,project.get("version").asInt());
        assertEquals("preserved",project.at("/plan/days/0/noteId").asText());
        assertEquals("2027-01-04",project.at("/plan/days/2/date").asText());
        assertEquals("2027-01-03",project.at("/path/phases/0/days/1/date").asText());
    }

    @Test void startedNextDayCannotUndoEvenBeforeFirstMinute() {
        String user=id(),pid=initial(user);
        var result=store.mutate(user,"study",obj().put("requestId",id()).put("projectId",pid),1,p->{
            var response=obj();
            Adjustments.scheduleReview(p,StudyEvents.day(p,"d1"),response,List.of("残差"));
            StudyEvents.interval(StudyEvents.day(p,"d2"),Instant.EPOCH,Instant.EPOCH.plusSeconds(40));
            return response;
        });
        var aid=required(result.get("adjustment"),"adjustmentId");
        var ex=assertThrows(BusinessException.class,()->adjustments.undo(user,aid,
                obj().put("projectId",pid).put("expectedVersion",2).put("requestId",id())));
        assertEquals(409,ex.getCode());
        var saved=StudyEvents.day(store.read(user,pid,false),"d2");
        assertEquals(40,saved.path("secondsDone").asInt());
        assertTrue(saved.has("shortReview"));
        var project=store.read(user,pid,false);
        var rep=records.report(user,project,"day","d2",null);
        assertEquals(0,rep.path("minutesDone").asInt());
        assertEquals(40,rep.path("secondsDone").asInt());
        var todayView=controller.todayFor(user,Clock.fixed(Instant.parse("2027-01-02T04:00:00Z"),ZoneOffset.UTC));
        assertEquals(0,todayView.path("totalMinutesDone").asInt());
        assertEquals(40,todayView.path("totalSecondsDone").asInt());
        assertEquals(40,todayView.at("/projects/0/todaySecondsDone").asInt());
    }
    @Test void undoShortReviewKeepsBudgetAndDoesNotReapply() {
        String user=id(),pid=initial(user);
        var result=store.mutate(user,"study",obj().put("requestId",id()).put("projectId",pid),1,p->{
            var response=obj();
            Adjustments.scheduleReview(p,StudyEvents.day(p,"d1"),response,List.of("估计误差","残差"));
            return response;
        });
        var delta=result.get("adjustment");
        assertEquals(3,delta.at("/new/minutes").asInt());
        adjustments.undo(user,required(delta,"adjustmentId"),obj().put("projectId",pid).put("expectedVersion",2).put("requestId",id()));
        var p=store.read(user,pid,false);
        Adjustments.scheduleReview(p,StudyEvents.day(p,"d1"),obj(),List.of("残差"));
        assertFalse(StudyEvents.day(p,"d2").has("shortReview"));
        assertEquals("UNDONE",StudyEvents.day(p,"d1").at("/reviewOutcome/state").asText());
        assertEquals(3,StudyEvents.day(p,"d1").at("/reviewOutcome/undoneVersion").asInt());
        Adjustments.scheduleReview(p,StudyEvents.day(p,"d3"),obj(),List.of("错题"));
        assertEquals("NOT_APPLIED",StudyEvents.day(p,"d3").at("/reviewOutcome/state").asText());
        assertEquals(60,StudyEvents.day(p,"d2").get("minutes").asInt());
    }
}
