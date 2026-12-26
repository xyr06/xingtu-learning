package com.a3.multi_agent_backend.agent.material;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** 确定性抽取：不依赖模型和 Key，失败类别稳定可复现。 */
class AgentMaterialExtractorTest {
    private final AgentMaterialExtractor extractor = new AgentMaterialExtractor(60, 400, 200, 300_000);

    @Test
    void plainTextIsSegmentedDeterministically(@TempDir Path dir) throws Exception {
        Path file = write(dir, "notes.txt", """
                传输层负责端到端的数据传输。TCP 提供面向连接的可靠传输。
                网络层负责路由与转发。IP 协议提供无连接的分组传输。

                应用层包含 HTTP、DNS 等协议。
                """);
        var extraction = extractor.extract(file, "txt");
        assertTrue(extraction.segments().size() >= 2);
        assertEquals(1, extraction.segments().get(0).seq());
        assertNull(extraction.segments().get(0).pageNo());
        assertTrue(extraction.segments().get(0).locator().startsWith("片段 1"));
        assertTrue(extraction.charCount() > 0);
        var repeated = extractor.extract(file, "txt");
        assertEquals(extraction.segments(), repeated.segments(), "同一文件两次抽取必须一致");
    }

    @Test
    void markdownHeadingsBecomeLocators(@TempDir Path dir) throws Exception {
        Path file = write(dir, "tcp.md", """
                # 传输层

                TCP 三次握手用于建立可靠连接。

                ## 拥塞控制

                慢启动阶段窗口指数增长。
                """);
        var extraction = extractor.extract(file, "md");
        assertTrue(extraction.segments().stream().anyMatch(segment -> "传输层".equals(segment.heading())));
        assertTrue(extraction.segments().stream().anyMatch(segment -> segment.locator().contains("《传输层》")));
        assertTrue(extraction.segments().stream().anyMatch(segment -> "拥塞控制".equals(segment.heading())));
    }

    @Test
    void gb18030TextIsDecodedWithoutLoss(@TempDir Path dir) throws Exception {
        String content = "子网掩码用于区分网络号与主机号。";
        Path file = dir.resolve("gbk.txt");
        Files.write(file, content.getBytes(Charset.forName("GB18030")));
        var extraction = extractor.extract(file, "txt");
        assertTrue(extraction.segments().get(0).text().contains("子网掩码"));
    }

    @Test
    void docxTextAndPageBreaksArePreserved(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("notes.docx");
        Files.write(file, docx("""
                <w:p><w:r><w:t>第一章 概述</w:t></w:r></w:p>
                <w:p><w:r><w:t>网络协议采用分层设计。</w:t></w:r></w:p>
                <w:p><w:r><w:br w:type="page"/><w:t>第二章 传输层</w:t></w:r></w:p>
                <w:p><w:r><w:t>TCP 使用滑动窗口进行流量控制。</w:t></w:r></w:p>
                """));
        var extraction = extractor.extract(file, "docx");
        assertEquals(2, extraction.pageCount());
        assertTrue(extraction.segments().stream().anyMatch(segment -> segment.locator().startsWith("第 1 页")));
        assertTrue(extraction.segments().stream().anyMatch(segment -> segment.locator().startsWith("第 2 页")));
        assertTrue(extraction.segments().stream().anyMatch(segment -> segment.text().contains("滑动窗口")));
    }

    @Test
    void pdfKeepsPageNumbers(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("tcp.pdf");
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            addTextPage(pdf, "TCP uses a three way handshake.");
            addTextPage(pdf, "Congestion control adapts the window size.");
            pdf.save(out);
            Files.write(file, out.toByteArray());
        }
        var extraction = extractor.extract(file, "pdf");
        assertEquals(2, extraction.pageCount());
        assertTrue(extraction.segments().get(0).locator().startsWith("第 1 页 · 片段 1"));
        assertTrue(extraction.segments().stream().anyMatch(segment -> segment.locator().startsWith("第 2 页")));
    }

    @Test
    void pptxUsesPresentationOrderAndCountsSlidesWithoutExtractableText(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("slides.pptx");
        try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
            put(zip, "ppt/presentation.xml", """
                <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                    xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                    <p:sldIdLst><p:sldId id="256" r:id="rId2"/><p:sldId id="257" r:id="rId1"/></p:sldIdLst>
                </p:presentation>
                """);
            put(zip, "ppt/_rels/presentation.xml.rels", """
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide1.xml"/>
                  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide2.xml"/>
                </Relationships>
                """);
            put(zip, "ppt/slides/slide1.xml", "<slide/>");
            put(zip, "ppt/slides/slide2.xml", """
                <slide xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <a:p><a:r><a:t>示例流程与证据</a:t></a:r></a:p>
                </slide>
                """);
        }
        var extraction = extractor.extract(file, "pptx");
        assertEquals(2, extraction.pageCount());
        assertEquals(1, extraction.segments().size());
        assertEquals(1, extraction.segments().get(0).pageNo());
        assertTrue(extraction.segments().get(0).locator().contains("第 1 张幻灯片"));
        assertEquals("示例流程与证据", extraction.segments().get(0).text());
    }

    private static void put(ZipOutputStream zip, String name, String xml) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(xml.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    @Test
    void encryptedPdfIsRejectedWithStableCode(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("locked.pdf");
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            addTextPage(pdf, "Secret content");
            pdf.protect(new StandardProtectionPolicy("owner-pass", "user-pass", new AccessPermission()));
            pdf.save(out);
            Files.write(file, out.toByteArray());
        }
        MaterialException failure = assertThrows(MaterialException.class, () -> extractor.extract(file, "pdf"));
        assertEquals(MaterialFailure.ENCRYPTED_PDF, failure.failure());
    }

    @Test
    void scannedPdfWithoutTextReportsOcrGap(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("scan.pdf");
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage());
            pdf.save(out);
            Files.write(file, out.toByteArray());
        }
        MaterialException failure = assertThrows(MaterialException.class, () -> extractor.extract(file, "pdf"));
        assertEquals(MaterialFailure.NO_TEXT_FOUND, failure.failure());
        assertTrue(failure.getMessage().contains("OCR"));
    }

    @Test
    void unsupportedAndCorruptFilesAreClassified(@TempDir Path dir) throws Exception {
        Path doc = write(dir, "legacy.doc", "old word");
        assertEquals(MaterialFailure.UNSUPPORTED_TYPE,
                assertThrows(MaterialException.class, () -> extractor.extract(doc, "doc")).failure());

        Path broken = dir.resolve("broken.docx");
        Files.write(broken, new byte[]{1, 2, 3, 4});
        assertEquals(MaterialFailure.CORRUPT_FILE,
                assertThrows(MaterialException.class, () -> extractor.extract(broken, "docx")).failure());

        Path empty = dir.resolve("empty.txt");
        Files.write(empty, new byte[0]);
        assertEquals(MaterialFailure.NO_TEXT_FOUND,
                assertThrows(MaterialException.class, () -> extractor.extract(empty, "txt")).failure());
    }

    @Test
    void pageAndSegmentLimitsAreEnforced(@TempDir Path dir) throws Exception {
        Path pdf = dir.resolve("long.pdf");
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            addTextPage(document, "Page one");
            addTextPage(document, "Page two");
            document.save(out);
            Files.write(pdf, out.toByteArray());
        }
        AgentMaterialExtractor singlePage = new AgentMaterialExtractor(1, 400, 200, 300_000);
        assertEquals(MaterialFailure.PAGE_LIMIT,
                assertThrows(MaterialException.class, () -> singlePage.extract(pdf, "pdf")).failure());

        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            many.append("第").append(i).append("段内容用于触发片段上限检查。\n\n");
        }
        Path text = write(dir, "many.txt", many.toString());
        AgentMaterialExtractor singleSegment = new AgentMaterialExtractor(60, 1, 200, 300_000);
        assertEquals(MaterialFailure.SEGMENT_LIMIT,
                assertThrows(MaterialException.class, () -> singleSegment.extract(text, "txt")).failure());
    }

    @Test
    void segmentsNeverExceedConfiguredLength(@TempDir Path dir) throws Exception {
        StringBuilder content = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            content.append("这条句子用于验证片段长度上限的行为是否稳定。");
        }
        Path file = write(dir, "long-line.txt", content.toString());
        var extraction = extractor.extract(file, "txt");
        List<AgentMaterialExtractor.Segment> segments = extraction.segments();
        assertTrue(segments.size() > 1);
        assertTrue(segments.stream().allMatch(segment -> segment.text().length() <= 200));
    }

    private static Path write(Path dir, String name, String content) throws Exception {
        Path file = dir.resolve(name);
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    /** DOCX 必须是真实 ZIP 包，否则抽取器会按损坏文件归类。 */
    private static byte[] docx(String body) throws Exception {
        String xml = "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>"
                + body + "</w:body></w:document>";
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write(xml.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.finish();
            return bytes.toByteArray();
        }
    }

    private static void addTextPage(PDDocument document, String text) throws Exception {
        PDPage page = new PDPage();
        document.addPage(page);
        try (PDPageContentStream content = new PDPageContentStream(document, page)) {
            content.beginText();
            content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
            content.newLineAtOffset(40, 700);
            content.showText(text);
            content.endText();
        }
    }
}
