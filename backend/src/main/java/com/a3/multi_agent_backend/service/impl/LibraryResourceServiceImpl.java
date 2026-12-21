package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.service.LibraryResourceService;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
public class LibraryResourceServiceImpl implements LibraryResourceService {

    private static final List<LibraryResource> STATIC_RESOURCES = List.of(
            new LibraryResource(
                    "cn-chapter-physical-layer",
                    "计算机网络第一章与物理层基础题",
                    "chapter",
                    "public",
                    "pdf",
                    List.of("pdf", "docx"),
                    "讯飞知识库",
                    "Quiz-Agent",
                    "2026-06-20",
                    "2026-06-20",
                    "计算机网络",
                    "第一章 概述 / 第二章 物理层",
                    20,
                    "基础",
                    List.of("协议分层", "OSI模型", "香农公式", "编码与调制"),
                    true,
                    "覆盖计算机网络体系结构、性能指标、物理层传输介质和信道极限。"
            ),
            new LibraryResource(
                    "cn-chapter-data-link",
                    "数据链路层专项练习",
                    "chapter",
                    "public",
                    "docx",
                    List.of("pdf", "docx"),
                    "讯飞知识库",
                    "Quiz-Agent",
                    "2026-06-21",
                    "2026-06-21",
                    "计算机网络",
                    "第三章 数据链路层",
                    24,
                    "中等",
                    List.of("差错检测", "CRC", "PPP", "CSMA/CD", "MAC地址"),
                    true,
                    "围绕帧封装、差错检测、以太网和介质访问控制的章节题集。"
            ),
            new LibraryResource(
                    "cn-special-network-layer",
                    "网络层路由与IP地址专项突破",
                    "special",
                    "public",
                    "pdf",
                    List.of("pdf", "docx"),
                    "讯飞知识库",
                    "Quiz-Agent",
                    "2026-06-22",
                    "2026-06-22",
                    "计算机网络",
                    "第四章 网络层",
                    28,
                    "进阶",
                    List.of("IPv4", "子网划分", "CIDR", "路由选择", "ICMP"),
                    true,
                    "重点训练子网划分、最长前缀匹配和路由表转发计算。"
            ),
            new LibraryResource(
                    "cn-special-transport-layer",
                    "TCP可靠传输与拥塞控制练习",
                    "special",
                    "public",
                    "docx",
                    List.of("pdf", "docx"),
                    "讯飞知识库",
                    "Quiz-Agent",
                    "2026-06-23",
                    "2026-06-23",
                    "计算机网络",
                    "第五章 运输层",
                    22,
                    "进阶",
                    List.of("TCP三次握手", "滑动窗口", "超时重传", "拥塞控制"),
                    true,
                    "聚焦 TCP 连接管理、可靠传输机制和拥塞窗口变化题。"
            ),
            new LibraryResource(
                    "cn-paper-midterm",
                    "计算机网络阶段综合测试卷",
                    "paper",
                    "public",
                    "pdf",
                    List.of("pdf", "docx"),
                    "讯飞知识库",
                    "Quiz-Agent",
                    "2026-06-24",
                    "2026-06-24",
                    "计算机网络",
                    "第一章至第五章",
                    35,
                    "综合",
                    List.of("分层体系", "以太网", "IP转发", "TCP", "应用层协议"),
                    true,
                    "用于阶段自测的综合卷，包含选择、填空、计算和简答。"
            ),
            new LibraryResource(
                    "cn-doc-review-outline",
                    "计算机网络核心知识点速查.pdf",
                    "document",
                    "public",
                    "pdf",
                    List.of("pdf"),
                    "讯飞知识库",
                    "Doc-Agent",
                    "2026-06-25",
                    "2026-06-25",
                    "计算机网络",
                    "全章节",
                    null,
                    "复习资料",
                    List.of("体系结构", "IP", "TCP", "DNS", "HTTP"),
                    true,
                    "按章节整理的核心概念、公式、常见计算题入口和易混点。"
            ),
            new LibraryResource(
                    "cn-mine-subnet-mistakes",
                    "子网划分错题巩固题库",
                    "special",
                    "mine",
                    "pdf",
                    List.of("pdf", "docx"),
                    "星图智能体",
                    "Quiz-Agent",
                    "今天",
                    "2026-06-27",
                    "计算机网络",
                    "第四章 网络层",
                    16,
                    "薄弱巩固",
                    List.of("子网掩码", "CIDR", "地址块划分", "广播地址"),
                    true,
                    "根据用户错题生成的子网划分专项练习，重点训练地址范围和可用主机数计算。"
            ),
            new LibraryResource(
                    "cn-mine-tcp-review",
                    "TCP连接管理与拥塞控制个性化题库",
                    "chapter",
                    "mine",
                    "docx",
                    List.of("pdf", "docx"),
                    "星图智能体",
                    "Quiz-Agent",
                    "今天",
                    "2026-06-27",
                    "计算机网络",
                    "第五章 运输层",
                    14,
                    "错题重练",
                    List.of("三次握手", "四次挥手", "慢开始", "拥塞避免"),
                    true,
                    "基于学习笔记和错题薄弱点生成，包含答案、解析和知识点标注。"
            ),
            new LibraryResource(
                    "cn-mine-application-layer",
                    "应用层协议薄弱点训练",
                    "special",
                    "mine",
                    "pdf",
                    List.of("pdf", "docx"),
                    "星图智能体",
                    "Quiz-Agent",
                    "昨天",
                    "2026-06-26",
                    "计算机网络",
                    "第六章 应用层",
                    12,
                    "个性化",
                    List.of("DNS", "HTTP", "Cookie", "SMTP"),
                    true,
                    "根据用户笔记中未掌握的应用层协议细节生成，用于查漏补缺。"
            )
    );

    @Override
    public List<LibraryResource> listResources(String category, String scope, String course, String keyword) {
        String normalizedCategory = normalize(category);
        String normalizedScope = normalize(scope);
        String normalizedCourse = StringUtils.hasText(course) ? course.trim() : "";
        String normalizedKeyword = StringUtils.hasText(keyword) ? keyword.trim().toLowerCase(Locale.ROOT) : "";

        return STATIC_RESOURCES.stream()
                .filter(resource -> !StringUtils.hasText(normalizedCategory)
                        || "all".equals(normalizedCategory)
                        || resource.category().equals(normalizedCategory))
                .filter(resource -> !StringUtils.hasText(normalizedScope)
                        || "all".equals(normalizedScope)
                        || resource.scope().equals(normalizedScope))
                .filter(resource -> !StringUtils.hasText(normalizedCourse)
                        || resource.subject().equals(normalizedCourse))
                .filter(resource -> !StringUtils.hasText(normalizedKeyword)
                        || resource.title().toLowerCase(Locale.ROOT).contains(normalizedKeyword)
                        || resource.subject().toLowerCase(Locale.ROOT).contains(normalizedKeyword)
                        || resource.knowledgePoints().stream()
                        .anyMatch(point -> point.toLowerCase(Locale.ROOT).contains(normalizedKeyword)))
                .toList();
    }

    @Override
    public Optional<LibraryResource> getResource(String resourceId) {
        return STATIC_RESOURCES.stream()
                .filter(resource -> resource.id().equals(resourceId))
                .findFirst();
    }

    @Override
    public byte[] buildDownloadFile(LibraryResource resource, String format) {
        String normalizedFormat = normalizeDownloadFormat(resource, format);
        return switch (normalizedFormat) {
            case "pdf" -> buildPdf(resource);
            case "docx" -> buildDocx(resource);
            case "zip" -> buildZip(resource);
            default -> buildTextPlaceholder(resource, normalizedFormat);
        };
    }

    @Override
    public String buildDownloadFileName(LibraryResource resource, String format) {
        String normalizedFormat = normalizeDownloadFormat(resource, format);
        String title = resource.title();
        int dotIndex = title.lastIndexOf('.');
        if (dotIndex > 0) {
            title = title.substring(0, dotIndex);
        }
        return title + "." + normalizedFormat;
    }

    private String normalize(String value) {
        return StringUtils.hasText(value) ? value.trim().toLowerCase(Locale.ROOT) : "";
    }

    private String normalizeDownloadFormat(LibraryResource resource, String format) {
        String normalizedFormat = normalize(format);
        if (!StringUtils.hasText(normalizedFormat)) {
            normalizedFormat = resource.format();
        }
        if (!Boolean.TRUE.equals(resource.downloadable())
                || !resource.availableFormats().contains(normalizedFormat)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "当前资源暂不支持该格式下载");
        }
        return normalizedFormat;
    }

    private byte[] buildPdf(LibraryResource resource) {
        String content = "BT /F1 18 Tf 72 740 Td (Computer Networks Question Bank) Tj "
                + "0 -34 Td /F1 12 Tf (Title: " + safePdfText(resource.title()) + ") Tj "
                + "0 -22 Td (Source: " + safePdfText(resource.sourceName()) + ") Tj "
                + "0 -22 Td (Subject: " + safePdfText(resource.subject()) + ") Tj "
                + "0 -22 Td (This is a static preview file for the MVP.) Tj ET";
        String stream = "<< /Length " + content.getBytes(StandardCharsets.US_ASCII).length + " >>\nstream\n"
                + content + "\nendstream";
        String[] objects = new String[]{
                "<< /Type /Catalog /Pages 2 0 R >>",
                "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
                "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
                stream
        };

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            out.write("%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII));
            int[] offsets = new int[objects.length + 1];
            for (int i = 0; i < objects.length; i++) {
                offsets[i + 1] = out.size();
                out.write((i + 1 + " 0 obj\n" + objects[i] + "\nendobj\n").getBytes(StandardCharsets.US_ASCII));
            }
            int xrefOffset = out.size();
            out.write(("xref\n0 " + (objects.length + 1) + "\n").getBytes(StandardCharsets.US_ASCII));
            out.write("0000000000 65535 f \n".getBytes(StandardCharsets.US_ASCII));
            for (int i = 1; i < offsets.length; i++) {
                out.write(String.format("%010d 00000 n \n", offsets[i]).getBytes(StandardCharsets.US_ASCII));
            }
            out.write(("trailer\n<< /Size " + (objects.length + 1) + " /Root 1 0 R >>\nstartxref\n"
                    + xrefOffset + "\n%%EOF").getBytes(StandardCharsets.US_ASCII));
            return out.toByteArray();
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "PDF 生成失败");
        }
    }

    private byte[] buildDocx(LibraryResource resource) {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            writeZipEntry(zip, "[Content_Types].xml", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                      <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                      <Default Extension="xml" ContentType="application/xml"/>
                      <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                    </Types>
                    """);
            writeZipEntry(zip, "_rels/.rels", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                    </Relationships>
                    """);
            String documentXml = """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body>
                        %s
                        <w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr>
                      </w:body>
                    </w:document>
                    """.formatted(buildDocxParagraphs(resource));
            writeZipEntry(zip, "word/document.xml", documentXml);
            zip.finish();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "DOCX 生成失败");
        }
    }

    private String buildDocxParagraphs(LibraryResource resource) {
        List<String> lines = List.of(
                resource.title(),
                "来源：" + resource.sourceName() + " / " + resource.agent(),
                "学科：" + resource.subject(),
                "章节：" + resource.chapter(),
                "知识点：" + String.join("、", resource.knowledgePoints()),
                "简介：" + resource.summary(),
                "说明：当前为第一版静态下载文件，后续可替换为讯飞知识库或星图智能体生成内容。"
        );
        return lines.stream()
                .map(line -> "<w:p><w:r><w:t>" + escapeXml(line) + "</w:t></w:r></w:p>")
                .reduce("", String::concat);
    }

    private byte[] buildTextPlaceholder(LibraryResource resource, String format) {
        String content = """
                计算机网络题库静态下载

                标题：%s
                格式：%s
                来源：%s / %s
                简介：%s
                """.formatted(resource.title(), format, resource.sourceName(), resource.agent(), resource.summary());
        return content.getBytes(StandardCharsets.UTF_8);
    }

    private byte[] buildZip(LibraryResource resource) {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            writeZipEntry(zip, "README.txt", """
                    计算机网络题库静态下载

                    标题：%s
                    来源：%s / %s
                    简介：%s

                    当前为第一版静态压缩包，后续可替换为真实实操代码文件。
                    """.formatted(resource.title(), resource.sourceName(), resource.agent(), resource.summary()));
            zip.finish();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "ZIP 生成失败");
        }
    }

    private void writeZipEntry(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private String escapeXml(String value) {
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }

    private String safePdfText(String value) {
        return value.replaceAll("[^\\x20-\\x7E]", "?")
                .replace("\\", "\\\\")
                .replace("(", "\\(")
                .replace(")", "\\)");
    }
}
