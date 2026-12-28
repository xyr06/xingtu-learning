package com.a3.multi_agent_backend.agent.v2;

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
import java.util.concurrent.*;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties={"app.upload-dir=target/r7-input","agent.v2.ocrV2=true","server.address=127.0.0.1","agent.runtime.worker-enabled=false"})
@ActiveProfiles("demo")
@EnabledIfEnvironmentVariable(named="XINGTU_R3_LIVE",matches="isolated")
class BrowserFixtureTest {
    @Autowired ProjectStore store;
    @LocalServerPort int port;
    final HttpClient http=HttpClient.newHttpClient();
    String token;
    ObjectNode call(String path,ObjectNode body) throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path))
                .header("Content-Type","application/json").header("X-Xingtu-Version","2");
        if(token!=null) request.header("Token",token);
        if(body!=null) request.POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        var response=http.send(request.build(),HttpResponse.BodyHandlers.ofString());
        var result=store.parse(response.body());
        assertEquals(200,result.path("code").asInt(),path+" "+result.path("message").asText());
        return (ObjectNode)result.get("data");
    }
    @Autowired LessonQueue queue;
    @Autowired ProjectController controller;
    @Test void serve() throws Exception {
        assertEquals("xingtu_be14",store.db.queryForObject("select database()",String.class));
        boolean recovery="1".equals(System.getenv("XINGTU_R8_RECOVER"));
        String mobile="139"+ThreadLocalRandom.current().nextInt(10000000,99999999);
        String secret="Xt7"+id().substring(0,9);
        var login=obj().put("mobile",mobile).put("password",secret);
        call("/user/register",login.deepCopy().put("confirmPassword",secret));
        var account=call("/user/login",login);
        token=account.path("token").asText();
        assertFalse(token.isBlank());
        String user=required(account,"userId"),did=id();
        var pages=obj().arrayNode();
        var materials=obj().arrayNode();
        for(int j=0;j<2;j++) {
            String text=j==0?SourceCheckTest.LAKE:SourceCheckTest.HILL;
            String source="MAT"+id().substring(0,20).toUpperCase(java.util.Locale.ROOT);
            var bytes=text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            String rev=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
            var directory=java.nio.file.Files.createDirectories(java.nio.file.Path.of("target/r7-input/star-materials",user));
            java.nio.file.Files.write(directory.resolve(source+".txt"),bytes);
            String name=j==0?"lake.txt":"hill.txt";
            store.db.update("insert into agent_material(id,user_id,file_name,file_ext,byte_size,checksum,title,status) values(?,?,?,'txt',?,?,?,'READY')",source,user,name,bytes.length,rev,name);
            var page=obj();
            page.putArray("regions").addObject().put("region",1).put("text",text);
            store.db.update("insert into material_page values(?,?,1,'OCR','READY',?)",source,rev,page.toString());
            materials.addObject().put("sourceId",source).put("fileRev",rev).put("priority",1);
            var block=pages.addObject().put("id",id()).put("origin","original").put("type","case");
            block.putArray("evidenceIds").add(source+"-"+rev+"-1-1");
            block.putObject("body").put("text",text).put("regionHash",hash(TextNode.valueOf(text)))
                .put("materialId",source).put("fileRev",rev).put("sourcePage",1).put("region",1);
        }
        var ids=java.util.List.of(id(),id());
        String pid=required(store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","ACTIVE").put("title","计量经济学").put("planRev",1);
            p.set("materials",materials);
            for(var m:materials) store.db.update("insert into project_material values(?,?,?,?)",required(p,"projectId"),required(m,"sourceId"),required(m,"fileRev"),m.toString());
            var day=p.putObject("plan").putArray("days").addObject().put("dayId",did).put("minutesPlanned",45)
                    .put("date",java.time.LocalDate.now().toString()).put("title","残差与平方和").put("status","IN_PROGRESS").put("reviewMinutes",2);
            day.putObject("assessment").put("status","PENDING").put("minutes",7);
            var units=day.putArray("units");
            for(int i=0;i<2;i++) {
                String uid=ids.get(i);
                var unit=units.addObject().put("title",i==0?"残差方向":"平方和迁移").put("unitId",uid).put("minutes",18).put("status","NOT_STARTED");
                if(recovery) {
                    unit.put("objective",i==0?"判断残差方向":"计算残差平方和，说明为何不能先加后平方")
                            .put("criterion",i==0?"判断方向":"独立计算两条残差的平方和，并解释正负抵消")
                            .putArray("nodeIds").add(id());
                    if(i==0) {
                        unit.put("status","COMPLETED").put("minutesDone",18);
                        day.put("completedUnits",1).put("minutesDone",18);
                    }
                }
                store.db.update("insert into study_unit values(?,?,?,?,?,?)",uid,required(p,"projectId"),did,1,i+1,unit.toString());
                if(recovery&&i==1) continue;
                var lesson=unit.deepCopy();
                var blocks=lesson.putArray("blocks");
                if(i==0) blocks.addAll(pages);
                else UnitAuthor.block(blocks,unit,"case").put("text","甲组实际和预测分别为(21,25)、(20,16)，乙组为(15,15)、(19,19)。对比平方和与先相加再平方。");
                store.db.update("insert into lesson_snapshot values(?,?,?,?,utc_timestamp(6))",uid,1,hash(lesson),lesson.toString());
            }
            return obj();
        }),"projectId");
        if(recovery) {
            recover(login.put("firstUnitId",ids.get(0)),user,pid,did,ids.get(1));
            return;
        }
        var file=java.nio.file.Path.of("target/r7-local.json");
        try {
            java.nio.file.Files.writeString(file,login.put("port",port).put("projectId",pid).put("dayId",did).put("unitId",ids.get(0)).toString());
            for(int i=0;i<600&&java.nio.file.Files.exists(file);i++) Thread.sleep(1000);
        } finally { java.nio.file.Files.deleteIfExists(file); }
        var result=obj();
        result.set("sourceBlocks",pages);
        result.set("day",store.read(user,pid,false).at("/plan/days/0"));
        result.set("turns",store.json.valueToTree(store.db.queryForList("select request_id,session_id,rev,turn_json from project_turn where project_id=? order by rev",pid)));
        result.set("events",store.json.valueToTree(store.db.queryForList("select payload from study_event where project_id=? order by occurred_at",pid)));
        java.nio.file.Files.writeString(java.nio.file.Path.of("target/r7-browser.json"),result.toString());
    }
    private void recover(ObjectNode login,String user,String pid,String did,String uid) throws Exception {
        String path="/v2/units/"+uid;
        var request=obj().put("requestId",id()).put("projectId",pid).put("unitRev",1);
        String job=required(call(path+"/prepare",request),"jobId");
        store.db.update("update generation_outbox set state='FAILED',attempts=3 where id=? and state='PENDING'",job);
        var trace=obj().put("jobId",job);
        var failed=call(path+"/prepare",request);
        trace.set("before",failed);
        assertEquals(job,required(failed,"jobId"));
        assertTrue(failed.path("canRetry").asBoolean());
        assertTrue(call(path,null).path("blocks").isEmpty());
        var marker=java.nio.file.Path.of("target/r8-local.json");
        try {
            java.nio.file.Files.writeString(marker,login.put("port",port).put("projectId",pid).put("dayId",did)
                    .put("unitId",uid).put("jobId",job).toString());
            for(int i=0;i<600&&java.nio.file.Files.exists(marker);i++) {
                if("PENDING".equals(controller.snapshot(user,job).path("state").asText())) queue.consume(pid);
                Thread.sleep(1000);
            }
        } finally {java.nio.file.Files.deleteIfExists(marker);}
        var after=call("/v2/jobs/"+job,null);
        trace.set("after",after);
        trace.set("day",call("/v2/days/"+did,null));
        trace.set("unit",call(path,null));
        trace.set("diagnostics",store.parse(store.db.queryForObject("select payload from generation_outbox where id=?",String.class,job)).path("diagnostics"));
        trace.put("snapshots",store.db.queryForObject("select count(*) from lesson_snapshot where unit_id=?",Integer.class,uid));
        trace.put("completions",store.db.queryForObject("select count(*) from study_event where project_id=? and payload->>'$.kind'='COMPLETE_UNIT'",Integer.class,pid));
        trace.set("turns",store.json.valueToTree(store.db.queryForList("select request_id,session_id,rev,turn_json from project_turn where project_id=?",pid)));
        java.nio.file.Files.writeString(java.nio.file.Path.of("target/r8-recovery.json"),trace.toString());
        assertEquals(1,after.path("manualRetries").asInt());
        assertEquals("READY",after.path("state").asText());
        assertEquals(1,trace.path("snapshots").asInt());
        assertEquals(18,trace.at("/day/units/0/minutesDone").asInt());
        assertEquals(2,trace.at("/day/units").size());
        assertEquals(1,trace.path("completions").asInt());
        assertEquals(1,trace.path("turns").size());
        assertFalse(trace.at("/unit/blocks").isEmpty());
        for(var unit:trace.at("/day/units")) assertEquals("COMPLETED",unit.path("status").asText());
    }
}
