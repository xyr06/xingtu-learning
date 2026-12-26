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
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="XINGTU_WORKER_TEST",matches="true")
class WorkerExitTest {
    @Autowired ProjectStore store;

    private static LessonQueue worker(ProjectStore store,boolean stop,java.util.concurrent.atomic.AtomicInteger count) {
        var client=new com.a3.multi_agent_backend.agent.AgentModelClients(store.json,"","","","auto","","","","auto") {
            @Override public JsonNode json(Role role,String system,String user,List<String> images) {
                int day=store.parse(user).get("phaseDay").asInt();
                // This branch is reachable only inside our disposable test JVM.
                if(stop&&day==2&&"child".equals(System.getenv("XINGTU_WORKER_TEST"))) Runtime.getRuntime().halt(73);
                count.incrementAndGet();
                var result=obj().put("title","学习日 "+day).put("objective","达标");
                result.putArray("units").addObject().put("title","验算").put("objective","计算").put("criterion","独立算对")
                        .put("practiceType","数值").putArray("activities").add("逐行手算");
                return result;
            }
        };
        var designer=new CurriculumDesigner(client);
        designer.evidence=new EvidenceIndex(store);
        return new LessonQueue(store,designer,null);
    }

    public static void main(String[] args) {
        if(!"child".equals(System.getenv("XINGTU_WORKER_TEST"))||args.length!=1||!args[0].matches("[a-f0-9]{32}"))
            throw new IllegalStateException("invalid test worker");
        var url=System.getenv("DEMO_DB_URL");
        if(!url.startsWith("jdbc:mysql://127.0.0.1:29386/xingtu_be14?")) throw new IllegalStateException("isolated test only");
        var source=new org.springframework.jdbc.datasource.DriverManagerDataSource(url,
                System.getenv("DEMO_DB_USERNAME"),System.getenv("DEMO_DB_PASSWORD"));
        var store=new ProjectStore(new JdbcTemplate(source),new ObjectMapper(),new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(source)));
        store.environment=new org.springframework.core.env.StandardEnvironment();
        worker(store,true,new java.util.concurrent.atomic.AtomicInteger()).consume(args[0]);
    }

    @Test void crashAfterDayOne() throws Exception {
        var user=id();
        var start=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","PLANNING");
            p.putObject("calendar").put("days",3).put("minutes",180);
            var phase=p.putObject("path").putArray("phases").addObject().put("phaseId","a").put("title","阶段");
            phase.putArray("nodes").addObject().put("nodeId","n1");
            var dates=phase.putArray("days");
            for(int i=0;i<3;i++) dates.addObject().put("date",LocalDate.of(2027,1,1).plusDays(i).toString()).put("minutes",60);
            return obj().put("job",store.enqueue(p,"plan",obj(),10));
        });
        String pid=required(start,"projectId"),job=required(start,"job");
        var cp=System.getProperty("surefire.test.class.path",System.getProperty("java.class.path"));
        var args=java.nio.file.Files.createTempFile(java.nio.file.Path.of("target"),"worker-test-",".args");
        java.nio.file.Files.writeString(args,"-cp \""+cp.replace('\\','/')+"\"\n"+WorkerExitTest.class.getName()+"\n"+pid);
        var builder=new ProcessBuilder(java.nio.file.Path.of(System.getProperty("java.home"),"bin","java").toString(),"@"+args);
        builder.environment().keySet().removeIf(k->!Set.of("SYSTEMROOT","TMP","TEMP","DEMO_DB_URL","DEMO_DB_USERNAME","DEMO_DB_PASSWORD")
                .contains(k.toUpperCase(Locale.ROOT)));
        builder.environment().put("XINGTU_WORKER_TEST","child");
        var child=builder.redirectErrorStream(true).start();
        try {
            assertTrue(child.waitFor(40,java.util.concurrent.TimeUnit.SECONDS));
            if(child.exitValue()!=73) {
                StringBuilder trace=new StringBuilder();
                try(var lines=child.inputReader()) {
                    lines.lines().filter(line->line.strip().startsWith("at com.a3.")||line.startsWith("Caused by: "))
                            .limit(8).forEach(line->trace.append(line.startsWith("Caused by: ")?line.split(":",3)[1]:line).append('\n'));
                }
                assertEquals(73,child.exitValue(),trace.toString());
            }
        } finally {
            if(child.isAlive()) child.destroyForcibly();
            java.nio.file.Files.deleteIfExists(args);
        }
        String first=store.db.queryForObject("select payload->>'$.days[0].dayId' from generation_outbox where id=? and state='RUNNING'",String.class,job);
        assertNotNull(first);
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        var next=worker(store,false,calls);
        next.consume(pid);
        assertEquals(0,calls.get());
        store.db.update("update generation_outbox set lease_until=utc_timestamp(6)-interval 1 second where id=?",job);
        next.consume(pid);
        assertEquals(2,calls.get());
        var project=store.read(user,pid,false);
        assertEquals("PLAN_REVIEW",project.path("status").asText());
        assertEquals(first,project.at("/pending/days/0/dayId").asText());
        assertEquals(3,project.at("/pending/days").size());
        assertEquals(2,store.db.queryForObject("select attempts from generation_outbox where id=?",Integer.class,job));
    }
}
