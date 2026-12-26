package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

import com.a3.multi_agent_backend.agent.material.AgentMaterialService;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.http.ResponseEntity;

@Service
class NoteExports {
    private final ProjectStore store;
    private final AgentMaterialService materials;
    private final String font;
    NoteExports(ProjectStore store,AgentMaterialService materials,
                @org.springframework.beans.factory.annotation.Value("${agent.v2.note-font:}") String font) {
        this.store=store;
        this.materials=materials;
        this.font=font;
    }

    ResponseEntity<byte[]> download(String user,String id,String format) {
        boolean pdf="pdf".equalsIgnoreCase(format);
        if(!pdf&&!"md".equalsIgnoreCase(format)&&!"markdown".equalsIgnoreCase(format))
            throw new BusinessException(422,"导出支持 Markdown 和 PDF");
        var note=store.db.queryForList("""
            select n.title,n.content,n.record_date,l.source_ref from study_note n
            left join record_link l on l.record_id=CAST(n.note_id AS BINARY) and l.record_type='note'
            where n.user_id=? and n.note_id=?
            """,user,id).stream().findFirst().orElseThrow(()->new BusinessException(404,"笔记不可用"));
        String text="# "+note.get("title")+"\n\n"+note.get("record_date")+"\n\n"+note.get("content");
        // Resolve controlled page references again on every download. Never fetch arbitrary note URLs.
        var images=new LinkedHashMap<String,byte[]>();
        try {
            if(note.get("source_ref")!=null) for(var ref:store.json.readTree(note.get("source_ref").toString())) {
                if(!ref.has("sourceId")||!ref.has("fileRev")||!ref.has("page")) continue;
                String source=required(ref,"sourceId");
                int page=ref.get("page").asInt();
                String caption=source+" · P"+page;
                if(images.containsKey(caption)) continue;
                try {
                    var view=materials.page(user,source,page);
                    if(!view.path("fileRev").equals(ref.get("fileRev"))||!"READY".equals(view.path("state").asText())) continue;
                    images.put(caption,Base64.getDecoder().decode(view.get("preview").asText().split(",",2)[1]));
                } catch(BusinessException unavailable) {
                    if(unavailable.getCode()!=404) throw unavailable;
                }
            }
            byte[] output;
            if(pdf) output=render(text,images);
            else {
                var md=new StringBuilder(text);
                images.forEach((label,bytes)->md.append("\n\n![").append(label).append("](data:image/png;base64,")
                        .append(Base64.getEncoder().encodeToString(bytes)).append(")"));
                output=md.toString().getBytes(StandardCharsets.UTF_8);
            }
            return ResponseEntity.ok().header("Cache-Control","private, no-store")
                    .header("Content-Disposition","attachment; filename=study-note."+(pdf?"pdf":"md"))
                    .header("Content-Type",pdf?"application/pdf":"text/markdown; charset=utf-8").body(output);
        } catch(IOException e) {throw new BusinessException(503,"笔记导出失败，请检查字体配置或稍后重试");}
    }

    byte[] render(String text,Map<String,byte[]> images) throws IOException {
        try(var doc=new PDDocument();var bytes=new ByteArrayOutputStream()) {
            var fonts=new ArrayList<PDType0Font>();
            for(String path:List.of(font,"C:/Windows/Fonts/simhei.ttf","C:/Windows/Fonts/arial.ttf",
                    "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf")) {
                if(!path.isBlank()&&Files.isRegularFile(Path.of(path))) fonts.add(PDType0Font.load(doc,new File(path)));
            }
            if(fonts.isEmpty()) throw new BusinessException(503,"请配置支持中文的 TrueType 字体");
            var page=addPage(doc,fonts.get(0));
            float y=782,x=48;
            for(String line:text.replace("\t","    ").split("\\R",-1)) {
                int size=line.startsWith("# ")?20:line.startsWith("## ")?15:12;
                for(int offset=0;offset<line.length();) {
                    int c=line.codePointAt(offset);
                    offset+=Character.charCount(c);
                    if(Character.isISOControl(c)) continue;
                    String ch=Character.toString(c);
                    PDType0Font face=null;
                    float width=0;
                    for(var f:fonts) {
                        try {width=f.getStringWidth(ch)*size/1000f;face=f;break;}
                        catch(IllegalArgumentException missing) { /* try the next configured font */ }
                    }
                    if(face==null) throw new BusinessException(422,"字体缺少字符 U+"+Integer.toHexString(c));
                    if(x+width>545) {x=48;y-=size+8;}
                    if(y<58) {page.close();page=addPage(doc,fonts.get(0));y=782;x=48;}
                    page.beginText();
                    page.setFont(face,size);
                    page.newLineAtOffset(x,y);
                    page.showText(ch);
                    page.endText();
                    x+=width;
                }
                x=48;
                y-=size+9;
            }
            page.close();
            for(var entry:images.entrySet()) try(var canvas=addPage(doc,fonts.get(0))) {
                var image=PDImageXObject.createFromByteArray(doc,entry.getValue(),"source");
                float scale=Math.min(499f/image.getWidth(),680f/image.getHeight());
                canvas.drawImage(image,48,774-image.getHeight()*scale,image.getWidth()*scale,image.getHeight()*scale);
                canvas.beginText();
                canvas.setFont(fonts.get(0),11);
                canvas.newLineAtOffset(48,72);
                canvas.showText(entry.getKey());
                canvas.endText();
            }
            doc.save(bytes);
            return bytes.toByteArray();
        }
    }
    private static PDPageContentStream addPage(PDDocument doc,PDType0Font font) throws IOException {
        var page=new PDPage(PDRectangle.A4);
        doc.addPage(page);
        var stream=new PDPageContentStream(doc,page);
        stream.beginText();
        stream.setFont(font,10);
        stream.newLineAtOffset(280,30);
        stream.showText("— "+doc.getNumberOfPages()+" —");
        stream.endText();
        return stream;
    }
}
