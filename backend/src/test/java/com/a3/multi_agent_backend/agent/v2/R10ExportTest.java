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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import java.net.URI;
import java.util.concurrent.*;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties={"server.address=127.0.0.1","agent.runtime.worker-enabled=false"})
@ActiveProfiles("demo")
@EnabledIfEnvironmentVariable(named="XINGTU_R3_LIVE",matches="isolated")
class R10ExportTest {
    @Autowired ProjectStore store;
    @MockitoSpyBean ProjectController handler;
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
    private final ObjectNode trace=obj();
    private String login() throws Exception {
        token=null;
        var login=obj().put("mobile","139"+ThreadLocalRandom.current().nextInt(10000000,99999999)).put("password","Xt7"+id().substring(0,9));
        call("/user/register",login.deepCopy().put("confirmPassword",login.path("password").asText()));
        var account=call("/user/login",login);
        token=account.path("token").asText();
        return required(account,"userId");
    }
    private static final String API="/v2/mistakes/exports";
    private HttpRequest request(String path,ObjectNode input) {
        var builder=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path))
                .header("Token",token).header("Content-Type","application/json").header("X-Xingtu-Version","2");
        if(input!=null) builder.method(path.startsWith("/v2/notes/")?"PATCH":"POST",HttpRequest.BodyPublishers.ofString(input.toString()));
        return builder.build();
    }
    private HttpResponse<byte[]> send(String path,ObjectNode input) throws Exception {
        return http.send(request(path,input),HttpResponse.BodyHandlers.ofByteArray());
    }
    private String utf(HttpResponse<byte[]> r) {return new String(r.body(),java.nio.charset.StandardCharsets.UTF_8);}
    private String pdf(HttpResponse<byte[]> r) throws Exception {
        assertEquals("application/pdf",r.headers().firstValue("Content-Type").orElse(""));
        try(var doc=org.apache.pdfbox.Loader.loadPDF(r.body())) {
            return new org.apache.pdfbox.text.PDFTextStripper().getText(doc).replaceAll("\\s","").replaceAll("—[0-9]+—","");
        }
    }
    private void rejected(String name,ObjectNode input,int expected) throws Exception {
        var response=send(API,input);
        int code=store.parse(utf(response)).path("code").asInt();
        trace.putObject(name).put("http",response.statusCode()).put("code",code);
        assertEquals(expected,code);
    }
    @Test void roundTrip() throws Exception {
        assertEquals("xingtu_be14",store.db.queryForObject("select database()",String.class));
        try {
            String owner=login();
            String pid=required(store.mutate(owner,"chat",obj().put("requestId",id()),0,p->{
                p.put("title","导出测试").put("status","ACTIVE");return obj();
            }),"projectId");
            String explanation="实际数值为二十，预测数值为十五。二十减十五等于五，预测值较小，所以判断为低估。".repeat(10);
            var old=new StringBuilder("# 学习错题整理\n\n## 2026年12月27日（42 题）\n");
            var input=obj().put("format","md").put("date","2026-12-27").put("projectId",pid).put("archived",false);
            var ids=input.putArray("ids");
            for(int i=1;i<=100;i++) {
                String id="EX%03d".formatted(i);
                String question=id+" 先算实际值减预测值，再判断正负号。";
                String answer="正值意味着低估，负值意味着高估。";
                store.db.update("""
                    insert into mistake_record(mistake_id,user_id,record_date,knowledge_point,error_point,question,answer,analysis,images)
                    values(?,?,'2026-12-27','残差方向','检查方向',?,?,?,?)
                    """,id,owner,question,answer,explanation+"\n完整结尾"+i,"[\"private-reference\"]");
                store.db.update("insert into record_link(record_type,record_id,project_id,day_id,node_id,source_ref) values('mistake',?,?,'d','n','{}')",id,pid);
                if(i<=42) {
                    ids.add(id);
                    old.append("\n### "+i+". 残差方向\n- 记录时间：2026-12-27 10:00 · 已复盘 0 次\n- 题目："+question+
                            "\n- 答案："+answer+"\n- 解析："+explanation+"\n- 易错点：检查方向\n");
                }
            }
            assertEquals(21274,old.length());
            var note=obj().put("title","错题").put("recordDate","2026-12-27").put("content",old.substring(0,2900));
            String nid=required(call("/learning-records/notes",note),"id");
            String path="/v2/notes/"+nid;
            trace.put("column",store.db.queryForObject("select column_type from information_schema.columns where table_schema=database() and table_name='study_note' and column_name='content'",String.class));
            var preflight=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path))
                    .method("OPTIONS",HttpRequest.BodyPublishers.noBody()).header("Origin","http://127.0.0.1:19292")
                    .header("Access-Control-Request-Method","PATCH").header("Access-Control-Request-Headers","Token,Content-Type,X-Xingtu-Version").build();
            var cors=http.send(preflight,HttpResponse.BodyHandlers.ofString());
            trace.put("options",cors.statusCode()).put("cors",cors.body());
            assertEquals(200,cors.statusCode());
            doAnswer(i->{
                trace.put("exception",i.getArgument(0).getClass().getSimpleName());
                return i.callRealMethod();
            }).when(handler).failure(any());
            for(int size:new int[]{21274,15800,16000,16001}) {
                var patch=send(path,note.put("content",old.substring(0,size)));
                var status=store.parse(utf(patch));
                var cross=http.send(HttpRequest.newBuilder(request(path,note),(k,v)->true)
                        .header("Origin","http://127.0.0.1:19292").build(),HttpResponse.BodyHandlers.ofString());
                assertEquals(patch.statusCode(),cross.statusCode());
                var row=trace.putObject("patch"+size).put("http",patch.statusCode()).put("originHttp",cross.statusCode()).put("code",status.path("code").asInt())
                        .put("message",status.path("message").asText()).put("exception",trace.path("exception").asText());
                var content=store.db.queryForObject("select content from study_note where note_id=?",String.class,nid);
                String md=utf(send(path+"/exports?format=md",null));
                String pdf=pdf(send(path+"/exports?format=pdf",null));
                row.put("stored",content.length()).put("md",md.length()).put("pdfCompact",pdf.length())
                        .put("ids",pdf.split("EX[0-9]{3}",-1).length-1);
                assertEquals(size<=16000?200:422,status.path("code").asInt());
                assertEquals(size==21274?2900:Math.min(size,16000),content.length());
                assertTrue(md.endsWith(content));
                assertEquals(md.replaceAll("\\s",""),pdf);
                trace.remove("exception");
            }
            String other=required(store.mutate(owner,"chat",obj().put("requestId",id()),0,p->{
                p.put("title","另一项目").put("status","ACTIVE");return obj();
            }),"projectId");
            rejected("project",input.deepCopy().put("projectId",other),409);
            rejected("empty",obj().put("format","md").set("ids",obj().arrayNode()),422);
            var duplicate=input.deepCopy();
            duplicate.withArray("ids").add("EX001");
            rejected("duplicate",duplicate,422);
            rejected("date",input.deepCopy().put("date","2026-12-26"),409);
            rejected("archive",input.deepCopy().put("archived",true),409);
            var exposed=http.send(HttpRequest.newBuilder(request(API,input),(k,v)->true)
                    .header("Origin","http://127.0.0.1:19292").build(),HttpResponse.BodyHandlers.discarding());
            trace.put("exposed",exposed.headers().firstValue("Access-Control-Expose-Headers").orElseThrow());
            assertTrue(trace.get("exposed").asText().contains("X-First-Id"));
            var stream=http.send(request(API,input.deepCopy().put("format","pdf")),HttpResponse.BodyHandlers.ofInputStream());
            try(var body=stream.body()) {assertEquals(37,body.read());}
            for(int size:new int[]{42,1,100}) {
                if(size!=42) {
                    ids.removeAll();
                    for(int i=size;i>=1;i--) ids.add("EX%03d".formatted(i));
                }
                var response=send(API,input);
                var payload=input.deepCopy().put("format","pdf").put("title","学习错题整理");
                payload.remove("archived");
                payload.set("recordIds",payload.remove("ids"));
                var rendered=send(API,payload);
                String md=utf(response),pdf=pdf(rendered);
                var row=trace.putObject("direct"+size).put("md",md.length()).put("pdfBytes",rendered.body().length)
                        .put("pdfCompact",pdf.length()).put("http",rendered.statusCode());
                for(String header:java.util.List.of("X-Export-Count","X-Export-Truncated","X-Record-Count","X-First-Id","X-Last-Id","Content-Type","Cache-Control"))
                    row.put(header,rendered.headers().firstValue(header).orElseThrow());
                assertEquals(size,row.path("X-Record-Count").asInt());
                assertEquals(size,row.path("X-Export-Count").asInt());
                assertEquals("false",row.path("X-Export-Truncated").asText());
                assertEquals(ids.get(0).asText(),row.path("X-First-Id").asText());
                assertEquals(ids.get(size-1).asText(),row.path("X-Last-Id").asText());
                assertEquals(md.replaceAll("\\s",""),pdf);
                assertFalse(md.contains("private-reference"));
                int start=-1;
                for(var id:ids) {
                    int pos=md.indexOf("题目："+id.asText());
                    assertTrue(pos>start);
                    start=pos;
                    assertTrue(md.contains("附件：原题 "+id.asText()+" 第 1 张"));
                }
                assertEquals(size,md.split("完整结尾",-1).length-1);
            }
            ids.add("EX101");
            rejected("over",input,422);
            ids.remove(100);
            store.db.update("update mistake_record set analysis=? where user_id=?","长".repeat(3100),owner);
            rejected("long",input,422);
            login();
            input.remove("projectId");
            rejected("otherAccount",input,409);
            int count=store.db.queryForObject("select count(*) from study_note where user_id=?",Integer.class,owner);
            trace.put("notesAfter",count);
            assertEquals(1,count);
        } finally {
            java.nio.file.Files.writeString(java.nio.file.Path.of("target/r10-export.json"),trace.toString());
        }
    }
}
