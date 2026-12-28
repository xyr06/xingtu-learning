package com.a3.multi_agent_backend.agent.material;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DocumentLayoutTest {
    @TempDir Path dir;

    @Test void markdownPassesThroughOcr() throws Exception {
        var file=Files.writeString(dir.resolve("notes.md"),"# 课堂笔记 4.500\n".repeat(47));
        var ocr=mock(PageOcr.class);
        var json=new com.fasterxml.jackson.databind.ObjectMapper();
        String row="# 课堂笔记 4.500";
        var first=json.createObjectNode();
        first.putArray("regions").addObject().put("text",(row+"\n").repeat(46));
        var second=json.createObjectNode();
        second.putArray("regions").addObject().put("text",row);
        when(ocr.read(any())).thenReturn(first,second);
        var db=mock(org.springframework.jdbc.core.JdbcTemplate.class);
        var pages=new MaterialPages(db,ocr,json,2);
        String rev=AgentMaterialService.sha256(Files.readAllBytes(file));
        var scan=pages.scan("sample",rev,file,"md");
        assertEquals(2,scan.pageCount());
        assertEquals((row+"\n").repeat(46),scan.units().get(0).text());
        assertEquals(row,scan.units().get(1).text());
        verify(ocr,times(2)).read(any());
        var changed=json.createObjectNode();
        changed.putArray("regions").addObject().put("text","# 课堂笔记 4.501");
        when(ocr.read(any())).thenReturn(first,changed);
        assertEquals(MaterialFailure.REVIEW_REQUIRED,
                assertThrows(MaterialException.class,()->pages.scan("changed",rev,file,"md")).failure());
        assertTrue(pages.preview(file,"md",2,rev).length>1000);
        assertThrows(MaterialException.class,()->new TextPages(file,1));
        Files.writeString(file,"changed");
        assertThrows(IOException.class,()->pages.preview(file,"md",1,rev));
    }

    @Test void officeRequiresIsolationAndRealFileType() throws Exception {
        var file=dir.resolve("input.docx");
        try(var zip=new ZipOutputStream(Files.newOutputStream(file))) {
            for(String part:List.of("[Content_Types].xml","word/document.xml")) {
                zip.putNextEntry(new ZipEntry(part));
                zip.write("<placeholder/>".getBytes());
                zip.closeEntry();
            }
        }
        assertThrows(IOException.class,()->OfficePages.validate(file,"pptx"));
        assertEquals(MaterialFailure.RENDER_REQUIRED,
                assertThrows(MaterialException.class,()->new OfficePages("").convert(file,"docx")).failure());
        var args=new OfficePages("local/office:1").command("docx");
        assertTrue(args.containsAll(List.of("--pull=never","--network=none","--read-only","--cap-drop=ALL","--memory=768m")));
        assertThrows(MaterialException.class,()->new OfficePages("local/office:1").command("../docx"));
    }
}
