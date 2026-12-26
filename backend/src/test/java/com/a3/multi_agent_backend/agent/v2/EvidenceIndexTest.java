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
class EvidenceIndexTest {
    @Autowired EvidenceIndex index;
    @Autowired ProjectStore store;
    @Autowired Adjustments adjustments;
    @Autowired LessonSelection selections;
    @Test void confirmationRebuildsOnlyFutureLessons() {
        String user=id(),source=id(),rev=hash(obj()),past=id(),future=id();
        var project=store.mutate(user,"chat",obj().put("requestId",id()),0,state->{
            state.put("status","ACTIVE").put("planRev",1);
            state.putArray("materials");
            var days=state.putObject("plan").putArray("days");
            for(String uid:List.of(past,future)) {
                var day=days.addObject().put("dayId",id()).put("status",uid.equals(past)?"COMPLETED":"NOT_STARTED");
                day.putObject("assessment").put("status","PENDING");
                day.putArray("units").addObject().put("unitId",uid).put("status","NOT_STARTED").put("materialScope","旧范围");
                store.db.update("insert into lesson_snapshot values(?,?,?,?,utc_timestamp(6))",uid,1,rev,"{}");
            }
            return obj();
        });
        String pid=required(project,"projectId");
        store.db.update("""
            insert into agent_material(id,user_id,file_name,file_ext,byte_size,checksum,title,status)
            values(?,?,'sample.pdf','pdf',100,?,'sample','READY')
            """,source,user,rev);
        var page=obj();
        page.putArray("regions").addObject().put("region",1).put("text","测试讲义");
        store.db.update("insert into material_page values(?,?,1,'OCR','READY',?)",source,rev,page.toString());
        var input=obj().put("expectedVersion",1).put("requestId",id());
        input.putArray("materials").addObject().put("sourceId",source).put("fileRev",rev).put("role","课件").put("priority",1);
        var preview=index.choose(user,pid,input);
        assertEquals(1,preview.get("affected").size());
        assertEquals(future,preview.at("/affected/0/unitId").asText());
        assertTrue(store.read(user,pid,false).path("materials").isEmpty());
        String aid=required(preview,"adjustmentId");
        var confirm=obj().put("projectId",pid).put("expectedVersion",2).put("requestId",id()).put("contentHash","wrong");
        assertThrows(BusinessException.class,()->adjustments.confirm(user,aid,confirm));
        confirm.put("contentHash",required(preview,"contentHash"));
        store.db.update("update agent_material set status='DELETED' where id=?",source);
        assertThrows(BusinessException.class,()->adjustments.confirm(user,aid,confirm));
        store.db.update("update agent_material set status='READY' where id=?",source);
        var done=adjustments.confirm(user,aid,confirm);
        assertEquals(done,adjustments.confirm(user,aid,confirm));
        assertEquals(1,done.path("jobIds").size());
        var state=store.read(user,pid,false);
        assertEquals(3,state.path("planRev").asInt());
        assertEquals(1,index.regions(state).size());
        assertEquals(List.of(past),store.db.queryForList("select unit_id from lesson_snapshot where unit_id in (?,?) and rev=3",String.class,past,future));
        assertFalse(UnitAuthor.unit(state,future).has("materialScope"));
        assertTrue(UnitAuthor.unit(state,past).has("materialScope"));
        var snapshot=obj();
        snapshot.putArray("blocks").addObject().put("id",id()).putObject("body").put("materialId",source).put("fileRev",rev)
                .put("sourcePage",1).put("region",1).put("text","原文");
        assertFalse(index.visibleBlocks(user,snapshot).get(0).has("sourceUnavailable"));
        assertFalse(index.visibleBlocks(id(),snapshot).toString().contains("原文"));
        String block=required(snapshot.at("/blocks/0"),"id");
        store.db.update("update lesson_snapshot set blocks_json=? where unit_id=? and rev=3",snapshot.toString(),past);
        var ref=obj().put("projectId",pid).put("unitId",past).put("unitRev",3).put("blockId",block).put("quote","原文");
        assertEquals("原文",selections.resolve(user,state,ref).get("quote").asText());
        assertThrows(BusinessException.class,()->selections.resolve(user,state,ref.deepCopy().put("projectId",id())));
        assertThrows(BusinessException.class,()->selections.resolve(user,state,ref.deepCopy().put("unitRev",2)));
        assertThrows(BusinessException.class,()->selections.resolve(user,state,ref.deepCopy().put("quote","伪造")));
        var turn=obj().put("assistant","原答");
        turn.set("contextRef",ref);
        selections.redact(user,state,turn);
        assertTrue(turn.has("contextRef"));
        store.db.update("update material_page set state='EXCLUDED' where material_id=?",source);
        selections.redact(user,state,turn);
        assertFalse(turn.has("contextRef"));
        assertFalse(turn.toString().contains("原答"));
        assertTrue(index.visibleBlocks(user,snapshot).at("/0/sourceUnavailable").asBoolean());
        assertEquals("原文",snapshot.at("/blocks/0/body/text").asText());
    }

    @Test void authorizedRevisionOnly() {
        String user=id(),source=id(),rev=hash(obj());
        var project=store.mutate(user,"chat",obj().put("requestId",id()),0,state->obj());
        String pid=required(project,"projectId");
        store.db.update("""
            insert into agent_material(id,user_id,file_name,file_ext,byte_size,checksum,title,status)
            values(?,?,'sample.pdf','pdf',100,?,'sample','READY')
            """,source,user,rev);
        var page=obj();
        var regions=page.putArray("regions");
        regions.addObject().put("region",1).put("text","残差等于实际值减去预测值");
        regions.addObject().put("region",2).put("text","残差作业").put("blockType","homework");
        store.db.update("insert into material_page values(?,?,1,'OCR','READY',?)",source,rev,page.toString());
        var input=obj().put("expectedVersion",1).put("requestId",id());
        input.putArray("materials").addObject().put("sourceId",source).put("fileRev",rev).put("role","课件").put("priority",1);
        assertThrows(BusinessException.class,()->index.choose(id(),pid,input.deepCopy()));
        index.choose(user,pid,input);
        var p=store.read(user,pid,false);
        assertEquals(1,index.retrieve(p,"残差").size());
        assertEquals(0,index.retrieve(p,"会计").size());
        store.db.update("update agent_material set status='DELETED' where id=?",source);
        assertThrows(BusinessException.class,()->index.retrieve(p,"残差"));
    }
}
