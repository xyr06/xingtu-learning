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

class PathBudgetTest {
    @Test void swappedTargetTitlesDoNotBindToWrongNodes() {
        var input=obj();
        input.putArray("targetNodes").addObject().put("title","散点");
        ((ArrayNode)input.get("targetNodes")).addObject().put("title","预测");
        var day=obj().put("title","线性回归").put("objective","方向");
        var units=day.putArray("units");
        for(String title:List.of("散点","预测")) units.addObject().put("targetTitle",title).put("title",title)
                .put("objective","可执行").put("criterion","验算").put("practiceType","案例").putArray("activities").add("实作");
        assertNull(CurriculumDesigner.dayIssue(day,input,2));
        ((ObjectNode)units.get(0)).put("targetTitle","预测");
        assertNotNull(CurriculumDesigner.dayIssue(day,input,2));
    }

    @Autowired ProjectStore store;
    @Autowired ProjectWorkflow workflow;
    @Test void rebalanceWithoutCommittingScope() {
        var user=id();
        var input=obj().put("start","2027-01-04").put("durationDays",10);
        input.putArray("rules").addObject().put("minutes",120);
        var calendar=CalendarCompiler.compile(input);
        var path=obj().put("minimumMinutes",2400).put("estimateBasis","完整任务需二十次独立训练，每次两小时")
                .put("tradeoffNote","保留四章前置知识，压缩选做任务会减少迁移训练");
        var phases=path.putArray("phases");
        for(int i=1;i<=4;i++) {
            var phase=phases.addObject().put("title","第"+i+"章").put("goal","计算")
                    .put("reason","先修").put("strategy","讲练").put("acceptance","独立完成").put("daysCount",i<=2?2:3);
            phase.putArray("nodes").addObject().put("nodeId","n"+i).put("title","操作"+i).put("goal","完成").putArray("requires");
        }
        var r=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.set("calendar",calendar);
            ProjectWorkflow.publish(p,"path",CurriculumDesigner.validatePath(path,calendar));
            return obj();
        });
        var pending=r.get("pending");
        assertEquals(1200,pending.get("deficitMinutes").asInt());
        assertEquals(10,pending.at("/budgetOptions/2/estimatedStudyDays").asInt());
        var request=obj().put("requestId",id()).put("expectedVersion",1).put("pathNodeId","n4");
        request.putObject("patch").put("daysCount",4).put("balancePhaseId",pending.at("/phases/2/phaseId").asText())
                .put("reason","第三章熟悉，第四章多练一天");
        var pid=required(r,"projectId");
        var update=workflow.patch(user,pid,required(pending,"draftId"),request);
        assertEquals(2,update.path("affectedPhases").size());
        assertEquals(480,update.at("/phases/3/minutes").asInt());
        assertEquals(240,update.at("/phases/2/minutes").asInt());
        assertEquals(pending.at("/phases/3/phaseId"),update.at("/phases/3/phaseId"));
        assertEquals(pending.at("/phases/0"),update.at("/phases/0"));
        assertFalse(store.read(user,pid,false).has("path"));
        assertThrows(BusinessException.class,()->workflow.confirm(user,((ObjectNode)pending).put("requestId",id())));
    }
}
