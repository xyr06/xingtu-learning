package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;


import org.springframework.transaction.support.TransactionTemplate;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.function.Function;

@Service
class ProjectStore {
    final JdbcTemplate db;
    final ObjectMapper json;
    final TransactionTemplate tx;

    ProjectStore(JdbcTemplate db,ObjectMapper json,TransactionTemplate tx) {
        this.db=db;
        this.json=json;
        this.tx=tx;
    }

    static String id() { return UUID.randomUUID().toString().replace("-",""); }
    static ObjectNode obj() { return JsonNodeFactory.instance.objectNode(); }
    static String requiredText(JsonNode data,String key,int maxLength) {
        var value=data.path(key);
        if(!value.isTextual()||value.asText().isBlank()||value.asText().length()>maxLength)
            throw new BusinessException(422,"请核对 "+key);
        return value.asText();
    }

    static String required(JsonNode data,String key) {
        String v=data.path(key).asText("");
        if(v.isBlank() || v.length()>96) throw new BusinessException(422,"请核对 "+key);
        return v;
    }
    static String hash(JsonNode node) {
        try {
            var canonical=new ObjectMapper().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
            byte[] bytes=canonical.writeValueAsBytes(canonical.convertValue(node,Object.class));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch(Exception e) {throw new IllegalStateException(e);}
    }
    ObjectNode parse(String s) {
        try { return (ObjectNode)json.readTree(s); }
        catch(Exception e) {throw new IllegalStateException(e);}
    }
    ObjectNode read(String owner,String project,boolean lock) {
        return db.query("select * from learning_project where owner_id=? and id=?"+(lock?" for update":""),
                (rs,i)->parse(rs.getString("state_json")).put("projectId",project)
                        .put("title",rs.getString("title")).put("status",rs.getString("status"))
                        .put("timezone",rs.getString("timezone")).put("version",rs.getLong("version"))
                        .set("features",parse(rs.getString("features"))),owner,project)
                .stream().map(n->(ObjectNode)n).findFirst().orElseThrow(()->new BusinessException(404,"项目不可用"));
    }
    static BusinessException stale(ObjectNode p) {
        return new BusinessException(409,"项目已更新，请核对最新版本",Map.of("reason","VERSION_CONFLICT","recovery","REFRESH","latest",
                obj().put("version",p.path("version").asLong()).put("status",p.path("status").asText()).set("pending",p.path("pending"))));
    }
    static BusinessException conflict(String reason,String message) {
        return new BusinessException(409,message,Map.of("reason",reason,"recovery",reason.equals("IN_PROGRESS")?"REPLAY":"STOP"));
    }
    private record Request(String owner,String id) {}
    private record Pending(String digest,java.util.concurrent.CompletableFuture<ObjectNode> receipt) {}
    private final java.util.concurrent.ConcurrentMap<Request,Pending> running=new java.util.concurrent.ConcurrentHashMap<>();

    // Coalesce transport retries before a model call. MySQL remains authoritative for committed results.
    ObjectNode once(String user,String op,ObjectNode input,java.util.function.Supplier<ObjectNode> work) {
        var key=new Request(user,required(input,"requestId"));
        var digest=hash(obj().put("op",op).set("body",input));
        var mine=new Pending(digest,new java.util.concurrent.CompletableFuture<>());
        var existing=running.putIfAbsent(key,mine);
        if(existing!=null) {
            if(!existing.digest.equals(digest)) throw conflict("REQUEST_ID_REUSED","请求编号已用于不同操作");
            try { return existing.receipt.get(55,java.util.concurrent.TimeUnit.SECONDS).deepCopy(); }
            catch(InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new BusinessException(503,"请求已中断，稍后可用原请求编号重试");
            } catch(java.util.concurrent.TimeoutException ex) {
                throw conflict("IN_PROGRESS","仍在处理，请稍后使用原请求编号查询");
            } catch(java.util.concurrent.ExecutionException ex) {
                if(ex.getCause() instanceof RuntimeException failure) throw failure;
                throw new BusinessException(503,"请求未完成，请重试");
            }
        }
        try {
            var result=replay(user,op,input,false);
            if(result==null) {
                writable();
                result=work.get();
            }
            mine.receipt.complete(result.deepCopy());
            return result;
        } catch(RuntimeException|Error failure) {
            mine.receipt.completeExceptionally(failure);
            throw failure;
        } finally {running.remove(key,mine);}
    }

    ObjectNode replay(String owner,String op,ObjectNode input,boolean lock) {
        var rows=db.query("select digest,response from project_command where owner_id=? and request_id=?"+(lock?" for update":""),
                (r,i)->{
                    if(!r.getString(1).equals(hash(obj().put("op",op).set("body",input))))
                        throw conflict("REQUEST_ID_REUSED","请求编号已用于不同操作");
                    return parse(r.getString(2));
                },owner,required(input,"requestId"));
        return rows.isEmpty()?null:rows.get(0);
    }

    // Model work precedes this short transaction. The captured revision fences stale answers.
    ObjectNode mutate(String owner,String op,ObjectNode input,long expected,Function<ObjectNode,ObjectNode> change) {
        return mutate(owner,op,input,expected,null,change);
    }

    // Only a pure selection answer may follow a concurrent study event.
    ObjectNode mutate(String owner,String op,ObjectNode input,long expected,java.util.function.Consumer<ObjectNode> checkStudy,
                      Function<ObjectNode,ObjectNode> change) {
        return tx.execute(status->{
            String rid=required(input,"requestId");
            boolean create=!input.hasNonNull("projectId") && op.equals("chat");
            String pid=create?id():required(input,"projectId");
            String digest=hash(obj().put("op",op).set("body",input));
            try {
                db.update("insert into project_command(owner_id,request_id,project_id,digest,created) values(?,?,?,?,utc_timestamp(6))",
                        owner,rid,pid,digest);
            } catch(org.springframework.dao.DuplicateKeyException duplicate) {
                return replay(owner,op,input,true);
            }
            writable();
            if(create) {
                var flags=obj();
                for(String key:List.of("conversationV2","plannerV2","lessonV2","ocrV2","practiceV2"))
                    flags.put(key,environment.getProperty("agent.v2."+key,Boolean.class,!key.equals("ocrV2")));
                db.update("""
                    insert into learning_project(id,owner_id,title,status,timezone,features,version,state_json,update_time)
                    values(?,?,'新学习项目','PROFILING','Asia/Shanghai',?,0,'{}',utc_timestamp(6))
                    """,pid,owner,flags.toString());
            }
            var p=read(owner,pid,true);
            if(p.path("status").asText().equals("LEGACY")) throw new BusinessException(409,"历史项目仅供查看");
            if(p.path("status").asText().equals("ARCHIVED")&&!op.equals("lifecycle"))
                throw conflict("ARCHIVED","归档项目只读，请先恢复项目");
            long current=p.path("version").asLong();
            // Browser study events carry an eventId, not a project revision. Recheck their
            // teaching revision under the same lock and apply to the latest progress only.
            if(checkStudy!=null&&"study".equals(op)&&!input.has("expectedVersion")) {
                checkStudy.accept(p);
            } else if(expected!=current) {
                // A gap, chat, assessment, lifecycle or plan change invalidates the captured decision.
                if(checkStudy==null||!"chat".equals(op)||!onlyStudySince(p,expected)) throw stale(p);
                checkStudy.accept(p);
            }
            switch(op) {
                case "chat" -> enabled(p,"conversationV2");
                case "reschedule","confirmAdjustment","scope" -> enabled(p,"plannerV2");
                case "study","undoReview" -> enabled(p,"lessonV2");
                case "practice" -> enabled(p,"practiceV2");
                default -> {if(op.startsWith("attempt.")) enabled(p,"practiceV2");}
            }
            long rev=current+1;
            p.put("version",rev);
            var result=change.apply(p);
            db.update("update learning_project set state_json=?,title=?,status=?,timezone=?,version=?,update_time=utc_timestamp(6) where id=? and owner_id=?",
                    p.toString(),p.path("title").asText(),p.path("status").asText(),ZoneId.of(required(p,"timezone")).getId(),rev,pid,owner);
            db.update("insert into project_revision values(?,?,?,?,utc_timestamp(6))",pid,rev,op,p.toString());
            result.put("projectId",pid).put("revision",rev).put("status",p.path("status").asText())
                    .put("traceId",id()).put("serverTime",Instant.now().toString());
            if(p.has("pending")) result.set("pending",p.get("pending"));
            db.update("update project_command set response=? where owner_id=? and request_id=?",result.toString(),owner,rid);
            return parse(result.toString());
        });
    }
    @org.springframework.beans.factory.annotation.Autowired org.springframework.core.env.Environment environment;

    boolean readOnly() {
        return environment.getProperty("agent.v2.read-only",Boolean.class,false);
    }

    void writable() {
        if(readOnly()) throw new BusinessException(503,"新项目暂时只读，已保存数据仍可查看");
    }

    void enabled(ObjectNode p,String feature) {
        writable();
        boolean allowed=p.has("features")?p.path("features").path(feature).asBoolean(false):
                environment.getProperty("agent.v2."+feature,Boolean.class,true);
        if(!allowed) throw new BusinessException(409,"此项目未启用该功能",Map.of("feature",feature));
    }

    // Also rechecked under the project lock when saving the answer.
    boolean onlyStudySince(ObjectNode project,long expected) {
        long current=project.path("version").asLong();
        return expected>=1&&expected<current&&db.queryForObject("""
                select count(*) from project_revision
                where project_id=? and rev>? and rev<=? and kind='study'
                """,Long.class,required(project,"projectId"),expected,current)==current-expected;
    }

    // Call while holding the project lock. Learning events advance project version, not the teaching revision.
    String prepareLesson(ObjectNode project,String uid,int priority) {
        enabled(project,"lessonV2");
        if(!"ACTIVE".equals(project.path("status").asText())) throw stale(project);
        String pid=required(project,"projectId");
        long rev=project.path("planRev").asLong();
        var jobs=db.queryForList("""
                select id from generation_outbox where project_id=? and input_rev=? and payload->>'$.unitId'=?
                """,String.class,pid,rev,uid);
        if(jobs.isEmpty()) {
            var job=enqueue(project,"lesson",obj().put("unitId",uid),priority);
            db.update("""
                    update generation_outbox set state='READY' where id=? and exists
                    (select 1 from lesson_snapshot where unit_id=? and rev=?)
                    """,job,uid,rev);
            return job;
        }
        db.update("update generation_outbox set priority=least(priority,?) where id=? and state='PENDING'",priority,jobs.get(0));
        return jobs.get(0);
    }

    String enqueue(ObjectNode p,String kind,ObjectNode payload,int priority) {
        enabled(p,kind.equals("lesson")?"lessonV2":"plannerV2");
        String job=id();
        payload.put("kind",kind);
        if(kind.equals("path")||kind.equals("plan")) p.put("planningJob",job);
        if(kind.equals("plan")) payload.put("total",p.at("/calendar/days").asInt());
        long revision=kind.equals("lesson")?p.path("planRev").asLong():p.get("version").asLong();
        String key=hash(payload.deepCopy().put("project",p.get("projectId").asText()).put("revision",revision));
        db.update("""
            insert into generation_outbox(id,project_id,input_rev,dedupe_key,payload,state,priority,next_at)
            values(?,?,?,?,?,'PENDING',?,utc_timestamp(6))
            """,job,p.get("projectId").asText(),revision,key,payload.toString(),priority);
        return job;
    }
}
