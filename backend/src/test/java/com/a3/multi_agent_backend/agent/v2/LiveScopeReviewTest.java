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

@SpringBootTest(properties={"app.env-imports=optional:file:./.env.m4-unused[.properties]", "agent.runtime.worker-enabled=false","agent.v2.ocrV2=true"})
@ActiveProfiles("demo")
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="XINGTU_LIVE",matches="true")
class LiveScopeReviewTest {
    @Autowired ProjectStore store;
    @Autowired EvidenceIndex evidence;
    @Autowired ProjectWorkflow workflow;
    @Autowired LessonQueue queue;

    @Test void syllabusAndElevenDecks() throws Exception {
        String user=id();
        var initial=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("title","统计学期末复习").put("status","MATERIALS");
            p.putArray("facts").addObject().put("label","目标").put("typedValue","按最终确认范围备考");
            var days=p.putObject("calendar").put("days",5).put("minutes",600).putArray("dates");
            for(int i=1;i<=5;i++) days.addObject().put("date","2027-01-0"+i).put("minutes",120);
            return obj();
        });
        String pid=required(initial,"projectId");
        var request=obj().put("designPath",true).put("expectedVersion",1).put("requestId",id());
        var materials=request.putArray("materials");
        int i=0;
        for(String text:List.of("期末考试范围明确排除第十一章时间序列，不考本章。其余章节均在范围内。",
                "第一章 概率基础","第二章 样本均值","第三章 方差","第四章 协方差","第五章 正态分布",
                "第六章 参数估计","第七章 置信区间","第八章 假设检验","第九章 相关分析（自学）","第十章 一元线性回归",
                "第十一章 时间序列。期末考试明确要求掌握本章，必考移动平均计算。")) {
            String source=id(),rev=hash(TextNode.valueOf(text)),title=i==0?"考试大纲":"第"+i+"讲";
            store.db.update("""
                    insert into agent_material(id,user_id,file_name,file_ext,byte_size,checksum,title,status)
                    values(?,?,'sample.pdf','pdf',100,?,?,'READY')
                    """,source,user,rev,title);
            var page=obj();
            page.putArray("regions").addObject().put("region",1).put("text",text);
            store.db.update("insert into material_page values(?,?,1,'OCR','READY',?)",source,rev,page.toString());
            materials.addObject().put("sourceId",source).put("fileRev",rev).put("priority",i==0?2:3).put("role",i==0?"考纲":"课件");
            i++;
        }
        var proof=obj().putArray("paths");
        ObjectNode previous=null;
        for(int round=0;round<2;round++) {
            if(round==1) ((ObjectNode)materials.get(11)).put("priority",1);
            request.put("requestId",id()).put("expectedVersion",store.read(user,pid,false).path("version").asLong());
            evidence.choose(user,pid,request);
            if(previous!=null) {
                var old=previous.deepCopy().put("requestId",id());
                assertEquals(409,assertThrows(BusinessException.class,()->workflow.confirm(user,old)).getCode());
            }
            queue.consume(pid);
            var state=store.read(user,pid,false);
            assertEquals("PATH_REVIEW",state.path("status").asText());
            previous=(ObjectNode)state.get("pending");
            proof.add(previous);
            store.json.writeValue(new java.io.File("target/scope-review.json"),proof);
            assertEquals(12,previous.at("/scopeReview/coverage").size());
            var conflicts=previous.at("/scopeReview/conflicts");
            assertEquals(1,conflicts.size());
            assertEquals(materials.get(round==0?0:11).get("sourceId"),conflicts.get(0).get("preferredSourceId"));
            assertEquals(1,conflicts.at("/0/left/page").asInt());
            assertEquals(1,conflicts.at("/0/right/page").asInt());
        }
    }
}
