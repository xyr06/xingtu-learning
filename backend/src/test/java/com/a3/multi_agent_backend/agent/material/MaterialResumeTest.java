package com.a3.multi_agent_backend.agent.material;

import java.io.*;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties={"app.env-imports=optional:file:./.env.m4-unused[.properties]", "agent.runtime.worker-enabled=false",
        "agent.v2.ocrV2=true","app.upload-dir=target/test-uploads/be14","agent.material.model.vision=false"})
@ActiveProfiles("demo")
class MaterialResumeTest {
    @Autowired AgentMaterialService service;
    @org.springframework.boot.test.mock.mockito.MockBean PageOcr reader;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    private java.nio.file.Path sample(java.nio.file.Path dir) throws Exception {
        var file=dir.resolve("mixed.pdf");
        try(var doc=new PDDocument()) {
            for(int i=0;i<3;i++) {
                var page=new PDPage();
                doc.addPage(page);
                try(var s=new PDPageContentStream(doc,page)) {
                    s.addRect(10,10,50,50);
                    s.stroke();
                }
            }
            doc.save(file.toFile());
        }
        return file;
    }

    private void await(String owner,String id,String state) throws Exception {
        for(int i=0;i<150;i++) {
            if(state.equals(service.get(owner,id).get("status"))) return;
            Thread.sleep(100);
        }
        fail("Expected "+state+" got "+service.get(owner,id).get("failureCode"));
    }

    @Test void excludeFailedPageAndKeepHomeworkOnly(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        String owner="OCR"+UUID.randomUUID().toString().substring(0,12);
        var homework=json.createObjectNode();
        homework.putArray("regions").addObject().put("text","习题五").put("blockType","homework").put("region",1);
        when(reader.read(any())).thenReturn(homework).thenThrow(new MaterialException(MaterialFailure.OCR_FAILED)).thenReturn(homework);
        var upload=new org.springframework.mock.web.MockMultipartFile("file","homework.pdf","application/pdf",
                java.nio.file.Files.readAllBytes(sample(dir)));
        String id=service.upload(owner,upload,null,null,null).get("id").toString();
        await(owner,id,"FAILED");
        var progress=json.valueToTree(service.get(owner,id).get("pageProgress"));
        assertEquals(2,progress.get("completedPages").asInt());
        assertEquals(2,progress.at("/FAILED/0").asInt());
        var page=service.page(owner,id,2);
        var input=json.createObjectNode().put("fileRev",page.path("fileRev").asText())
                .put("reviewId",page.path("reviewId").asText()).put("exclude",true);
        service.confirmPage(owner,id,2,input);
        service.retry(owner,id);
        await(owner,id,"READY");
        verify(reader,times(3)).read(any());
        var after=json.valueToTree(service.get(owner,id));
        assertFalse(after.get("quotable").asBoolean());
        assertEquals(3,after.get("pageCount").asInt());
        assertEquals(0,after.get("segmentCount").asInt());
        assertEquals(2,after.at("/pageProgress/EXCLUDED/0").asInt());
        service.delete(owner,id);
    }

    @Test void onlyOwnerCanResolveCurrentReview(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        String owner="OCR"+UUID.randomUUID().toString().substring(0,12);
        var uncertain=json.createObjectNode().put("reviewRequired",true);
        uncertain.putArray("regions").addObject().put("text","estimate 4.500").put("region",1);
        var ok=json.createObjectNode();
        ok.putArray("regions").addObject().put("text","Ordinary least squares estimation.").put("region",1);
        when(reader.read(any())).thenReturn(uncertain,ok,ok);
        var upload=new org.springframework.mock.web.MockMultipartFile("file","check.pdf","application/pdf",
                java.nio.file.Files.readAllBytes(sample(dir)));
        String id=service.upload(owner,upload,null,null,null).get("id").toString();
        await(owner,id,"FAILED");
        var page=service.page(owner,id,1);
        assertEquals("REVIEW",page.get("state").asText());
        var input=json.createObjectNode().put("fileRev",page.get("fileRev").asText()).put("reviewId","old");
        input.putArray("texts").add("estimate -4.500");
        var conflict=com.a3.multi_agent_backend.common.BusinessException.class;
        assertThrows(conflict,()->service.confirmPage(owner,id,1,input));
        input.set("reviewId",page.get("reviewId"));
        assertThrows(conflict,()->service.confirmPage("other",id,1,input));
        service.confirmPage(owner,id,1,input);
        assertThrows(conflict,()->service.confirmPage(owner,id,1,input));
        service.retry(owner,id);
        await(owner,id,"READY");
        verify(reader,times(3)).read(any());
        var verified=service.page(owner,id,1);
        assertEquals("estimate 4.500",verified.at("/originalRegions/0/text").asText());
        assertEquals("estimate -4.500",verified.at("/regions/0/text").asText());
        service.delete(owner,id);
    }

    @Test void serviceRetainsReadyPages(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        String owner="OCR"+UUID.randomUUID().toString().substring(0,12);
        var data=json.createObjectNode();
        data.putArray("regions").addObject().put("text","Residuals are the difference between observations and fitted values.");
        when(reader.read(any())).thenReturn(data).thenThrow(new com.a3.multi_agent_backend.common.BusinessException(502,"ocr"))
                .thenReturn(data).thenReturn(data);
        var upload=new org.springframework.mock.web.MockMultipartFile("file","sample.pdf","application/pdf",
                java.nio.file.Files.readAllBytes(sample(dir)));
        String id=service.upload(owner,upload,null,null,null).get("id").toString();
        await(owner,id,"FAILED");
        assertEquals("READY",service.page(owner,id,3).path("state").asText());
        service.retry(owner,id);
        await(owner,id,"READY");
        verify(reader,times(4)).read(any());
        service.delete(owner,id);
        assertEquals(0,db.queryForObject("select count(*) from material_page where material_id=?",Integer.class,id));
    }

    @Test void retryReadsOnlyFailedPage(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        var file=sample(dir);
        var ocr=mock(PageOcr.class);
        var pages=new MaterialPages(db,ocr,json,10);
        var first=json.createObjectNode();
        first.putArray("regions").addObject().put("text","lesson");
        var homework=json.createObjectNode();
        homework.putArray("regions").addObject().put("text","指向教材题号").put("blockType","homework");
        when(ocr.read(any())).thenReturn(first).thenThrow(new MaterialException(MaterialFailure.OCR_FAILED))
                .thenReturn(homework).thenReturn(first);
        String hash=AgentMaterialService.sha256(java.nio.file.Files.readAllBytes(file));
        String id=UUID.randomUUID().toString();
        assertThrows(MaterialException.class,()->pages.read(id,hash,file,"pdf"));
        var units=pages.read(id,hash,file,"pdf");
        assertEquals(2,units.size());
        assertEquals(2,units.get(1).pageNo());
        verify(ocr,times(4)).read(any());
        assertThrows(com.a3.multi_agent_backend.common.BusinessException.class,()->pages.page("another",id,1));
    }
}
