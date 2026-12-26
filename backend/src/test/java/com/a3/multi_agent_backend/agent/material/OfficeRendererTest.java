package com.a3.multi_agent_backend.agent.material;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OfficeRendererTest {
    @TempDir Path dir;

    private static void entry(ZipOutputStream zip,String path,String body) throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(body.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String relation(int n,String type,String target) {
        return "<Relationship Id=\"rId"+n+"\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/"
                +type+"\" Target=\""+target+"\"/>";
    }

    private Path sample(String ext) throws IOException {
        var path=dir.resolve("synthetic."+ext);
        boolean doc=ext.equals("docx");
        String part=doc?"word/document.xml":"ppt/presentation.xml";
        String mime="application/vnd.openxmlformats-officedocument.";
        String rels="<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">";
        try(var zip=new ZipOutputStream(Files.newOutputStream(path))) {
            var types="<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    +"<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                    +"<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                    +"<Override PartName=\"/"+part+"\" ContentType=\""+mime
                    +(doc?"wordprocessingml.document":"presentationml.presentation")+".main+xml\"/>";
            entry(zip,"_rels/.rels",rels+relation(1,"officeDocument",part)+"</Relationships>");
            if(doc) {
                entry(zip,part,"""
                        <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                        <w:body><w:p><w:r><w:t>甲页 A101</w:t><w:br w:type="page"/><w:t>乙页 B202</w:t></w:r></w:p>
                        <w:sectPr><w:pgSz w:w="11906" w:h="16838"/></w:sectPr></w:body></w:document>
                        """);
            } else {
                entry(zip,part,"""
                        <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                        <p:sldIdLst><p:sldId id="256" r:id="rId1"/><p:sldId id="257" r:id="rId2"/></p:sldIdLst>
                        <p:sldSz cx="9144000" cy="6858000"/><p:notesSz cx="6858000" cy="9144000"/></p:presentation>
                        """);
                entry(zip,"ppt/_rels/presentation.xml.rels",rels+relation(1,"slide","slides/slide1.xml")
                        +relation(2,"slide","slides/slide2.xml")+"</Relationships>");
                for(int i=1;i<=2;i++) {
                    String slide="ppt/slides/slide"+i+".xml";
                    types+="<Override PartName=\"/"+slide+"\" ContentType=\""+mime+"presentationml.slide+xml\"/>";
                    entry(zip,slide,"""
                        <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                            xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                        <p:cSld><p:spTree>
                        <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>
                        <p:sp><p:nvSpPr><p:cNvPr id="2" name="title"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr>
                        <p:spPr><a:xfrm><a:off x="100000" y="100000"/><a:ext cx="5000000" cy="1200000"/></a:xfrm>
                        <a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr>
                        <p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:rPr sz="2400"/><a:t>%s</a:t></a:r></a:p></p:txBody>
                        </p:sp></p:spTree></p:cSld></p:sld>
                        """.formatted(i==1?"甲页 A101":"乙页 B202"));
                }
            }
            entry(zip,"[Content_Types].xml",types+"</Types>");
        }
        return path;
    }

    @ParameterizedTest @ValueSource(strings={"docx","pptx"})
    void packageMatchesExtension(String ext) throws Exception {
        OfficePages.validate(sample(ext),ext);
    }

    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="XINGTU_OFFICE_TEST_IMAGE",matches=".+")
    @ParameterizedTest @ValueSource(strings={"docx","pptx"})
    void realLayoutAndOcrDispatch(String ext) throws Exception {
        var path=sample(ext);
        var renderer=new OfficePages(System.getenv("XINGTU_OFFICE_TEST_IMAGE"));
        try(var pdf=renderer.convert(path,ext)) {
            assertEquals(2,pdf.getNumberOfPages());
            for(int n=1;n<=2;n++) {
                var reader=new PDFTextStripper();
                reader.setStartPage(n);
                reader.setEndPage(n);
                String text=reader.getText(pdf);
                assertTrue(text.contains(n==1?"A101":"B202"));
                assertTrue(text.contains(n==1?"甲":"乙"));
            }
        }
        var ocr=mock(PageOcr.class);
        var json=new com.fasterxml.jackson.databind.ObjectMapper();
        var data=json.createObjectNode();
        data.putArray("regions").addObject().put("text","transcription");
        when(ocr.read(any())).thenReturn(data);
        var pages=new MaterialPages(mock(org.springframework.jdbc.core.JdbcTemplate.class),ocr,json,2);
        org.springframework.test.util.ReflectionTestUtils.setField(pages,"office",renderer);
        var scanned=pages.scan("test",AgentMaterialService.sha256(Files.readAllBytes(path)),path,ext);
        assertEquals(2,scanned.pageCount());
        verify(ocr,times(2)).read(any());
    }
}
