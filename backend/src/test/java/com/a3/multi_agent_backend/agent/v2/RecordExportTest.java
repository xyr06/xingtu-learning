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

@SpringBootTest(properties={"app.env-imports=optional:file:./.env.m4-unused[.properties]", "agent.runtime.worker-enabled=false",
        "agent.v2.ocrV2=true","app.upload-dir=target/test-uploads/record-export"})
@ActiveProfiles("demo")
class RecordExportTest {
    @Autowired ProjectStore store;
    @Autowired ProjectController projects;
    @Autowired ProjectLifecycle lifecycle;
    @Autowired NoteExports exports;
    @Autowired StudyEvents events;

    @Autowired com.a3.multi_agent_backend.controller.LearningRecordController controller;
    @Autowired com.a3.multi_agent_backend.agent.material.AgentMaterialService materials;

    @Test void archivedMistakesAndLegacyDaysStayScoped() {
        String user=id(),profile=id(),path=id(),day=id(),legacy=id(),modern=id(),other=id();
        var pid=required(store.mutate(user,"chat",obj().put("requestId",id()),0,p->obj()),"projectId");
        store.db.update("insert into learning_profile(profile_id,user_id,course_name) values(?,?,?)",profile,user,"同名");
        store.db.update("""
                insert into learning_project(id,owner_id,profile_id,title,status,timezone,features,version,state_json,update_time)
                values(?,?,?,'同名','LEGACY','Asia/Shanghai','{}',0,'{}',utc_timestamp(6))
                ""","legacy-"+profile,user,profile);
        store.db.update("""
                insert into learning_path(path_id,profile_id,user_id,overview,start_date,end_date)
                values(?,?,?,'old','2027-01-01','2027-01-01')
                """,path,profile,user);
        store.db.update("""
                insert into daily_plan(daily_plan_id,path_id,plan_date,title,knowledge_point)
                values(?,?,'2027-01-01','old','old')
                """,day,path);
        for(String mistake:List.of(legacy,modern,other)) store.db.update("""
                insert into mistake_record(mistake_id,user_id,daily_plan_id,record_date,knowledge_point,error_point,question,analysis)
                values(?,?,?,'2027-01-01','统计','符号','求残差','核对实际值')
                """,mistake,user,legacy.equals(mistake)?day:null);
        store.db.update("""
                insert into record_link(record_type,record_id,project_id,day_id,node_id,source_ref,archived)
                values('mistake',?,?,'today','n1',?,true)
                """,modern,pid,obj().put("instance","p").toString());
        try {
            com.a3.multi_agent_backend.utils.ThreadLocalUtil.set(Map.of("id",user));
            assertEquals(3,controller.listMistakes(null,null,null).getData().size());
            var active=controller.listMistakes(null,null,false).getData();
            assertEquals(2,active.size());
            assertTrue(controller.listMistakes(null,pid,false).getData().isEmpty());
            var record=controller.listMistakes(null,pid,true).getData().get(0);
            assertEquals(modern,record.get("id"));
            assertEquals("p",((JsonNode)record.get("evidence")).get("instance").asText());
            var old=controller.listMistakes(null,"legacy-"+profile,null).getData();
            assertEquals(1,old.size());
            assertEquals(legacy,old.get(0).get("id"));
            assertEquals(true,old.get(0).get("legacy"));
            assertFalse(old.get(0).containsKey("nodeId"));
        } finally {com.a3.multi_agent_backend.utils.ThreadLocalUtil.remove();}
    }

    @Test void homeworkWaitsForLastLinkedDay() {
        var p=obj();
        var days=p.putObject("plan").putArray("days");
        for(int i=0;i<3;i++) {
            var day=days.addObject().put("status",i==0?"COMPLETED":"NOT_STARTED");
            day.putArray("units").addObject().putArray("materialIds").add(i==2?"B":"A");
        }
        assertFalse(ProjectRecords.readyForReminder(p,"A"));
        ((ObjectNode)days.get(1)).put("status","COMPLETED");
        assertTrue(ProjectRecords.readyForReminder(p,"A"));
        assertFalse(ProjectRecords.readyForReminder(p,"B"));
        assertFalse(ProjectRecords.readyForReminder(p,"legacy"));
        ((ObjectNode)days.get(2)).put("status","COMPLETED");
        assertTrue(ProjectRecords.readyForReminder(p,"legacy"));
    }

    @Test void scopeAndRevocation() throws Exception {
        String user=id(),linked=id(),manual=id();
        var project=store.mutate(user,"chat",obj().put("requestId",id()),0,p->obj());
        var pid=required(project,"projectId");
        var pdf=new java.io.ByteArrayOutputStream();
        try(var doc=new org.apache.pdfbox.pdmodel.PDDocument()) {
            var page=new org.apache.pdfbox.pdmodel.PDPage();
            doc.addPage(page);
            try(var s=new org.apache.pdfbox.pdmodel.PDPageContentStream(doc,page)) {
                s.beginText();
                s.setFont(new org.apache.pdfbox.pdmodel.font.PDType1Font(
                        org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA),12);
                s.newLineAtOffset(60,600);
                s.showText("Residuals are observations minus predictions.");
                s.endText();
            }
            doc.save(pdf);
        }
        var upload=new org.springframework.mock.web.MockMultipartFile("file","demo.pdf","application/pdf",pdf.toByteArray());
        String source=materials.upload(user,upload,null,null,null).get("id").toString();
        for(int i=0;i<150&&"PROCESSING".equals(materials.get(user,source).get("status"));i++) Thread.sleep(100);
        assertEquals("READY",materials.get(user,source).get("status"));
        String rev=materials.get(user,source).get("fileRev").toString();
        var refs=obj().putArray("refs");
        refs.addObject().put("sourceId",source).put("fileRev",rev).put("page",1);
        for(String note:List.of(linked,manual)) store.db.update("""
                insert into study_note(note_id,user_id,record_date,title,content) values(?,?,'2027-01-01','复习','OLS')
                """,note,user);
        store.db.update("insert into record_link(record_type,record_id,project_id,day_id,node_id,source_ref) values('note',?,?,'d','',?)",
                linked,pid,refs.toString());
        try {
            com.a3.multi_agent_backend.utils.ThreadLocalUtil.set(Map.of("id",user));
            var all=controller.listNotes(null,null,null).getData();
            assertEquals(2,all.size());
            assertTrue(all.stream().anyMatch(n->Boolean.TRUE.equals(n.get("pendingAssociation"))&&manual.equals(n.get("id"))));
            var scoped=controller.listNotes(null,pid,false).getData();
            assertEquals(1,scoped.size());
            assertEquals(linked,scoped.get(0).get("id"));
            assertTrue(controller.listNotes(null,pid,true).getData().isEmpty());
            com.a3.multi_agent_backend.utils.ThreadLocalUtil.set(Map.of("id",id()));
            assertThrows(BusinessException.class,()->controller.listNotes(null,pid,null));
        } finally {com.a3.multi_agent_backend.utils.ThreadLocalUtil.remove();}
        for(boolean live:List.of(true,false)) {
            if(!live) materials.delete(user,source);
            var md=new String(exports.download(user,linked,"md").getBody(),java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(live,md.contains("data:image/png;base64,"));
            try(var doc=org.apache.pdfbox.Loader.loadPDF(exports.download(user,linked,"pdf").getBody())) {
                assertEquals(live?2:1,doc.getNumberOfPages());
                if(live) assertTrue(doc.getPage(1).getResources().getXObjectNames().iterator().hasNext());
            }
        }
    }

    @Test void anchorRetainsOnlyValidatedDemoParameters() {
        var user=id();
        var uid=id();
        var project=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","ACTIVE").put("planRev",1);
            var day=p.putObject("plan").putArray("days").addObject().put("dayId","d");
            day.putObject("assessment").put("status","PENDING");
            day.putArray("units").addObject().put("unitId",uid).put("status","NOT_STARTED");
            var lesson=obj();
            lesson.putArray("blocks").addObject().put("id","demo").put("type","demo").set("body",RegressionDemo.example());
            store.db.update("insert into lesson_snapshot values(?,?,?,?,utc_timestamp(6))",uid,1,hash(lesson),lesson.toString());
            return obj();
        });
        var pid=required(project,"projectId");
        var event=obj().put("projectId",pid).put("dayId","d").put("unitId",uid).put("kind","READ");
        var param=event.putObject("payload").put("blockId","demo").putObject("parameters").put("a",0).put("b",1.5);
        events.apply(user,event.deepCopy().put("eventId",id()));
        param.put("b",5);
        assertThrows(BusinessException.class,()->events.apply(user,event.deepCopy().put("eventId",id())));
        param.put("b",2);
        ((ObjectNode)event.get("payload")).put("blockId","elsewhere");
        assertThrows(BusinessException.class,()->events.apply(user,event.deepCopy().put("eventId",id())));
        event.remove("payload");
        events.apply(user,event.deepCopy().put("eventId",id()));
        assertEquals(1.5,store.read(user,pid,false).at("/anchor/parameters/b").asDouble());
        event.putObject("payload").put("blockId","next");
        events.apply(user,event.deepCopy().put("eventId",id()));
        assertFalse(store.read(user,pid,false).path("anchor").has("parameters"));
    }

    @Test void skippedTestKeepsCompletionAndUserEdits() throws Exception {
        var user=id();
        var project=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","ACTIVE").put("planRev",1);
            var day=p.putObject("plan").putArray("days").addObject().put("dayId","d").put("date","2027-01-01").put("title","OLS");
            day.putObject("assessment").put("status","PENDING");
            day.putArray("units").addObject().put("title","残差").put("unitId","u").put("status","NOT_STARTED").put("criterion","手算误差");
            return obj();
        });
        var event=obj().put("projectId",required(project,"projectId")).put("dayId","d").put("unitId","u");
        events.apply(user,event.deepCopy().put("eventId",id()).put("kind","COMPLETE_UNIT"));
        var result=events.apply(user,event.deepCopy().put("eventId",id()).put("kind","SKIP_TEST"));
        assertEquals("COMPLETED",result.get("learningStatus").asText());
        assertEquals("SKIPPED",result.get("assessmentStatus").asText());
        var note=required(result,"noteId");
        String content="中文笔记 OLS 残差 e = 10 − 8 = 2，SSE = 4\n".repeat(60);
        String pid=required(project,"projectId");
        try {
            com.a3.multi_agent_backend.utils.ThreadLocalUtil.set(Map.of("id",user));
            var original=obj().put("title","复习").put("content","第一版").put("projectId",pid)
                    .put("expectedVersion",store.read(user,pid,false).path("version").asLong()).put("requestId",id());
            var receipt=projects.editNote(note,original).getData();
            assertThrows(BusinessException.class,()->projects.editNote(note,original.deepCopy().put("requestId",id())));
            projects.editNote(note,obj().put("title","复习").put("content",content));
            assertEquals(receipt,projects.editNote(note,original).getData());
            assertThrows(BusinessException.class,()->projects.editNote(note,original.deepCopy().put("content","不同载荷")));
            lifecycle.change(user,pid,obj().put("requestId",id()).put("action","ARCHIVE")
                    .put("expectedVersion",store.read(user,pid,false).path("version").asLong()));
            var change=obj().put("title","复习").put("content","不得覆盖");
            assertEquals(409,assertThrows(BusinessException.class,()->projects.editNote(note,change)).getCode());
            lifecycle.change(user,pid,obj().put("requestId",id()).put("action","RESTORE")
                    .put("expectedVersion",store.read(user,pid,false).path("version").asLong()));
            com.a3.multi_agent_backend.utils.ThreadLocalUtil.set(Map.of("id",id()));
            assertEquals(404,assertThrows(BusinessException.class,()->projects.editNote(note,change)).getCode());
        } finally {com.a3.multi_agent_backend.utils.ThreadLocalUtil.remove();}
        events.apply(user,event.deepCopy().put("eventId",id()).put("kind","READ"));
        assertThrows(BusinessException.class,()->exports.download(id(),note,"pdf"));
        assertTrue(new String(exports.download(user,note,"md").getBody(),java.nio.charset.StandardCharsets.UTF_8).contains(content));
        var bytes=exports.download(user,note,"pdf").getBody();
        try(var doc=org.apache.pdfbox.Loader.loadPDF(bytes)) {
            assertTrue(doc.getNumberOfPages()>1);
            var text=new org.apache.pdfbox.text.PDFTextStripper().getText(doc);
            assertTrue(text.contains("中文笔记"));
            assertTrue(text.contains("10 − 8"));
        }
    }
}
