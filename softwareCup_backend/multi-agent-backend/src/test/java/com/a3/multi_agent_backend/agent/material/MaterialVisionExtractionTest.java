package com.a3.multi_agent_backend.agent.material;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;
import java.nio.file.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class MaterialVisionExtractionTest {
    @Test void scannedPdfUsesMaterialAgentAndKeepsPageLocations(@TempDir Path dir) throws Exception {
        var parser=mock(MaterialParsingAgent.class);
        when(parser.supportsVision()).thenReturn(true);
        when(parser.readImage(any(byte[].class),eq("image/png"))).thenReturn("Document OCR first page. ".repeat(10),"Document OCR second page. ".repeat(10));
        var extractor=new AgentMaterialExtractor(5,50,1000,10000);
        ReflectionTestUtils.setField(extractor,"parsingAgent",parser);
        Path file=dir.resolve("scan.pdf");
        try(var pdf=new PDDocument()) {pdf.addPage(new PDPage());pdf.addPage(new PDPage());pdf.save(file.toFile());}
        var extraction=extractor.extract(file,"pdf");
        assertThat(extraction.pageCount()).isEqualTo(2);
        assertThat(extraction.segments()).extracting(AgentMaterialExtractor.Segment::pageNo).contains(1,2);
        assertThat(extraction.segments().get(0).text()).contains("first page");
        verify(parser,times(2)).readImage(any(byte[].class),eq("image/png"));
    }
    @Test void unsupportedVisionRejectsImageWithoutCallingModel(@TempDir Path dir) throws Exception {
        var parser=mock(MaterialParsingAgent.class);
        when(parser.supportsVision()).thenReturn(false);
        var extractor=new AgentMaterialExtractor(5,50,1000,10000);
        ReflectionTestUtils.setField(extractor,"parsingAgent",parser);
        Path file=dir.resolve("private.png");Files.write(file,new byte[]{1,2,3});
        assertThatThrownBy(()->extractor.extract(file,"png")).isInstanceOf(MaterialException.class)
                .hasMessageContaining("更换支持视觉");
        verify(parser,never()).readImage(any(byte[].class),anyString());
    }
}
