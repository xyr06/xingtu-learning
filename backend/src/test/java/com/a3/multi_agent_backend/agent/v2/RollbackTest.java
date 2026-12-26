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
class RollbackTest {
    @Autowired ProjectStore store;
    @Autowired LessonQueue queue;
    @Autowired ProjectWorkflow workflow;
    @Autowired PracticeSession practices;
    @Autowired org.springframework.core.env.ConfigurableEnvironment environment;

    @Test void freezeFlagsStopWritesAndResume() {
        var overrides=new HashMap<String,Object>();
        var props=environment.getPropertySources();
        String name="rollback-"+id();
        props.addFirst(new org.springframework.core.env.MapPropertySource(name,overrides));
        try {
            String user=id();
            overrides.put("agent.v2.practiceV2",false);
            var request=obj().put("requestId",id());
            var created=store.mutate(user,"chat",request,0,p->{
                p.put("status","DESIGNING");
                p.putArray("facts").addObject().put("factId","subject").put("typedValue","历史");
                return obj().put("jobId",store.enqueue(p,"path",obj(),1));
            });
            String pid=required(created,"projectId"),job=required(created,"jobId");
            var before=store.read(user,pid,false);
            overrides.put("agent.v2.practiceV2",true);
            assertFalse(store.read(user,pid,false).at("/features/practiceV2").asBoolean());
            var disabled=assertThrows(BusinessException.class,()->practices.create(user,obj().put("requestId",id()).put("projectId",pid)));
            assertEquals("practiceV2",disabled.getData().get("feature"));
            var other=store.mutate(user,"chat",obj().put("requestId",id()),0,p->obj());
            assertTrue(store.read(user,required(other,"projectId"),false).at("/features/practiceV2").asBoolean());
            overrides.put("agent.v2.read-only",true);
            assertEquals(created,workflow.chat(user,request));
            assertEquals(503,assertThrows(BusinessException.class,()->workflow.chat(user,
                    obj().put("requestId",id()).put("content","继续学习").put("projectId",pid))).getCode());
            var update=obj().put("requestId",id()).put("projectId",pid);
            assertThrows(BusinessException.class,()->store.mutate(user,"study",update,1,p->obj()));
            queue.consume(pid);
            assertEquals("PENDING",store.db.queryForObject("select state from generation_outbox where id=?",String.class,job));
            assertEquals(0,store.db.queryForObject("select attempts from generation_outbox where id=?",Integer.class,job));
            assertEquals(before,store.read(user,pid,false));
            overrides.put("agent.v2.read-only",false);
            var resumed=store.mutate(user,"study",update,1,p->obj());
            assertEquals(2,resumed.get("revision").asLong());
            assertEquals("历史",store.read(user,pid,false).at("/facts/0/typedValue").asText());
        } finally {props.remove(name);}
    }
}
