package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

/** Empty project_id is reserved for unbound chat rows in the original non-null schema. */
@Service
class GeneralDialogue {
    private final ProjectStore store;
    @org.springframework.beans.factory.annotation.Autowired ChatAttachments attachments;
    GeneralDialogue(ProjectStore store) {this.store=store;}

    long revision(String user,String sid,boolean lock) {
        if(sid.isEmpty()) return 0;
        var found=store.db.queryForList("""
                select session_id from project_session
                where owner_id=? and session_id=? and project_id='' and scope='general' and deleted=false
                """+(lock?" for update":""),String.class,user,sid);
        if(found.isEmpty()) throw new BusinessException(404,"会话不可用");
        return store.db.queryForList("""
                select rev from project_turn where owner_id=? and session_id=? order by rev desc limit 1
                """+(lock?" for update":""),Long.class,user,sid).stream().findFirst().orElse(0L);
    }

    ObjectNode save(String user,String sid,long expected,ObjectNode input,ObjectNode preview,String answer) {
        return store.tx.execute(tx->{
            store.writable();
            String rid=required(input,"requestId");
            try {
                store.db.update("""
                        insert into project_command(owner_id,request_id,project_id,digest,created)
                        values(?,?,'',?,utc_timestamp(6))
                        """,user,rid,hash(obj().put("op","chat").set("body",input)));
            } catch(org.springframework.dao.DuplicateKeyException e) {
                return store.replay(user,"chat",input,true);
            }
            String session=sid.isEmpty()?id():sid;
            if(sid.isEmpty()) {
                store.db.update("""
                        insert into project_session(session_id,project_id,owner_id,scope,title,updated)
                        values(?,'',?,'general','知识问答',utc_timestamp(6))
                        """,session,user);
            } else {
                if(revision(user,sid,true)!=expected) throw new BusinessException(409,"会话已更新，请刷新后继续");
                store.db.update("update project_session set updated=utc_timestamp(6) where owner_id=? and session_id=?",user,session);
            }
            var turn=obj().put("id",rid).put("user",requiredText(input,"content",12000)).put("assistant",answer);

            var result=obj().put("scope","general").put("sessionId",session).put("revision",expected+1)
                    .put("action","answer").put("message",answer).put("serverTime",Instant.now().toString()).put("traceId",id());
            attachments.bind(user,input,preview,turn,result);
            store.db.update("insert into project_turn values(?,'',?,?,?,?)",user,session,rid,expected+1,turn.toString());
            store.db.update("update project_command set response=? where owner_id=? and request_id=?",result.toString(),user,rid);
            return store.parse(result.toString());
        });
    }

    void bind(String user,String sid,long expected,ObjectNode project) {
        if(revision(user,sid,true)!=expected) throw new BusinessException(409,"会话已更新，请刷新后继续");
        store.db.update("update project_session set project_id=?,scope='project' where owner_id=? and session_id=?",
                required(project,"projectId"),user,sid);
        // Previous turns retain their original unbound scope. Keep chronology independent of project revision.
        project.withObject("/turnOffsets").put(sid,expected);
    }
}
