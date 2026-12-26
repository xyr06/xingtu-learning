package com.a3.multi_agent_backend.agent.v2;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.obj;

/** Build short, source-linked excerpts on read so deleted conversations never reappear in a cached digest. */
final class TurnMemory {
    private TurnMemory() {}

    static ArrayNode history(ProjectStore store,String owner,String session,ObjectNode project) {
        var rows=store.db.query("""
                select turn_json from project_turn where owner_id=? and session_id=? order by rev desc limit 30
                """,(r,i)->store.parse(r.getString(1)),owner,session);
        Collections.reverse(rows);
        int boundary=Math.max(0,rows.size()-6);
        var recent=project.putArray("history");
        for(int i=boundary;i<rows.size();i++) recent.add(rows.get(i));
        var older=obj().putArray("earlier");
        for(int i=0;i<boundary;i++) {
            var turn=rows.get(i);
            if(turn.has("attachmentIds")||turn.has("contextRef")||turn.has("sourceUnavailable")) continue;
            var excerpt=older.addObject().put("messageId",turn.path("id").asText());
            String text=turn.path("user").asText();
            excerpt.put("userExcerpt",clip(text,120));
            if(turn.hasNonNull("topicId")) excerpt.set("topicId",turn.get("topicId"));
            if(turn.hasNonNull("action")) excerpt.set("action",turn.get("action"));
        }
        return older;
    }

    private static String clip(String text,int size) {
        if(text.codePointCount(0,text.length())<=size) return text;
        return text.substring(0,text.offsetByCodePoints(0,size/2))+"…"
                +text.substring(text.offsetByCodePoints(text.length(),-size/2));
    }
}
