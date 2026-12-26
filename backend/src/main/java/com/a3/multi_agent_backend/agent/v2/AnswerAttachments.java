package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;


@Service
class AnswerAttachments {
    private final ProjectStore store;
    AnswerAttachments(ProjectStore store) {this.store=store;}

    ObjectNode inspect(String user,String practice,JsonNode ids,boolean lock) {
        if(!ids.isArray()||ids.isEmpty()||ids.size()>8) throw new BusinessException(422,"请核对作答附件数量");
        var preview=obj().put("practiceId",practice);
        var pages=preview.putArray("pages");
        var sources=preview.putArray("sources");
        Set<String> unique=new HashSet<>();
        int count=0;
        for(var file:ids) {
            String id=file.asText("");
            if(!file.isTextual()||id.isBlank()||id.length()>40||!unique.add(id)) throw new BusinessException(422,"附件编号重复或无效");
            var data=store.db.query("""
                    select checksum,status,page_count from agent_material where id=? and user_id=?
                    and status in ('READY','FAILED','PROCESSING') and superseded_by is null
                    """+(lock?" for update":""),(r,i)->obj().put("sourceId",id).put("fileRev",r.getString(1))
                    .put("status",r.getString(2)).put("count",r.getInt(3)),id,user)
                    .stream().findFirst().orElseThrow(()->new BusinessException(404,"作答附件不可用"));
            var rev=required(data,"fileRev");
            sources.add(data);
            var rows=store.db.query("""
                    select page_no,state,regions from material_page where material_id=? and file_rev=? order by page_no limit 25
                    """,(r,i)->{
                var page=obj().put("sourceId",id).put("fileRev",rev).put("page",r.getInt(1)).put("state",r.getString(2));
                page.set("regions",store.parse(r.getString(3)).path("regions"));
                return page;
            },id,rev);
            if(rows.size()>24||pages.size()+rows.size()>24) throw new BusinessException(422,"请分批提供作答页面，单次最多24页");
            var blocked=obj().putArray("blocked");
            for(var page:rows) {
                if(!"READY".equals(page.path("state").asText())) blocked.add(page.get("page"));
                for(var region:page.path("regions")) {
                    if(region.path("unreadable").asBoolean()) blocked.add(page.get("page"));
                    count+=region.path("text").asText("").length();
                    if(count>32000) throw new BusinessException(422,"请缩小作答范围");
                }
                pages.add(page);
            }
            if(!"READY".equals(data.get("status").asText())||rows.isEmpty()||rows.size()!=data.get("count").asInt()||!blocked.isEmpty())
                throw new BusinessException(422,"作答页未完整识别，请先核对原页或重拍，未计分",
                        Map.of("sourceId",id,"blockedPages",blocked,"reviewRequired",true));
        }
        if(count==0) throw new BusinessException(422,"没有可核对的作答文字，请重拍");
        return preview.put("attachmentHash",hash(preview));
    }

    void prepare(String user,String practice,ObjectNode body,ObjectNode state) {
        var preview=inspect(user,practice,body.get("attachmentIds"),false);
        if(!preview.get("attachmentHash").equals(body.path("attachmentHash")))
            throw new BusinessException(422,"请核对识别内容后再提交，未计分",Map.of("reviewRequired",true,"preview",preview));
        if(!body.hasNonNull("answer")&&!body.hasNonNull("answers"))
            throw new BusinessException(422,"请按题确认作答内容");
        state.set("attachmentIds",body.get("attachmentIds"));
        state.set("attachmentHash",preview.get("attachmentHash"));
        state.set("attachmentSources",preview.get("sources"));
    }

    void verify(String user,String practice,ObjectNode state) {
        if(!state.has("attachmentIds")) return;
        var current=inspect(user,practice,state.get("attachmentIds"),true);
        if(!current.get("attachmentHash").equals(state.path("attachmentHash")))
            throw new BusinessException(409,"作答附件已变更，请重新核对");
    }
}
