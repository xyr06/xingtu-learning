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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.concurrent.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"app.env-imports=optional:file:./.env.m4-unused[.properties]", "agent.runtime.worker-enabled=false"})
@ActiveProfiles("demo")
class ProjectLifecycleTest {
    @Autowired ProjectLifecycle lifecycle;
    @Autowired ProjectStore store;
    @Autowired LessonQueue queue;

    ObjectNode request(String action,long version) {
        return obj().put("action",action).put("expectedVersion",version).put("requestId",id());
    }

    @Test void renameArchiveAndRestoreKeepCourseAndQueue() {
        String user=id();
        var created=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("title","统计学").put("status","DESIGNING");
            return obj().put("job",store.enqueue(p,"path",obj(),10));
        });
        String pid=required(created,"projectId");
        var rename=request("RENAME",1).put("title","周三的复习");
        assertThrows(BusinessException.class,()->lifecycle.change(id(),pid,rename));
        var renamed=lifecycle.change(user,pid,rename);
        assertEquals(renamed,lifecycle.change(user,pid,rename));
        var p=store.read(user,pid,false);
        assertEquals("统计学",required(p,"title"));
        assertEquals("周三的复习",required(ProjectController.view(p),"title"));
        assertThrows(BusinessException.class,()->lifecycle.change(user,pid,request("ARCHIVE",1)));
        lifecycle.change(user,pid,request("ARCHIVE",2));
        queue.consume(pid);
        assertEquals(0,store.db.queryForObject("select attempts from generation_outbox where id=?",Integer.class,required(created,"job")));
        assertThrows(BusinessException.class,()->store.mutate(user,"chat",request("x",3).put("projectId",pid),3,x->obj()));
        assertEquals("DESIGNING",lifecycle.change(user,pid,request("RESTORE",3)).get("status").asText());
    }

    @Test void ongoingExamPreventsArchivalAndCompletion() {
        String user=id();
        String pid=required(store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","ACTIVE");
            p.putObject("plan").putArray("days").addObject().put("status","COMPLETED")
                    .putObject("assessment").put("status","IN_PROGRESS");
            return obj();
        }),"projectId");
        for(String action:List.of("COMPLETE","ARCHIVE")) assertEquals(409,
                assertThrows(BusinessException.class,()->lifecycle.change(user,pid,request(action,1))).getCode());
        store.mutate(user,"study",request("skip",1).put("projectId",pid),1,p->{
            ((ObjectNode)p.at("/plan/days/0/assessment")).put("status","SKIPPED");
            return obj();
        });
        assertEquals("COMPLETED",lifecycle.change(user,pid,request("COMPLETE",2)).get("status").asText());
        assertEquals("ACTIVE",lifecycle.change(user,pid,request("REOPEN",3)).get("status").asText());
        assertEquals("SKIPPED",store.read(user,pid,false).at("/plan/days/0/assessment/status").asText());
    }
}
