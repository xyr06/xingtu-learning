package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

/** OCR is untrusted evidence. Only the file references and the digest survive the turn. */
@Service
class ChatAttachments {
    private final AnswerAttachments attachments;
    ChatAttachments(AnswerAttachments attachments) {this.attachments=attachments;}

    ObjectNode inspect(String owner,ObjectNode input,boolean lock) {
        JsonNode ids=input.path("attachmentIds");
        if(ids.isMissingNode()||ids.isNull()||ids.isArray()&&ids.isEmpty()) return null;
        return attachments.inspect(owner,"chat",ids,lock);
    }

    static ObjectNode context(ObjectNode input,ObjectNode attachment,ObjectNode context) {
        if(attachment==null) return input;
        var guardInput=input.deepCopy();
        var text=new StringBuilder(input.path("content").asText());
        var pages=context.putArray("attachmentPages");
        for(var raw:attachment.get("pages")) {
            int index=0;
            for(var id:input.get("attachmentIds")) {
                index++;
                if(id.equals(raw.get("sourceId"))) break;
            }
            var page=pages.addObject().put("file",index).put("page",raw.get("page").asInt());
            var lines=page.putArray("lines");
            for(var region:raw.path("regions")) {
                String line=region.path("text").asText("").strip();
                if(!line.isEmpty()) {
                    lines.add(line);
                    text.append('\n').append(line);
                }
            }
            if(lines.isEmpty()) throw new BusinessException(422,"附件页面没有可核对的文字，请重新上传");
        }
        return guardInput.put("content",text.toString());
    }

    void bind(String owner,ObjectNode input,ObjectNode preview,ObjectNode turn,ObjectNode receipt) {
        if(preview==null) return;
        var digest=preview.get("attachmentHash");
        if(!digest.equals(inspect(owner,input,true).get("attachmentHash"))) throw changed();
        turn.set("attachmentIds",input.get("attachmentIds"));
        turn.set("attachmentHash",digest);
        receipt.set("attachmentHash",digest);
    }

    void verify(String owner,ObjectNode input,ObjectNode receipt) {
        var preview=inspect(owner,input,false);
        if(preview!=null&&!preview.get("attachmentHash").equals(receipt.get("attachmentHash"))) throw changed();
        receipt.remove("attachmentHash");
    }

    void redact(String owner,ObjectNode turn) {
        if(!turn.has("attachmentIds")) return;
        try {
            verify(owner,turn,turn);
        } catch(BusinessException revoked) {
            turn.remove(List.of("attachmentIds","attachmentHash"));
            turn.put("sourceUnavailable",true).put("assistant","附件已变更或不可用，相关答复已隐藏。");
        }
    }

    private static BusinessException changed() {
        return new BusinessException(409,"附件内容已变更，请重新核对后提问");
    }
}
