package com.a3.multi_agent_backend.service;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import org.apache.pdfbox.cos.*;
import org.apache.pdfbox.pdmodel.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/** Produces real documents from the visible questions rather than renaming plain text. */
public final class QuestionSetExporter {
    private QuestionSetExporter() { }

    public static byte[] export(Map<String,Object> detail, String format) {
        List<String> lines=new ArrayList<>();lines.add(String.valueOf(detail.getOrDefault("title","题集")));lines.add("");
        int index=0;
        for(Object item:(List<?>)detail.getOrDefault("questions",List.of())) {
            if(!(item instanceof Map<?,?> q)) continue;
            lines.add((++index)+". "+text(q.get("stem")));
            if(q.get("options") instanceof List<?> options) for(Object option:options) lines.add(text(option));
            lines.add("答案："+text(q.get("answer")));lines.add("解析："+text(q.get("analysis")));lines.add("");
        }
        try {
            return switch(format.toLowerCase(Locale.ROOT)) {
                case "pdf" -> pdf(lines);
                case "docx" -> docx(lines);
                case "txt" -> String.join("\n",lines).getBytes(StandardCharsets.UTF_8);
                default -> throw new BusinessException(ErrorCode.PARAMS_ERROR,"仅支持 PDF、DOCX、TXT 导出");
            };
        } catch(IOException error) { throw new BusinessException(ErrorCode.SYSTEM_ERROR,"题集导出失败"); }
    }

    private static byte[] pdf(List<String> lines) throws IOException {
        try(PDDocument doc=new PDDocument();var bytes=new ByteArrayOutputStream()) {
            // Standard Adobe-GB1 CJK font mapping; no private or system font file is redistributed.
            COSDictionary info=new COSDictionary();info.setString(COSName.REGISTRY,"Adobe");info.setString(COSName.ORDERING,"GB1");info.setInt(COSName.SUPPLEMENT,4);
            COSDictionary cid=new COSDictionary();cid.setItem(COSName.TYPE,COSName.FONT);cid.setItem(COSName.SUBTYPE,COSName.getPDFName("CIDFontType0"));
            cid.setName(COSName.BASE_FONT,"STSong-Light");cid.setItem(COSName.CIDSYSTEMINFO,info);cid.setInt(COSName.DW,1000);
            COSDictionary descriptor=new COSDictionary();descriptor.setName(COSName.TYPE,"FontDescriptor");descriptor.setName(COSName.FONT_NAME,"STSong-Light");descriptor.setInt(COSName.FLAGS,6);
            COSArray bounds=new COSArray();for(int value:new int[]{-250,-254,1150,980})bounds.add(COSInteger.get(value));descriptor.setItem(COSName.FONT_BBOX,bounds);
            descriptor.setInt(COSName.ASCENT,880);descriptor.setInt(COSName.DESCENT,-120);descriptor.setInt(COSName.CAP_HEIGHT,700);descriptor.setInt(COSName.STEM_V,80);cid.setItem(COSName.FONT_DESC,descriptor);
            COSArray descendants=new COSArray();descendants.add(cid);
            COSDictionary font=new COSDictionary();font.setItem(COSName.TYPE,COSName.FONT);font.setName(COSName.SUBTYPE,"Type0");font.setName(COSName.BASE_FONT,"STSong-Light");font.setName(COSName.ENCODING,"UniGB-UCS2-H");font.setItem(COSName.DESCENDANT_FONTS,descendants);
            COSStream unicode=doc.getDocument().createCOSStream();
            try(var out=unicode.createOutputStream()) { out.write("/CIDInit /ProcSet findresource begin 12 dict begin begincmap /CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def /CMapName /Identity-UCS def /CMapType 2 def 1 begincodespacerange <0000> <FFFF> endcodespacerange 1 beginbfrange <0000> <FFFF> <0000> endbfrange endcmap CMapName currentdict /CMap defineresource pop end end".getBytes(StandardCharsets.US_ASCII)); }
            font.setItem(COSName.TO_UNICODE,unicode);
            List<String> wrapped=new ArrayList<>();for(String line:lines) for(String paragraph:line.split("\\R",-1)) {
                int[] points=paragraph.codePoints().toArray();if(points.length==0)wrapped.add("");
                for(int start=0;start<points.length;start+=40)wrapped.add(new String(points,start,Math.min(40,points.length-start)));
            }
            for(int start=0;start<wrapped.size();start+=43) {
                PDPage page=new PDPage(org.apache.pdfbox.pdmodel.common.PDRectangle.A4);doc.addPage(page);
                PDResources resources=new PDResources();COSDictionary fonts=new COSDictionary();fonts.setItem(COSName.getPDFName("F1"),font);resources.getCOSObject().setItem(COSName.FONT,fonts);page.setResources(resources);
                try(PDPageContentStream content=new PDPageContentStream(doc,page)) {
                    content.appendRawCommands("BT /F1 11 Tf 48 790 Td 17 TL\n");
                    for(int line=start;line<Math.min(start+43,wrapped.size());line++) {
                        content.appendRawCommands("<"+HexFormat.of().formatHex(wrapped.get(line).getBytes(StandardCharsets.UTF_16BE))+"> Tj T*\n");
                    }
                    content.appendRawCommands("ET\n");
                }
            }
            doc.save(bytes);return bytes.toByteArray();
        }
    }

    private static byte[] docx(List<String> lines) throws IOException {
        try(var bytes=new ByteArrayOutputStream();var zip=new ZipOutputStream(bytes)) {
            entry(zip,"[Content_Types].xml","<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>");
            entry(zip,"_rels/.rels","<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>");
            StringBuilder xml=new StringBuilder("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>");
            for(String line:lines)xml.append("<w:p><w:r><w:t xml:space=\"preserve\">").append(line.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")).append("</w:t></w:r></w:p>");
            xml.append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/></w:sectPr></w:body></w:document>");entry(zip,"word/document.xml",xml.toString());zip.finish();return bytes.toByteArray();
        }
    }
    private static void entry(ZipOutputStream zip,String name,String text) throws IOException {zip.putNextEntry(new ZipEntry(name));zip.write(text.getBytes(StandardCharsets.UTF_8));zip.closeEntry();}
    private static String text(Object value){return value==null?"":String.valueOf(value);}
}
