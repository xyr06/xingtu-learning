package com.a3.multi_agent_backend.agent.v2;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.DateTimeException;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.obj;

final class ProfileSuggestion {
    private ProfileSuggestion() {}

    static ObjectNode answer(ObjectNode state,ObjectNode decision,ObjectNode input) {
        var result=obj().put("action","answer").put("message",decision.path("answer").asText());
        if(!decision.hasNonNull("proposedPatch")||input.has("contextRef")||input.has("attachmentIds")
                ||!"PROFILE_REVIEW".equals(state.path("status").asText())
                ||!"profile".equals(state.at("/pending/kind").asText())) return result;
        var suggestion=validate(state,decision.get("proposedPatch"),input.path("content").asText());
        if(suggestion==null)
            return result.put("message",result.path("message").asText()+"\n\n画像未更改。如需更正，请在待审画像中修改。");
        result.set("proposedPatch",suggestion);
        return result.put("message",result.path("message").asText()+"\n\n待核对的更正："+suggestion.path("quote").asText()
                +"。原画像未更改，请在待审画像中核对后采用。");
    }

    private static ObjectNode validate(ObjectNode state,JsonNode candidate,String content) {
        String quote=candidate.path("quote").asText("").strip();
        String id=candidate.path("factId").asText();
        var value=candidate.path("typedValue");
        if(quote.isBlank()||quote.length()>300||!content.contains(quote)||id.isBlank()
                ||!(value.isTextual()||value.isNumber())||value.asText().isBlank()||value.asText().length()>300) return null;
        JsonNode old=null;
        for(var fact:state.path("facts")) if(id.equals(fact.path("factId").asText())) old=fact;
        if(old==null||old.path("typedValue").equals(value)) return null;
        var patch=obj();
        patch.set("typedValue",value);
        boolean time=false;
        for(var rule:state.at("/calendar/rules")) if(id.equals(rule.path("sourceFactId").asText())) time=true;
        if(candidate.get("calendar") instanceof ObjectNode c) {
            try {
                var compiled=CalendarCompiler.compile(c);
                boolean linked=false;
                for(var rule:compiled.path("rules")) if(id.equals(rule.path("sourceFactId").asText())) linked=true;
                if(!linked&&!time) return null;
                patch.set("calendar",compiled);
            } catch(IllegalArgumentException|DateTimeException invalid) {return null;}
        } else if(time||candidate.hasNonNull("calendar")) return null;
        var result=obj().put("quote",quote).put("factId",id).put("draftId",state.at("/pending/draftId").asText())
                .put("expectedVersion",state.at("/pending/version").asLong());
        result.set("patch",patch);
        return result;
    }
}
