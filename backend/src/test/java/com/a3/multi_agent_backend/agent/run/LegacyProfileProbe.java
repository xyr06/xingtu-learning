package com.a3.multi_agent_backend.agent.run;

import com.a3.multi_agent_backend.model.dto.ChatSendDTO;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Map;
import java.util.UUID;

/** Access package-private legacy checkpoint data for the isolated comparison only. */
public final class LegacyProfileProbe {
    private LegacyProfileProbe() {}

    public static ObjectNode run(NativeChatAgent chat,AgentRunStore runs,ObjectMapper json,String owner,String sid,String text) {
        ThreadLocalUtil.set(Map.of("id",owner));
        try {
            var request=new ChatSendDTO();
            request.setMode("profile_build");
            request.setSessionId(sid);
            request.setContent(text);
            var turn=chat.reply(owner,sid,UUID.randomUUID().toString().replace("-",""),request,text,()->true,s->{},r->{});
            var out=json.createObjectNode();
            for(String key:new String[]{"chatReply","needReply","routeType","artifactType","question","content"})
                if(turn.payload().containsKey(key)) out.set(key,json.valueToTree(turn.payload().get(key)));
            String id=runs.chatActiveRun(owner,sid);
            if(id!=null) {
                out.put("status",runs.get(owner,id).status().name());
                out.set("planning",json.valueToTree(runs.chatState(owner,sid,id).planning()));
            }
            return out;
        } finally {
            try {
                String active=runs.chatActiveRun(owner,sid);
                if(active!=null) runs.cancel(owner,active);
            } finally { ThreadLocalUtil.remove(); }
        }
    }
}
