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
class LessonSelection {
    private final ProjectStore store;
    private final EvidenceIndex evidence;

    LessonSelection(ProjectStore store,EvidenceIndex evidence) {
        this.store=store;
        this.evidence=evidence;
    }

    ObjectNode resolve(String owner,ObjectNode p,JsonNode ref) {
        if(!required(p,"projectId").equals(required(ref,"projectId"))) throw new BusinessException(404,"项目不可用");
        String uid=required(ref,"unitId");
        var unit=UnitAuthor.unit(p,uid);
        var day=StudyEvents.day(p,required(unit,"dayId"));
        if(ref.hasNonNull("dayId")&&!ref.get("dayId").equals(day.get("dayId"))) throw new BusinessException(404,"日期不匹配");
        long rev=p.path("planRev").asLong();
        if(ref.has("unitRev")&&ref.path("unitRev").asLong(-1)!=rev) throw conflict("SELECTION_INVALID","讲义版本已变化，请重新选取段落");
        var snapshots=store.db.queryForList("select blocks_json from lesson_snapshot where unit_id=? and rev=?",String.class,uid,rev);
        if(snapshots.isEmpty()) throw new BusinessException(404,"讲解尚未就绪");
        String bid=required(ref,"blockId");
        for(var block:evidence.visibleBlocks(owner,store.parse(snapshots.get(0)))) {
            if(!bid.equals(block.path("id").asText())||block.path("sourceUnavailable").asBoolean()) continue;
            var selection=obj();
            selection.set("block",block);
            selection.set("unit",unit);
            if(ref.hasNonNull("quote")) {
                String quote=requiredText(ref,"quote",4000);
                if(!block.at("/body/text").asText().contains(quote)) throw conflict("SELECTION_INVALID","选中文字与当前段落不符");
                selection.put("quote",quote);
            }
            if(ref.hasNonNull("selectedCell")) {
                var cell=ref.get("selectedCell");
                if(cell.toString().length()>1024) throw new BusinessException(422,"选区过大");
                selection.set("selectedCell",cell);
            }
            return selection;
        }
        throw new BusinessException(404,"选区不可用",Map.of("reason","SELECTION_INVALID","recovery","STOP"));
    }

    ObjectNode references(ObjectNode p,JsonNode selection) {
        return evidence.forLesson(p,selection.path("unit"));
    }

    void verifyReferences(ObjectNode p,JsonNode selection,JsonNode receipt) {
        if(receipt.has("referenceDigest")&&!hash(references(p,selection)).equals(receipt.path("referenceDigest").asText()))
            throw conflict("SELECTION_INVALID","关联资料已变更，请重新选取段落");
    }

    void redact(String owner,ObjectNode p,ObjectNode turn) {
        if(!turn.hasNonNull("contextRef")) return;
        try {
            verifyReferences(p,resolve(owner,p,turn.get("contextRef")),turn);
        } catch(BusinessException revoked) {
            turn.remove("contextRef");
            turn.put("sourceUnavailable",true).put("assistant","原选区已不可用，相关答复已隐藏。");
        }
    }
}
