package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import com.fasterxml.jackson.databind.node.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;
import static org.junit.jupiter.api.Assertions.*;

import java.net.http.*;
import static org.mockito.Mockito.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.*;
import org.springframework.boot.test.web.server.LocalServerPort;
import com.a3.multi_agent_backend.utils.JwtUtil;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties={"server.address=127.0.0.1","agent.runtime.worker-enabled=false"})
@ActiveProfiles("demo")
@EnabledIfEnvironmentVariable(named="XINGTU_R3_LIVE",matches="isolated")
class ReviewHttpTest {
    @Autowired ProjectStore store;
    @MockitoBean AgentModelClients models;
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
    @Test void review() throws Exception {
        assertEquals("xingtu_be14",store.db.queryForObject("select database()",String.class));
        String mode=System.getenv("XINGTU_REVIEW_UI");
        if(mode==null) { run(false,false);run(true,false); }
        else if(mode.equals("review")) { run(false,true);run(true,true); }
        else run(mode.equals("exhaust"),true);
    }
    void run(boolean exhaust,boolean hold) throws Exception {
        token=null;
        String mobile="139"+ThreadLocalRandom.current().nextInt(10000000,99999999);
        String secret="Xt7"+id().substring(0,9);
        var login=obj().put("mobile",mobile).put("password",secret);
        call("/user/register",login.deepCopy().put("confirmPassword",secret));
        var account=call("/user/login",login);
        token=account.path("token").asText();
        String user=required(account,"userId"),iid=id(),did=id(),qid=id();
        String prefix=id();
        String pid=required(store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","ACTIVE").put("title","隔离复核").put("planRev",1);
            var day=p.putObject("plan").putArray("days").addObject().put("dayId",did)
                    .put("date",java.time.LocalDate.now().toString()).put("title","复核").put("status","IN_PROGRESS").put("minutesPlanned",45);
            day.putObject("assessment").put("status","IN_PROGRESS").put("practiceId",iid);
            var units=day.putArray("units");
            for(int i=0;i<2;i++) units.addObject().put("title","单元"+i).put("unitId",prefix+i).put("minutes",18).put("status","COMPLETED");
            return obj();
        }),"projectId");
        int order=0;
        for(var unit:store.read(user,pid,false).at("/plan/days/0/units"))
            store.db.update("insert into study_unit values(?,?,?,?,?,?)",required(unit,"unitId"),pid,did,1,++order,unit.toString());
        var paper=obj().put("practiceId",iid).put("scope","daily").put("dayId",did).put("projectId",pid);
        var questions=paper.putArray("questions");
        questions.addObject().put("questionId",qid).put("nodeId","n0").put("unitId",prefix+"0")
                .put("questionType","fill").put("prompt","残差的英文是什么？");
        questions.addObject().put("questionId",id()).put("nodeId","n1").put("unitId",prefix+"1")
                .put("questionType","short").put("prompt","写出6+4的等式");
        var keys=obj().arrayNode();
        keys.addObject().put("explanation","英文术语").putArray("expectedAnswer").add("residual");
        keys.add(RubricTest.key(5));
        store.db.update("insert into practice_instance values(?,?,?,?,?,?,?,?,?)",iid,pid,user,null,id(),hash(paper),
                paper.toString(),keys.toString(),obj().put("state","IN_PROGRESS").put("revision",1).put("hints",0).toString());
        var accept=obj().put("disposition","ACCEPT").put("cause","GRADING").put("feedback","仅大小写不同");
        var stub=when(models.json(eq(AgentModelClients.Role.STAR),anyString(),anyString(),anyList()));
        if(exhaust) stub.thenReturn(obj().put("uncertain",true));
        else stub.thenReturn(obj().put("score",5),RubricTest.mark(5,5),RubricTest.approved(),accept,accept);
        var req=obj().put("requestId",id());
        req.putArray("answers").addArray().add("Residual");
        req.withArray("answers").add("6+4=10");
        var trace=obj().put("projectId",pid).put("practiceId",iid).put("dayId",did);
        String root="/v2/practices/"+iid, report="/v2/projects/"+pid+"/report?scope=day&dayId="+did;
        // A second, unrelated exam in the same project/day must not win by creation order.
        var other=paper.deepCopy().put("practiceId",id()).put("createdVersion",9999);
        store.db.update("insert into practice_instance values(?,?,?,?,?,?,?,?,?)",required(other,"practiceId"),pid,user,null,id(),hash(other),
                other.toString(),keys.toString(),obj().put("state","SKIPPED").put("revision",99).toString());
        trace.set("unsubmitted",call(report,null).at("/days/0/assessment"));
        assertEquals("NOT_SUBMITTED",trace.at("/unsubmitted/gradingStatus").asText());
        trace.set("submit",call(root+"/submit",req));
        var day=call("/v2/days/"+did,null);
        assertEquals(iid,day.at("/assessment/practiceId").asText());
        trace.set("day",day);
        trace.set("pendingReport",call(report,null).at("/days/0/assessment"));
        assertEquals(day.get("assessment"),trace.get("pendingReport"));
        assertEquals("REVIEW_PENDING",trace.at("/pendingReport/gradingStatus").asText());
        assertTrue(trace.at("/pendingReport/canRetry").asBoolean());
        assertEquals(2,trace.at("/pendingReport/practiceRevision").asInt());
        trace.set("pending",call(root,null));
        assertEquals("REVIEW_PENDING",trace.at("/pending/gradingStatus").asText());
        assertTrue(call(report,null).path("evidence").isEmpty());
        var home=call("/v2/today",null);
        boolean matched=false;
        for(var card:home.path("projects")) if(pid.equals(card.path("projectId").asText())) {
            assertEquals(trace.get("pendingReport"),card.get("assessment"));
            matched=true;
        }
        assertTrue(matched);
        if(hold) {
            var file=java.nio.file.Path.of("target/r6-h5-local.json");
            try {
                java.nio.file.Files.writeString(file,login.put("port",port).set("fixture",trace).toString());
                for(int i=0;i<900&&java.nio.file.Files.exists(file);i++) Thread.sleep(1000);
            } finally { java.nio.file.Files.deleteIfExists(file); }
            return;
        }
        for(int rev=2;rev<=(exhaust?3:2);rev++)
            trace.set("retry"+rev,call(root+"/submit",obj().put("requestId",id()).put("practiceRevision",rev)));
        if(!exhaust) {
            assertEquals(50,call(root,null).at("/result/score").asInt());
            trace.set("gradedReport",call(report,null).at("/days/0/assessment"));
            assertEquals("GRADED",trace.at("/gradedReport/gradingStatus").asText());
            assertEquals(3,trace.at("/gradedReport/practiceRevision").asInt());
            trace.set("appeal",call(root+"/appeal",obj().put("requestId",id()).put("practiceRevision",3)
                    .put("questionId",qid).put("reason","大小写不改变含义")));
        }
        trace.set("read",call(root,null));
        trace.set("report",call(report,null));
        assertEquals(4,trace.at("/report/days/0/assessment/practiceRevision").asInt());
        assertEquals(exhaust?"REVIEW_PENDING":"GRADED",trace.at("/report/days/0/assessment/gradingStatus").asText());
        assertFalse(trace.at("/report/days/0/assessment/canRetry").asBoolean(true));
        if(exhaust) assertEquals(3,trace.at("/report/days/0/assessment/reviewAttempts").asInt());
        trace.put("events",store.db.queryForObject("select count(*) from attempt_event where instance_id=?",Integer.class,iid));
        java.nio.file.Files.writeString(java.nio.file.Path.of("target/r6-review-"+exhaust+".json"),trace.toString());
        assertEquals(3,trace.path("events").asInt());
        assertEquals(exhaust?0:2,trace.at("/report/evidence").size());
        if(exhaust) assertEquals("false",trace.at("/read/canRetry").asText());
        else assertEquals(100,trace.at("/read/result/score").asInt());
    }
}
