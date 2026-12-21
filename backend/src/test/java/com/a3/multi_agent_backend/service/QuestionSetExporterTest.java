package com.a3.multi_agent_backend.service;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import static org.junit.jupiter.api.Assertions.*;

class QuestionSetExporterTest {
    private final Map<String,Object> detail=Map.of("title","网络测试", "questions",List.of(Map.of("stem","TCP是否可靠？","options",List.of("A. 是","B. 否"),"answer","A","analysis","TCP通过确认和重传提供可靠传输。")));
    @Test void pdfHasReadableChineseQuestionAndAnswer() throws Exception {
        byte[] bytes=QuestionSetExporter.export(detail,"pdf");
        assertEquals("%PDF",new String(bytes,0,4,StandardCharsets.US_ASCII));
        try(var document=Loader.loadPDF(bytes)) {String text=new PDFTextStripper().getText(document);assertTrue(text.contains("TCP是否可靠"));assertTrue(text.contains("答案：A"));}
    }
    @Test void wordIsAnActualOfficePackage() throws Exception {
        try(var zip=new ZipInputStream(new ByteArrayInputStream(QuestionSetExporter.export(detail,"docx")))) {
            boolean found=false;ZipEntry entry;
            while((entry=zip.getNextEntry())!=null) if(entry.getName().equals("word/document.xml")){String xml=new String(zip.readAllBytes(),StandardCharsets.UTF_8);assertTrue(xml.contains("TCP是否可靠"));assertTrue(xml.contains("答案：A"));found=true;}
            assertTrue(found);
        }
    }
}
