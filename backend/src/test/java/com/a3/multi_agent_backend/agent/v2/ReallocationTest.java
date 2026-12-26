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

class ReallocationTest {
    @Autowired Adjustments adjustments;
    @Autowired ProjectStore store;
    final String user=id(),first=id();
    final List<String> ids=List.of(first,id(),id(),id(),id());

    private ObjectNode rules(int days,int minutes) {
        var cal=obj().put("start","2027-01-01").put("durationDays",days);
        var rules=cal.putArray("rules");
        rules.addObject().put("minutes",minutes);
        rules.addObject().put("from","2027-01-01").put("to","2027-01-01").put("minutes",60);
        return cal;
    }

    private String seed() {
        var result=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","ACTIVE").put("planRev",1);
            p.set("calendar",CalendarCompiler.compile(rules(3,60)));
            var days=p.putObject("plan").putArray("days");
            var phases=p.putObject("path").put("minimumMinutes",160).put("estimateBasis","讲练").put("tradeoffNote","复习时间减少").putArray("phases");
            phases.addObject().put("phaseId","a");
            phases.addObject().put("phaseId","b");
            for(int n=0;n<5;n++) {
                var phase=(ObjectNode)phases.get(n<3?0:1);
                var node=phase.withArray("nodes").addObject().put("nodeId","n"+n);
                var deps=node.putArray("requires");
                if(n==3) deps.add("n1");
            }
            int pos=0;
            for(int i=1;i<=3;i++) {
                var d=days.addObject().put("dayId",id()).put("date","2027-01-0"+i).put("minutes",60)
                        .put("phaseId",i==3?"b":"a").put("reviewMinutes",3);
                d.putObject("assessment").put("status",i==1?"GRADED":"PENDING").put("scope",i==3?"final":i==2?"phase":"daily");
                var units=d.putArray("units");
                for(int j=0;j<(i==1?1:2);j++) units.addObject().put("unitId",ids.get(pos++)).put("title","练习"+pos)
                        .put("objective","完成"+pos).put("status",i==1?"COMPLETED":"NOT_STARTED");
                for(var u:units) ((ObjectNode)u).putArray("nodeIds").add("n"+ids.indexOf(u.get("unitId").asText()));
                if(i==1) d.put("noteId","preserved").put("status","COMPLETED");
            }
            store.db.update("insert into lesson_snapshot values(?,1,?,'[]',utc_timestamp(6))",first,"a".repeat(64));
            return obj();
        });
        return required(result,"projectId");
    }

    private ObjectNode preview(String pid,int version,int days,int minutes) {
        var input=obj().put("requestId",id()).put("expectedVersion",version).put("reason","新时间").put("redistribute",true);
        input.set("calendar",rules(days,minutes));
        return adjustments.propose(user,pid,input);
    }

    private ObjectNode confirm(String pid,ObjectNode delta) {
        var input=obj().put("projectId",pid).put("expectedVersion",delta.get("version").asLong()).put("requestId",id())
                .put("contentHash",required(delta,"contentHash"));
        String aid=required(delta,"adjustmentId");
        var result=adjustments.confirm(user,aid,input);
        assertEquals(result,adjustments.confirm(user,aid,input));
        return store.read(user,pid,false);
    }

    @Test void expandThenCompressWithoutLosingOrderOrHistory() {
        String pid=seed();
        var delta=preview(pid,1,5,30);
        assertEquals("REALLOCATE",required(delta,"kind"));
        assertEquals(5,delta.get("proposedDays").size());
        assertEquals(3,store.read(user,pid,false).at("/plan/days").size());
        var p=confirm(pid,delta);
        assertEquals(5,p.at("/path/totalStudyDays").asInt());
        assertEquals(3,p.at("/path/phases/0/daysCount").asInt());
        assertEquals("phase",p.at("/plan/days/2/assessment/scope").asText());
        assertEquals("final",p.at("/plan/days/4/assessment/scope").asText());
        var compact=preview(pid,3,3,40);
        assertEquals(-40,compact.get("minuteDifference").asInt());
        assertEquals(20,compact.get("deficitMinutes").asInt());
        p=confirm(pid,compact);
        assertEquals(140,p.at("/plan/totalMinutes").asInt());
        assertEquals("preserved",p.at("/plan/days/0/noteId").asText());
        var actual=new ArrayList<String>();
        for(var d:p.at("/plan/days")) {
            int total=d.path("reviewMinutes").asInt()+d.at("/assessment/minutes").asInt();
            for(var u:d.get("units")) {
                actual.add(required(u,"unitId"));
                total+=u.path("minutes").asInt();
            }
            if(d.get("dayIndex")!=null) assertEquals(d.get("minutes").asInt(),total);
        }
        assertEquals(ids,actual);
        assertEquals(3,store.db.queryForObject("select count(*) from lesson_snapshot where unit_id=?",Integer.class,first));
        assertEquals(5,store.db.queryForObject("select count(*) from study_unit where project_id=? and rev=5",Integer.class,pid));
        assertEquals(4,store.db.queryForObject("select count(*) from generation_outbox where project_id=? and input_rev=5",Integer.class,pid));
    }

    @Test void deletionRequiresConfirmationAndCannotBreakPrerequisites() {
        String pid=seed();
        var request=obj().put("requestId",id()).put("expectedVersion",1).put("reason","调整范围").put("redistribute",true);
        request.set("calendar",rules(3,60));
        for(int i:List.of(0,1)) {
            request.putArray("removeUnitIds").add(ids.get(i));
            var failure=assertThrows(BusinessException.class,()->adjustments.propose(user,pid,request));
            assertEquals(i==0?409:422,failure.getCode());
            if(i==1) assertEquals("n3",failure.getData().get("dependentNodeId"));
        }
        request.putArray("removeUnitIds").add(ids.get(2));
        var delta=adjustments.propose(user,pid,request);
        assertEquals("n2",delta.at("/removedNodeIds/0").asText());
        assertEquals(2,store.read(user,pid,false).at("/plan/days/1/units").size());
        var p=confirm(pid,delta);
        assertEquals(2,p.at("/path/phases/0/nodes").size());
        assertEquals(1,p.at("/plan/days/1/units").size());
        assertEquals(ids.get(2),p.at("/lastAdjustment/removedUnits/0/unitId").asText());
        assertEquals(180,p.at("/plan/totalMinutes").asInt());
        assertEquals("preserved",p.at("/plan/days/0/noteId").asText());
    }

    @Test void rejectImpossibleChangesBeforeMutation() {
        String pid=seed();
        assertThrows(BusinessException.class,()->preview(pid,1,2,120));
        assertThrows(BusinessException.class,()->preview(pid,1,3,8));
        assertThrows(BusinessException.class,()->preview(pid,1,6,30));
        assertEquals(1,store.read(user,pid,false).get("version").asInt());
    }
}
