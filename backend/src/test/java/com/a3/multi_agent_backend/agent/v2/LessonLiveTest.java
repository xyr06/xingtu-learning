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

@SpringBootTest(properties={"app.upload-dir=target/r6-input","agent.runtime.worker-enabled=false","agent.v2.ocrV2=true"})
@ActiveProfiles("demo")
@EnabledIfEnvironmentVariable(named="XINGTU_R3_LIVE", matches="isolated")
class LessonLiveTest {
    @Autowired ProjectStore store;
    @Autowired AgentModelClients client;
    @Autowired UnitAuthor author;
    @Autowired EvidenceIndex index;
    @Autowired com.a3.multi_agent_backend.agent.material.AgentMaterialController pages;
    @Test void lessons() {
        assertEquals("xingtu_be14",store.db.queryForObject("select database()",String.class));
        var failures=new java.util.concurrent.atomic.AtomicInteger();
        java.util.stream.IntStream.range(0,6).parallel().forEach(i->{
            var trace=obj().put("run",i).put("pageCheckEnabled",true);
            try {
                String owner=id(),uid=id();
                String goal=switch(i) {
                    case 4,5 -> "用青岚站和赤石站的两份记录分别示范测量对象、数值与单位的关系，解释相同读数能否直接比较，再用新记录独立判断并说明理由";
                    case 2 -> "用小棒图和凑十法计算进位加法，解释满十进一";
                    case 3 -> "用一手和二手史料的具体例子判断来源类别，并解释依据";
                    default -> "用青湖与松岭两个资料各自示范残差，解释平方和为何不抵消，独立计算两组新数据的残差并判断方向";
                };
                var p=obj().put("title",new String[]{"计量经济学","计量经济学","小学数学","历史","环境监测","环境监测"}[i]);
                p.putObject("facts").put("level","初学者");
                p.putObject("mastery");
                p.putObject("plan").putArray("days").addObject().put("dayId",id()).putArray("units").addObject()
                    .put("unitId",uid).put("minutes",20).put("title",goal).put("objective",goal).put("criterion",goal).putArray("nodeIds").add(id());
                if(i<2||i>=4) {
                    String pid=required(store.mutate(owner,"chat",obj().put("requestId",id()),0,state->{
                        state.put("status","MATERIALS");return obj();}),"projectId");
                    p.put("projectId",pid);
                    var materials=p.putArray("materials");
                    for(int j=0;j<2;j++) {
                        String text=i>=4?(i%2==j?SourceCheckTest.NORTH:SourceCheckTest.SOUTH):i==j?SourceCheckTest.LAKE:SourceCheckTest.HILL;
                        String source=(j==0?"MATA":"MATB")+id().substring(0,19).toUpperCase(java.util.Locale.ROOT);
                        var bytes=text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                        String rev=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
                        var directory=java.nio.file.Files.createDirectories(java.nio.file.Path.of("target/r6-input/star-materials",owner));
                        java.nio.file.Files.write(directory.resolve(source+".txt"),bytes);
                        String name=i>=4?"记录.txt":i==j?"lake.txt":"hill.txt";
                        store.db.update("insert into agent_material(id,user_id,file_name,file_ext,byte_size,checksum,title,status) values(?,?,?,'txt',100,?,?,'READY')",source,owner,name,rev,name);
                        var page=obj();
                        page.putArray("regions").addObject().put("region",1).put("text",text);
                        store.db.update("insert into material_page values(?,?,1,'OCR','READY',?)",source,rev,page.toString());
                        var item=materials.addObject().put("sourceId",source).put("fileRev",rev).put("priority",1);
                        store.db.update("insert into project_material values(?,?,?,?)",pid,source,rev,item.toString());
                    }
                }
                var input=author.inputs(p,uid);
                if(i==3) input.withArray("recentErrors").add("仅凭写作年代早晚判断史料类别，忽略作者是否亲历");
                trace.set("recentErrors",input.path("recentErrors"));
                trace.set("pages",input.get("sources"));
                var rejected=trace.putArray("rejected");
                var lesson=author.write(input,(attempt,reason)->rejected.addObject().put("attempt",attempt).put("issue",reason));
                store.db.update("insert into lesson_snapshot values(?,?,?,?,utc_timestamp(6))",uid,1,hash(input),lesson.toString());
                var read=store.parse(store.db.queryForObject("select blocks_json from lesson_snapshot where unit_id=?",String.class,uid));
                var visible=index.visibleBlocks(owner,read);
                trace.put("attempts",read.path("authorAttempts").asInt()).set("visible",visible);
                assertFalse(visible.toString().contains("sourceUnavailable"));
                if(i==3) TransferLiveTest.gradeTransfer(client,read,trace);
                if(i<2||i>=4) {
                    var used=new java.util.HashSet<String>();
                    for(var block:visible) if(block.get("body").has("materialId")) used.add(block.at("/body/materialId").asText());
                    assertEquals(2,used.size());
                    var labels=new java.util.HashSet<String>();
                    var recovered=trace.putArray("readback");
                    try {
                        com.a3.multi_agent_backend.utils.ThreadLocalUtil.set(java.util.Map.of("id",owner));
                        for(var block:visible) {
                            var body=block.path("body");
                            if(!body.has("materialId")) continue;
                            String source=required(body,"materialId"),rev=required(body,"fileRev");
                            var response=new org.springframework.mock.web.MockHttpServletResponse();
                            int page=body.path("sourcePage").asInt();
                            var data=(ObjectNode)pages.page(source,page,rev,response).getData();
                            assertTrue(data.path("preview").asText().startsWith("data:image/png;base64,"));
                            assertEquals(hash(data.at("/regions/0/text")),body.path("regionHash").asText());
                            assertEquals(body.get("fileName"),data.get("fileName"));
                            assertEquals(body.get("materialVersion"),data.get("materialVersion"));
                            labels.add(required(body,"sourceLabel"));
                            data.remove("preview");
                            recovered.add(data.put("page",page).put("previewVerified",true));
                            assertThrows(com.a3.multi_agent_backend.common.BusinessException.class,
                                ()->pages.page(source,page,"stale",response));
                            assertEquals(409,response.getStatus());
                            String claim=body.path("text").asText();
                            if(claim.contains("青岚站")) assertEquals(SourceCheckTest.NORTH,data.at("/regions/0/text").asText());
                            if(claim.contains("赤石站")) assertEquals(SourceCheckTest.SOUTH,data.at("/regions/0/text").asText());
                            if(claim.contains("松岭")) assertEquals(SourceCheckTest.HILL,data.at("/regions/0/text").asText());
                            if(claim.contains("青湖")) assertEquals(SourceCheckTest.LAKE,data.at("/regions/0/text").asText());
                        }
                    } finally { com.a3.multi_agent_backend.utils.ThreadLocalUtil.remove(); }
                    assertEquals(2,labels.size());
                    assertTrue(index.visibleBlocks(id(),read).toString().contains("sourceUnavailable"));
                    read.remove("sourceReview");
                    if(visible.toString().contains("explained"))
                        assertTrue(index.visibleBlocks(owner,read).toString().contains("sourceUnavailable"));
                }
            } catch(Throwable e) { failures.incrementAndGet();trace.put("error",e.getClass().getSimpleName()+":"+e.getStackTrace()[0]); }
            try { java.nio.file.Files.writeString(java.nio.file.Path.of("target/r6-"+i+".json"),trace.toString()); }
            catch(Exception ex) { throw new RuntimeException(ex); }
        });
        assertEquals(0,failures.get());
    }
}
