package com.a3.multi_agent_backend.agent.material;

import java.io.*;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OcrFileRoutingTest {
    @Test void literalPageRejectsNameAndSignDrift(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws IOException {
        var file=java.nio.file.Files.writeString(dir.resolve("material.txt"),"金桂快线：实际14，预测17。\n残差−3");
        var pages=new TextPages(file,1);
        assertTrue(pages.matches(1,"金桂快线：实际14，预测17。残差−3"));
        assertFalse(pages.matches(1,"金桂抉线：实际14，预测17。残差−3"));
        assertFalse(pages.matches(1,"金桂快线：实际14，预测17。残差3"));
    }

    @Test void conflictingMinusStaysUnresolvedAfterCrop() throws Exception {
        var json=new com.fasterxml.jackson.databind.ObjectMapper();
        var client=org.mockito.Mockito.mock(com.a3.multi_agent_backend.agent.AgentModelClients.class);
        var first=json.readTree("""
                {"regions":[{"bbox":[0.25,0.25,0.5,0.5],"text":"4.500","unreadable":false,"confidence":0.99}]}
                """);
        var second=json.readTree("""
                {"values":["-4.500"],"uncertain":false}
                """);
        var crop=json.createObjectNode().put("text","-4.500").put("uncertain",false);
        org.mockito.Mockito.when(client.json(org.mockito.Mockito.any(),org.mockito.Mockito.anyString(),
                org.mockito.Mockito.anyString(),org.mockito.Mockito.anyList())).thenReturn(first,second,crop);
        var source=new java.awt.image.BufferedImage(100,200,1);
        var image=javax.imageio.ImageIO.read(new ByteArrayInputStream(PageOcr.crop(source,first.at("/regions/0/bbox"))));
        assertEquals(232,image.getWidth());
        assertEquals(432,image.getHeight());
        var result=new PageOcr(client).read(MaterialPages.png(source));
        assertTrue(result.get("reviewRequired").asBoolean());
        assertEquals("4.500",result.at("/regions/0/text").asText());
        assertEquals("-4.500",result.at("/regions/0/cropCandidate/text").asText());
    }

    @Test void missingNumbersAndSilentEmptyPageNeedReview() throws Exception {
        var json=new com.fasterxml.jackson.databind.ObjectMapper();
        var client=org.mockito.Mockito.mock(com.a3.multi_agent_backend.agent.AgentModelClients.class);
        var table=json.readTree("""
                {"regions":[{"blockType":"table","text":"金额","confidence":0.99,"unreadable":false,"bbox":[0,0,1,1]}]}
                """);
        var empty=json.readTree("{\"regions\":[]}");
        var second=json.readTree("{\"values\":[\"-15.00\"],\"uncertain\":false}");
        var crop=json.createObjectNode().put("text","-15.00");
        org.mockito.Mockito.when(client.json(org.mockito.Mockito.any(),org.mockito.Mockito.anyString(),
                org.mockito.Mockito.anyString(),org.mockito.Mockito.anyList())).thenReturn(table,second,crop,empty.deepCopy(),crop,empty.deepCopy());
        var image=new java.awt.image.BufferedImage(64,64,1);
        var reader=new PageOcr(client);
        var result=reader.read(MaterialPages.png(image));
        assertTrue(result.path("reviewRequired").asBoolean());
        assertEquals("-15.00",result.at("/regions/0/cropCandidate/text").asText());
        var missing=reader.read(MaterialPages.png(image));
        assertTrue(missing.path("reviewRequired").asBoolean());
        assertTrue(missing.at("/regions/0/unreadable").asBoolean());
        assertEquals(1,missing.at("/regions/0/region").asInt());
        var g=image.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0,0,64,64);
        g.dispose();
        assertFalse(reader.read(MaterialPages.png(image)).path("reviewRequired").asBoolean());
    }

    @Test void recognizedWordsDoNotClearAnOccludedArea() throws Exception {
        var json=new com.fasterxml.jackson.databind.ObjectMapper();
        var client=org.mockito.Mockito.mock(com.a3.multi_agent_backend.agent.AgentModelClients.class);
        var page=json.readTree("""
                {"gaps":["中段遮挡"],"regions":[{"blockType":"text","bbox":[0,0,1,0.2],
                 "text":"结果摘要","unreadable":false,"confidence":0.999}]}
                """);
        org.mockito.Mockito.when(client.json(org.mockito.Mockito.any(),org.mockito.Mockito.anyString(),
                org.mockito.Mockito.anyString(),org.mockito.Mockito.anyList())).thenReturn(page);
        var image=new java.awt.image.BufferedImage(100,100,1);
        var result=new PageOcr(client).read(MaterialPages.png(image));
        assertTrue(result.path("reviewRequired").asBoolean());
        assertEquals("中段遮挡",result.at("/gaps/0").asText());
    }

    @Test void allPagesSwitchTogether() throws Exception {
        try(var doc=new PDDocument()) {
            var p=new PDPage();
            doc.addPage(p);
            try(var s=new PDPageContentStream(doc,p)) {
                s.beginText();
                s.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA),12);
                s.newLineAtOffset(60,600);
                s.showText("Simple text only");
                s.endText();
            }
            assertTrue(DocumentClassifier.nativeText(doc));
            var p2=new PDPage();
            doc.addPage(p2);
            try(var s=new PDPageContentStream(doc,p2)) {
                s.addRect(10,10,100,100);
                s.stroke();
            }
            assertFalse(DocumentClassifier.nativeText(doc));
        }
    }
    @Test @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="XINGTU_TEST_PDF",matches=".+")
    void localCourse() throws Exception {
        try(var doc=org.apache.pdfbox.Loader.loadPDF(new File(System.getenv("XINGTU_TEST_PDF")))) {
            assertEquals(48,doc.getNumberOfPages());
            assertFalse(DocumentClassifier.nativeText(doc));
        }
    }
}
