package com.a3.multi_agent_backend.agent.material;

import java.io.*;
import com.a3.multi_agent_backend.common.BusinessException;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import java.nio.file.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

@Service
class MaterialPages {
    @org.springframework.beans.factory.annotation.Autowired private OfficePages office;
    private final JdbcTemplate db;
    private final PageOcr ocr;
    private final ObjectMapper json;
    private final int maxPages;
    MaterialPages(JdbcTemplate db,PageOcr ocr,ObjectMapper json,
                  @org.springframework.beans.factory.annotation.Value("${agent.material.max-pages:120}") int maxPages) {
        this.db=db;
        this.ocr=ocr;
        this.json=json;
        this.maxPages=maxPages;
    }

    List<AgentMaterialExtractor.Unit> read(String id,String checksum,Path file,String ext) {
        return scan(id,checksum,file,ext).units();
    }

    record Scan(List<AgentMaterialExtractor.Unit> units,int pageCount,boolean hasHomework) {
        AgentMaterialExtractor.Extraction segment(AgentMaterialExtractor extractor,boolean slides) {
            if(hasHomework&&units.stream().allMatch(u->u.text().isBlank()))
                return new AgentMaterialExtractor.Extraction(List.of(),0,pageCount);
            var result=extractor.segment(units,slides);
            return new AgentMaterialExtractor.Extraction(result.segments(),result.charCount(),pageCount);
        }
    }

    private PDDocument open(Path file,String ext) throws IOException {
        if(ext.equals("pdf")) return Loader.loadPDF(file.toFile());
        return OfficePages.EXT.contains(ext)?office.convert(file,ext):null;
    }

    byte[] preview(Path file,String ext,int page,String checksum) throws IOException {
        if(!checksum.equals(AgentMaterialService.sha256(Files.readAllBytes(file)))) throw new IOException();
        if(TextPages.EXT.contains(ext)) return png(new TextPages(file,maxPages).render(page));
        try(var doc=open(file,ext)) {
            if(page<1||page>(doc==null?1:doc.getNumberOfPages())) throw new IOException();
            return png(doc==null?image(file,ext):render(doc,page));
        }
    }

    Scan scan(String id,String checksum,Path file,String ext) {
        try {
            if(!checksum.equals(AgentMaterialService.sha256(Files.readAllBytes(file)))) throw new IOException();
            var text=TextPages.EXT.contains(ext)?new TextPages(file,maxPages):null;
            try(var doc=open(file,ext)) {
                if(doc!=null&&doc.isEncrypted()) throw new MaterialException(MaterialFailure.ENCRYPTED_PDF);
                int count=text!=null?text.count():doc==null?1:doc.getNumberOfPages();
                if(count>maxPages) throw new MaterialException(MaterialFailure.PAGE_LIMIT);
                boolean nativeText=ext.equals("pdf") && DocumentClassifier.nativeText(doc);
                var units=new ArrayList<AgentMaterialExtractor.Unit>();
                var stripper=new PDFTextStripper();
                boolean failed=false,review=false,homework=false;
                for(int i=1;i<=count;i++) {
                    var cached=db.queryForList("select regions from material_page where material_id=? and file_rev=? and page_no=? and state in ('READY','REVIEW','EXCLUDED')",
                            String.class,id,checksum,i);
                    String route=nativeText?"TEXT":"OCR";
                    ObjectNode data=json.createObjectNode().put("page",i).put("pageCount",count);
                    try {
                        if(!cached.isEmpty()) {
                            data=(ObjectNode)json.readTree(cached.get(0));
                            if(data.path("excludedByOwner").asBoolean()) continue;
                        }
                        else if(nativeText) {
                            stripper.setStartPage(i);
                            stripper.setEndPage(i);
                            var region=data.putArray("regions").addObject().put("region",1).put("blockType","text")
                                    .put("text",stripper.getText(doc)).put("confidence",1);
                            region.putArray("bbox").add(0).add(0).add(1).add(1);
                        } else {
                            BufferedImage page=text!=null?text.render(i):doc==null?image(file,ext):render(doc,i);
                            data.setAll(ocr.read(png(page)));
                            if(text!=null) {
                                var transcript=new StringBuilder();
                                for(var region:data.path("regions")) transcript.append(region.path("text").asText());
                                if(!text.matches(i,transcript.toString())) data.put("reviewRequired",true);
                            }
                            data.put("width",page.getWidth()).put("height",page.getHeight());
                        }
                    } catch(MaterialException ex) {
                        if(ex.failure()!=MaterialFailure.OCR_FAILED) throw ex;
                        failed=true;
                        save(id,checksum,i,route,"FAILED",data);
                        continue;
                    } catch(com.a3.multi_agent_backend.common.BusinessException ex) {
                        save(id,checksum,i,route,"FAILED",data);
                        failed=true;
                        continue;
                    }
                    if(cached.isEmpty()) {
                        data.remove("excludedByOwner");
                        data.put("page",i).put("pageCount",count).put("parseVersion",2);
                    }
                    boolean uncertain=data.path("reviewRequired").asBoolean();
                    if(uncertain&&cached.isEmpty()) data.put("reviewId",UUID.randomUUID().toString());
                    if(cached.isEmpty()) save(id,checksum,i,route,uncertain?"REVIEW":"READY",data);
                    review|=uncertain;
                    if(!uncertain) for(var region:data.path("regions"))
                        if("homework".equals(region.path("blockType").asText())) homework=true;
                        else
                            units.add(new AgentMaterialExtractor.Unit(i,null,region.path("text").asText()));
                }
                if(failed||review) throw new MaterialException(failed?MaterialFailure.OCR_FAILED:MaterialFailure.REVIEW_REQUIRED);
                return new Scan(units,count,homework);
            }
        } catch(org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException e) {
            throw new MaterialException(MaterialFailure.ENCRYPTED_PDF,e);
        } catch(IOException e) {throw new MaterialException(MaterialFailure.CORRUPT_FILE,e);}
    }

    private void save(String id,String hash,int page,String route,String state,ObjectNode data) {
        if(state.equals("FAILED")) data.put("reviewId",UUID.randomUUID().toString());
        db.update("""
                insert into material_page values(?,?,?,?,?,?)
                on duplicate key update route=values(route),state=values(state),regions=values(regions)
                """,id,hash,page,route,state,data.toString());
    }

    ObjectNode confirm(String owner,String id,int page,JsonNode input) {
        var data=page(owner,id,page);
        String rev=data.path("fileRev").asText();
        String state=data.path("state").asText();
        boolean exclude=input.path("exclude").isBoolean()&&input.get("exclude").booleanValue();
        if(!(state.equals("REVIEW")||exclude&&state.equals("FAILED"))||!rev.equals(input.path("fileRev").asText())
                ||!data.path("reviewId").isTextual()||!data.get("reviewId").equals(input.path("reviewId")))
            throw new BusinessException(409,"页面版本或核对状态已变化，请刷新");
        if(!exclude) correct(data,input);
        else data.put("excludedByOwner",true);
        String next=exclude?"EXCLUDED":"READY";
        data.put("reviewRequired",false).put("state",next);
        int changed=db.update("""
                update material_page p join agent_material a on a.id=CAST(p.material_id AS BINARY) and a.checksum=CAST(p.file_rev AS BINARY)
                set p.regions=?,p.state=?
                where a.user_id=? and a.id=? and a.status='FAILED' and a.superseded_by is null
                and p.file_rev=? and p.page_no=? and p.state=?
                and json_unquote(json_extract(p.regions,'$.reviewId'))=?
                """,data.toString(),next,owner,id,rev,page,state,input.path("reviewId").asText());
        if(changed!=1) throw new BusinessException(409,"请刷新资料后再核对");
        return json.createObjectNode().put("sourceId",id).put("page",page).put("state",next).put("retryRequired",true);
    }

    private void correct(ObjectNode data,JsonNode input) {
        var regions=data.path("regions");
        var texts=input.path("texts");
        if(!texts.isArray()||texts.size()!=regions.size()||texts.isEmpty())
            throw new BusinessException(422,"请按原顺序核对每个区域");
        data.set("originalRegions",regions.deepCopy());
        for(int i=0;i<regions.size();i++) {
            var text=texts.get(i);
            if(!text.isTextual()||text.asText().isBlank()||text.asText().length()>32000)
                throw new BusinessException(422,"核对文字为空或过长");
            var region=(ObjectNode)regions.get(i);
            if(!text.equals(region.get("text"))) region.remove(List.of("formulaLatex","tableCells","relation"));
            region.put("text",text.asText()).put("verifiedByOwner",true).put("unreadable",false);
        }
    }

    ObjectNode progress(String id,String rev) {
        var result=json.createObjectNode();
        for(String key:List.of("READY","EXCLUDED","REVIEW","FAILED")) result.putArray(key);
        db.query("""
                select page_no,state,json_extract(regions,'$.pageCount') from material_page
                where material_id=? and file_rev=? order by page_no
                """,(org.springframework.jdbc.core.RowCallbackHandler)r->{
            result.put("pageCount",r.getInt(3));
            result.withArray(r.getString(2)).add(r.getInt(1));
        },id,rev);
        return result.put("completedPages",result.path("READY").size());
    }

    ObjectNode page(String owner,String id,int page) {
        return db.query("""
            select p.regions,p.route,p.state,p.file_rev from material_page p join agent_material a
            on a.id=CAST(p.material_id AS BINARY) and a.checksum=CAST(p.file_rev AS BINARY)
            where a.user_id=? and a.id=? and a.status in ('READY','FAILED','PROCESSING') and p.page_no=?
            """,(r,i)->{
            try {
                return ((ObjectNode)json.readTree(r.getString(1))).put("route",r.getString(2)).put("state",r.getString(3))
                        .put("fileRev",r.getString(4)).put("sourceId",id);
            } catch(IOException ex) { throw new IllegalStateException(ex); }
        },owner,id,page).stream().findFirst().orElseThrow(()->new com.a3.multi_agent_backend.common.BusinessException(404,"原页不可用"));
    }

    static BufferedImage render(PDDocument doc,int page) throws IOException {
        var box=doc.getPage(page-1).getCropBox();
        float max=Math.max(box.getWidth(),box.getHeight());
        if(!(max>0&&max<50000)) throw new IOException();
        return new PDFRenderer(doc).renderImage(page-1,Math.min(3f,2000/max));
    }
    static BufferedImage image(Path path,String ext) throws IOException {
        if(!Set.of("jpg","jpeg","png","webp").contains(ext)) throw new MaterialException(MaterialFailure.RENDER_REQUIRED);
        try(var stream=ImageIO.createImageInputStream(path.toFile())) {
            var readers=ImageIO.getImageReaders(stream);
            if(!readers.hasNext()) throw new IOException();
            var reader=readers.next();
            try {
                reader.setInput(stream);
                if((long)reader.getWidth(0)*reader.getHeight(0)>16000000) throw new MaterialException(MaterialFailure.FILE_TOO_LARGE);
                return reader.read(0);
            } finally {reader.dispose();}
        }
    }
    static byte[] png(BufferedImage page) throws IOException {
        var bytes=new ByteArrayOutputStream();
        ImageIO.write(page,"png",bytes);
        if(bytes.size()>12000000) throw new MaterialException(MaterialFailure.FILE_TOO_LARGE);
        return bytes.toByteArray();
    }
}
