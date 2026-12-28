package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
class ProjectController {
    static final String V2="X-Xingtu-Version=2";
    private final ProjectStore store;
    private final ProjectWorkflow workflow;
    @org.springframework.beans.factory.annotation.Autowired ProjectRecords records;
    ProjectController(ProjectStore store,ProjectWorkflow workflow) {
        this.store=store;
        this.workflow=workflow;
    }

    static String owner() {
        Map<String,Object> claims=ThreadLocalUtil.get();
        if(claims==null||claims.get("id")==null) throw new BusinessException(401,"请先登录");
        return claims.get("id").toString();
    }

    @ExceptionHandler(BusinessException.class)
    ResponseEntity<BaseResponse<?>> failure(BusinessException e) {
        int status=e.getCode();
        if(e.getData()==null&&(status==403||status==404||status==409)) {
            String reason=status==403?"FORBIDDEN":status==404?"NOT_FOUND":"OTHER_CONFLICT";
            return ResponseEntity.status(status).body(new BaseResponse<>(status,Map.of("reason",reason,"recovery","STOP"),e.getMessage()));
        }
        return ResponseEntity.status(status>=400&&status<600?status:503)
                .body(new BaseResponse<>(status,e.getData(),e.getMessage()));
    }

    @GetMapping(value="/chat/sessions",headers=V2)
    BaseResponse<?> sessions(@RequestParam(required=false) String projectId) {
        return ResultUtils.success(store.db.queryForList("""
            select s.session_id sessionId,nullif(s.project_id,'') projectId,s.title,s.scope,s.unit_id unitId,s.updated,
                   date_format(s.updated,'%Y-%m-%dT%H:%i:%s.%fZ') updatedAt,p.timezone
            from project_session s left join learning_project p on p.id=s.project_id and p.owner_id=s.owner_id
            where s.owner_id=? and s.deleted=false and (? is null or s.project_id=?)
            order by s.updated desc,s.session_id desc
            """,owner(),projectId,projectId));
    }

    @org.springframework.beans.factory.annotation.Autowired LessonSelection selections;
    @org.springframework.beans.factory.annotation.Autowired ChatAttachments chatAttachments;

    @GetMapping(value="/chat/messages",headers=V2)
    BaseResponse<?> messages(@RequestParam String sessionId) {
        String user=owner();
        if(store.db.queryForList("select session_id from project_session where session_id=? and owner_id=? and deleted=false",
                String.class,sessionId,user).isEmpty()) throw new BusinessException(404,"会话不可用");
        var turns=store.db.query("""
            select t.turn_json from project_turn t join project_session s on t.session_id=s.session_id and t.owner_id=s.owner_id
            where s.owner_id=? and s.session_id=? and s.deleted=false order by t.rev
            """,(r,i)->store.parse(r.getString(1)),user,sessionId);
        var projects=new HashMap<String,ObjectNode>();
        for(var turn:turns) {
            turn.remove("pendingHash");
            chatAttachments.redact(user,turn);
            if(turn.hasNonNull("contextRef")) {
                String pid=required(turn.get("contextRef"),"projectId");
                selections.redact(user,projects.computeIfAbsent(pid,id->store.read(user,id,false)),turn);
            }
        }
        return ResultUtils.success(turns);
    }

    @PostMapping(value="/chat/sessions",headers=V2)
    BaseResponse<?> start(@RequestBody ObjectNode input) {
        String user=owner(),pid=required(input,"projectId"),sid=id();
        var p=store.read(user,pid,false);
        store.enabled(p,"conversationV2");
        String uid=input.hasNonNull("unitId")?required(input,"unitId"):null;
        if(uid!=null) UnitAuthor.unit(p,uid);
        store.db.update("""
            insert into project_session(session_id,project_id,owner_id,scope,unit_id,title,updated)
            values(?,?,?,?,?,?,utc_timestamp(6))
            """,sid,pid,user,uid==null?"project":"unit",uid,required(input,"title"));
        return ResultUtils.success(obj().put("sessionId",sid).put("projectId",pid));
    }

    @PatchMapping("/chat/sessions/{sid}")
    BaseResponse<?> rename(@PathVariable String sid,@RequestBody ObjectNode input) {
        store.writable();
        if(store.db.update("update project_session set title=? where session_id=? and owner_id=? and deleted=false",
                required(input,"title"),sid,owner())!=1) throw new BusinessException(404,"会话不可用");
        return ResultUtils.success(obj().put("sessionId",sid));
    }

    @DeleteMapping(value="/chat/sessions/{sid}",headers=V2)
    BaseResponse<?> delete(@PathVariable String sid) {
        store.writable();
        String user=owner();
        if(store.db.update("update project_session set deleted=true where session_id=? and owner_id=? and deleted=false",
                sid,user)!=1) throw new BusinessException(404,"会话不可用");
        return ResultUtils.success(obj().put("projectRetained",true));
    }

    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.beans.factory.annotation.Qualifier("chatStreamExecutor")
    java.util.concurrent.Executor executor;

    @PostMapping(value="/chat/send",headers=V2)
    BaseResponse<ObjectNode> chat(@RequestBody ObjectNode body) {
        return ResultUtils.success(workflow.chat(owner(),body));
    }

    @PostMapping(value="/chat/send/stream",headers=V2,produces="text/event-stream")
    SseEmitter stream(@RequestBody ObjectNode body) throws java.io.IOException {
        var emitter=new SseEmitter(60000L);
        String user=owner();
        executor.execute(()->{
        try {
            emitter.send(SseEmitter.event().id("1").name("accepted").data(obj()));
            var result=workflow.chat(user,body);
            emitter.send(SseEmitter.event().id("2").name("delta").data(result.path("message")));
            if(result.has("pending")) emitter.send(SseEmitter.event().id("3").name("artifact").data(result.get("pending")));
            emitter.send(SseEmitter.event().id("4").name("done").data(ResultUtils.success(result)));
        } catch(BusinessException ex) {
            try {
                emitter.send(SseEmitter.event().id("4").name("error").data(new BaseResponse<>(ex.getCode(),ex.getData(),ex.getMessage())));
            } catch(java.io.IOException disconnected) { emitter.completeWithError(disconnected);return; }
        } catch(Exception ex) {
            emitter.completeWithError(ex);
            return;
        }
        emitter.complete();
        });
        return emitter;
    }

    @PostMapping(value="/agent/runs/{runId}/input",headers=V2)
    BaseResponse<?> input(@PathVariable String runId,@RequestBody ObjectNode body) {
        String user=owner();
        body.put("pendingId",runId);
        if(!body.hasNonNull("requestId")) body.put("requestId",required(body,"clientTurnId"));
        var replay=store.replay(user,"chat",body,false);
        if(replay!=null) return ResultUtils.success(replay);
        var p=store.read(user,required(body,"projectId"),false);
        if(!runId.equals(p.at("/pending/draftId").asText())
                ||body.path("expectedVersion").asLong(-1)!=p.path("version").asLong()) throw stale(p);
        return ResultUtils.success(workflow.chat(user,body));
    }

    @PostMapping(value="/agent/runs/{runId}/confirm",headers=V2)
    BaseResponse<ObjectNode> confirm(@PathVariable String runId,@RequestBody ObjectNode body) {
        if(!runId.equals(required(body,"draftId"))) throw new BusinessException(409,"草稿编号不一致");
        return ResultUtils.success(workflow.confirm(owner(),body));
    }

    // The day selects the exam. Never substitute a more recent unit exercise or another exam.
    private void assessmentViews(String user,String pid,JsonNode days) {
        var selected=new HashMap<String,ObjectNode>();
        for(var day:days) if(day.at("/assessment/practiceId").isTextual())
            selected.put(required(day,"dayId"),(ObjectNode)day.get("assessment"));
        if(selected.isEmpty()) return;
        store.db.query("""
            select id,paper->>'$.dayId',state_json->>'$.state',state_json->>'$.gradingStatus',
                   state_json->>'$.revision',state_json->>'$.reviewAttempts',state_json->>'$.canRetry'
            from practice_instance where owner_id=? and project_id=? and unit_id is null
            """,rs->{
                var a=selected.get(rs.getString(2));
                if(a==null||!rs.getString(1).equals(a.path("practiceId").asText())) return;
                String state=rs.getString(3);
                boolean pending="IN_PROGRESS".equals(state)&&"REVIEW_PENDING".equals(rs.getString(4));
                a.put("status",state).put("practiceRevision",rs.getInt(5))
                    .put("gradingStatus",pending?"REVIEW_PENDING":"IN_PROGRESS".equals(state)?"NOT_SUBMITTED":state)
                    .put("reviewAttempts",rs.getInt(6)).put("canRetry",pending&&Boolean.parseBoolean(rs.getString(7)));
            },user,pid);
    }

    @GetMapping("/v2/projects/{pid}/{view:path|calendar|knowledge|report}")
    BaseResponse<?> curriculum(@PathVariable String pid,@PathVariable String view,
            @RequestParam(required=false) String dayId,@RequestParam(required=false) String scope,
            @RequestParam(required=false) String phaseId) {
        var p=store.read(owner(),pid,false);
        var data=view(p);
        switch(view) {
            case "path" -> { if(!p.has("path")) throw new BusinessException(404,"尚未确认路径"); data.setAll((ObjectNode)p.get("path")); }
            case "calendar" -> data.set("days",p.has("plan")?p.at("/plan/days"):obj().arrayNode());
            case "knowledge" -> {
                var nodes=data.putArray("nodes");
                for(var ph:p.at("/path/phases")) for(var n:ph.path("nodes"))
                    nodes.add(((ObjectNode)n).deepCopy().put("mastery",p.path("mastery").path(required(n,"nodeId")).asText("UNSEEN")));
            }
            case "report" -> {
                data.setAll(records.report(owner(),p,scope,dayId,phaseId));
            }
        }
        assessmentViews(owner(),pid,data.path("days"));
        return ResultUtils.success(data);
    }

    @org.springframework.beans.factory.annotation.Autowired StudyEvents events;

    @org.springframework.beans.factory.annotation.Autowired PracticeSession practices;

    @PostMapping("/v2/practices")
    BaseResponse<?> newPractice(@RequestBody ObjectNode input) {
        return ResultUtils.success(practices.create(owner(),input));
    }

    @GetMapping("/v2/practices/{iid}")
    BaseResponse<?> practice(@PathVariable String iid) {
        var instance=practices.read(owner(),iid);
        var result=instance.paper().deepCopy();
        result.setAll(instance.state());
        result.put("practiceRevision",instance.state().path("revision").asInt());
        if(result.path("hints").asInt()>0) {
            result.put("mode","guided");
            for(var question:result.path("questions")) ((ObjectNode)question).put("mode","guided");
        }
        return ResultUtils.success(result);
    }

    @PostMapping("/v2/practices/{iid}/{op:hints|answers|submit|skip|appeal}")
    BaseResponse<?> attempt(@PathVariable String iid,@PathVariable String op,@RequestBody ObjectNode input) {
        return ResultUtils.success(practices.operate(owner(),iid,op,input));
    }

    @org.springframework.beans.factory.annotation.Autowired Adjustments adjustments;

    @PostMapping("/v2/projects/{pid}/adjustments")
    BaseResponse<?> propose(@PathVariable String pid,@RequestBody ObjectNode body) {
        return ResultUtils.success(adjustments.propose(owner(),pid,body));
    }

    @PostMapping("/v2/adjustments/{aid}/confirm")
    BaseResponse<?> confirmAdjustment(@PathVariable String aid,@RequestBody ObjectNode body) {
        return ResultUtils.success(adjustments.confirm(owner(),aid,body));
    }

    @PostMapping("/v2/adjustments/{aid}/undo")
    BaseResponse<?> undo(@PathVariable String aid,@RequestBody ObjectNode body) {
        return ResultUtils.success(adjustments.undo(owner(),aid,body));
    }

    @PostMapping("/v2/study-events")
    BaseResponse<?> event(@RequestBody ObjectNode input) {
        return ResultUtils.success(events.apply(owner(),input));
    }

    @org.springframework.beans.factory.annotation.Autowired NoteExports exports;

    @org.springframework.beans.factory.annotation.Autowired MistakeExports mistakes;
    @PostMapping("/v2/mistakes/exports")
    ResponseEntity<byte[]> downloadMistakes(@RequestBody ObjectNode input) {
        owner();
        return mistakes.download(input);
    }

    @GetMapping("/v2/notes/{noteId}/exports")
    ResponseEntity<byte[]> download(@PathVariable String noteId,@RequestParam(defaultValue="markdown") String format) {
        return exports.download(owner(),noteId,format);
    }

    @PostMapping("/v2/projects/{pid}/notes")
    BaseResponse<?> createExcerpt(@PathVariable String pid,@RequestBody ObjectNode input) {
        String user=owner();
        String title=requiredText(input,"title",100),text=requiredText(input,"content",16000);
        var command=input.deepCopy().put("projectId",pid);
        long version=store.read(user,pid,false).path("version").asLong();
        return ResultUtils.success(store.mutate(user,"excerpt",command,version,p->{
            var unit=UnitAuthor.unit(p,required(input,"unitId"));
            String dayId=required(unit,"dayId"),noteId=id();
            var day=StudyEvents.day(p,dayId);
            store.db.update("insert into study_note(note_id,user_id,record_date,title,content) values(?,?,?,?,?)",
                    noteId,user,required(day,"date"),title,text);
            store.db.update("insert into record_link(record_type,record_id,project_id,day_id,node_id,source_ref) values('note',?,?,?,?,?)",
                    noteId,pid,dayId,unit.at("/nodeIds/0").asText("manual"),"[]");
            return obj().put("noteId",noteId);
        }));
    }

    @PatchMapping("/v2/notes/{noteId}")
    BaseResponse<?> editNote(@PathVariable String noteId,@RequestBody ObjectNode input) {
        store.writable();
        String user=owner();
        var title=requiredText(input,"title",100);
        var text=requiredText(input,"content",16000);
        var projects=store.db.queryForList("""
                select l.project_id from record_link l join study_note n on n.note_id=CAST(l.record_id AS BINARY)
                where l.record_type='note' and l.record_id=? and n.user_id=?
                """,String.class,noteId,user);
        if(projects.isEmpty()) {
            if(input.hasNonNull("projectId")) throw new BusinessException(404,"笔记不可用");
            return ResultUtils.success(saveNote(user,noteId,title,text));
        }
        String pid=projects.get(0);
        if(input.hasNonNull("projectId")&&!pid.equals(input.path("projectId").asText()))
            throw new BusinessException(404,"笔记不可用");
        var command=input.deepCopy().put("noteId",noteId).put("projectId",pid);
        if(!command.hasNonNull("requestId")) command.put("requestId",id());
        long version=command.has("expectedVersion")?command.path("expectedVersion").asLong(-1):
                store.read(user,pid,false).path("version").asLong();
        return ResultUtils.success(store.mutate(user,"editNote",command,version,p->saveNote(user,noteId,title,text)));
    }

    private ObjectNode saveNote(String user,String noteId,String title,String text) {
        if(store.db.update("update study_note set content=?,title=? where note_id=? and user_id=?",
                text,title,noteId,user)!=1) throw new BusinessException(404,"笔记不可用");
        return obj().put("noteId",noteId);
    }

    @GetMapping("/v2/today")
    BaseResponse<?> today() {
        return ResultUtils.success(todayFor(owner(),Clock.systemUTC()));
    }

    ObjectNode todayFor(String user,Clock clock) {
        var now=clock.instant();
        var data=obj().put("serverTime",now.toString()).put("traceId",id());
        var projects=data.putArray("projects");
        int planned=0,done=0;
        long totalSeconds=0;
        for(var pid:store.db.queryForList("select id from learning_project where owner_id=? and status='ACTIVE' order by update_time desc,id",String.class,user)) {
            var p=store.read(user,pid,false);
            var today=now.atZone(ZoneId.of(required(p,"timezone"))).toLocalDate().toString();
            CatchUp.suggest(p,today,data);
            for(var day:p.at("/plan/days")) if(today.equals(day.path("date").asText())) {
                int n=day.path("minutesPlanned").asInt(day.path("minutes").asInt()),actual=day.path("minutesDone").asInt();
                long sec=daySeconds(day);
                planned+=n;
                done+=actual;
                totalSeconds+=sec;
                projects.add(view(p,clock).put("dayStatus",day.path("status").asText("NOT_STARTED"))
                        .put("todaySkippedUnits",day.path("skippedUnits").asInt())
                        .put("assessmentStatus",day.at("/assessment/status").asText("PENDING"))
                        .put("date",today).put("todayMinutesPlanned",n).put("todayMinutesDone",actual)
                        .put("todaySecondsDone",sec)
                        .put("todayCompletedUnits",day.path("completedUnits").asInt()).put("todayTotalUnits",day.get("units").size())
                        .put("dayId",required(day,"dayId")).put("todayTheme",required(day,"title")));
                if(day.has("assessment")) {
                    var card=(ObjectNode)projects.get(projects.size()-1);
                    card.set("assessment",day.get("assessment").deepCopy());
                    assessmentViews(user,pid,obj().arrayNode().add(card));
                    card.set("assessmentStatus",card.at("/assessment/status"));
                }
                for(var unit:day.get("units")) if(!data.has("continueItem")&&!Set.of("SKIPPED","COMPLETED").contains(required(unit,"status"))) {
                    data.putObject("continueItem").put("projectId",pid).put("projectTitle",ProjectLifecycle.title(p)).put("dayId",required(day,"dayId"))
                            .put("unitId",required(unit,"unitId")).put("unitTitle",required(unit,"title")).put("minutes",unit.get("minutes").asInt());
                }
            }
        }
        return data.put("totalMinutesPlanned",planned).put("totalMinutesDone",done).put("totalSecondsDone",totalSeconds);
    }

    ObjectNode locate(String id,boolean day) {
        String col=day?"u.day_id":"u.id";
        var user=owner();
        var project=store.db.queryForList("select distinct p.id from study_unit u join learning_project p on p.id=u.project_id where p.owner_id=? and "+col+"=?",
                String.class,user,id).stream().findFirst().orElseThrow(()->new BusinessException(404,"内容不可用"));
        return store.read(user,project,false);
    }

    static long daySeconds(JsonNode day) {
        if(day.has("secondsDone")) return day.path("secondsDone").asLong();
        if(day.has("intervals")) {
            long millis=0;
            for(var pair:day.path("intervals"))
                millis+=Duration.between(Instant.parse(pair.get(0).asText()),Instant.parse(pair.get(1).asText())).toMillis();
            return millis/1000;
        }
        return 60L*day.path("minutesDone").asInt();
    }

    @GetMapping("/v2/days/{did}")
    BaseResponse<?> day(@PathVariable String did) {
        var p=locate(did,true);
        for(var day:p.at("/plan/days")) if(did.equals(required(day,"dayId"))) {
            var result=view(p);
            result.setAll((ObjectNode)day);
            assessmentViews(owner(),required(p,"projectId"),obj().arrayNode().add(result));
            result.put("secondsDone",daySeconds(day));
            result.put("projectStatus",required(p,"status")).put("dayStatus",day.path("status").asText("NOT_STARTED"));
            return ResultUtils.success(result.put("projectTitle",ProjectLifecycle.title(p)));
        }
        throw new BusinessException(404,"日期不可用");
    }

    @GetMapping("/v2/units/{uid}")
    BaseResponse<?> unit(@PathVariable String uid) {
        var p=locate(uid,false);
        var result=view(p);
        result.setAll(UnitAuthor.unit(p,uid));
        var attempts=result.putArray("practiceHistory");
        store.db.query("""
                select id,state_json->>'$.state',state_json->>'$.hints',state_json->>'$.revision'
                from practice_instance where owner_id=? and project_id=? and unit_id=?
                order by cast(paper->>'$.createdVersion' as unsigned) desc,id desc
                """,rs->{attempts.addObject().put("practiceId",rs.getString(1)).put("state",rs.getString(2))
                    .put("hints",rs.getInt(3)).put("practiceRevision",rs.getInt(4));},owner(),required(p,"projectId"),uid);
        var snapshots=store.db.queryForList("select blocks_json from lesson_snapshot where unit_id=? and rev=?",String.class,uid,p.get("planRev").asLong());
        if(!snapshots.isEmpty()) {
            var snapshot=store.parse(snapshots.get(0));
            for(var block:snapshot.path("blocks"))
                if("supplement".equals(block.path("origin").asText())&&block.at("/body/text").isTextual())
                    ((ObjectNode)block.get("body")).put("text",LessonChecks.display(block.at("/body/text").asText()));
            result.set("blocks",evidence.visibleBlocks(owner(),snapshot));
            if(snapshot.has("timing")) result.set("timing",snapshot.get("timing"));
            result.put("generationState","READY");
        } else result.put("generationState","NOT_READY");
        return ResultUtils.success(result);
    }

    @PostMapping("/v2/units/{uid}/prepare")
    BaseResponse<?> prepare(@PathVariable String uid,@RequestBody ObjectNode input) {
        var user=owner();
        var p=locate(uid,false);
        UnitAuthor.unit(p,uid);
        String pid=required(p,"projectId");
        if(!pid.equals(required(input,"projectId"))) throw new BusinessException(404,"单元不可用");
        long rev=p.get("planRev").asLong();
        if(input.path("unitRev").asLong(rev)!=rev||input.path("dayRev").asLong(rev)!=rev) throw stale(p);
        var jobId=store.tx.execute(tx->{
            var latest=store.read(user,pid,true);
            if(latest.path("planRev").asLong()!=rev) throw stale(latest);
            return store.prepareLesson(latest,uid,0);
        });
        return job(jobId);
    }

    @GetMapping("/v2/jobs/{jobId}")
    BaseResponse<?> job(@PathVariable String jobId) {
        return ResultUtils.success(snapshot(owner(),jobId));
    }

    ObjectNode snapshot(String user,String jobId) {
        return store.db.query("""
            select o.state,o.attempts,o.payload,o.input_rev,o.project_id,p.status,p.state_json->>'$.planRev' from generation_outbox o
            join learning_project p on p.id=o.project_id where o.id=? and p.owner_id=?
            """,(rs,i)->{
                var payload=store.parse(rs.getString(3));
                String state=rs.getString(1);
                var job=obj().put("state",state).put("step",required(payload,"kind")).put("jobId",jobId)
                        .put("attempts",rs.getInt(2)).put("manualRetries",payload.path("manualRetries").asInt())
                        .put("done","READY".equals(state)?1:0).put("total",1).put("canRetry",Set.of("FAILED","CANCELLED").contains(state))
                        .put("projectId",rs.getString(5)).put("revision",rs.getLong(4)).put("traceId",id())
                        .put("serverTime",Instant.now().toString());
                if("lesson".equals(payload.path("kind").asText())) {
                    boolean stale=rs.getLong(7)!=rs.getLong(4);
                    if(stale) state="STALE";
                    int retries=payload.path("manualRetries").asInt();
                    job.put("state",state).put("unitId",required(payload,"unitId")).put("retryLimit",2)
                            .put("done","READY".equals(state)?1:0)
                            .put("canRetry","ACTIVE".equals(rs.getString(6))&&retries<2&&Set.of("FAILED","CANCELLED").contains(state));
                    if(stale) job.put("message","学习计划已更新，请刷新后继续。");
                    else if("FAILED".equals(state)) job.put("message",retries>=2?"本节暂未准备好，重试次数已用尽。":"本节内容尚未通过核对，进度已保存，可重新准备。");
                }
                int phase=switch(state) {
                    case "RUNNING" -> 1;
                    case "PENDING" -> 2;
                    case "FAILED" -> 3;
                    case "CANCELLED" -> 4;
                    default -> 5;
                };
                long epoch=rs.getLong(2)+payload.path("manualRetries").asLong();
                job.put("lastEventId",epoch*1000000L+payload.path("days").size()*10L+phase);
                if(payload.has("total")) job.put("total",payload.get("total").asInt()).put("done",payload.path("days").size());
                var failed=job.putArray("failedUnits");
                if("FAILED".equals(state)&&payload.has("unitId")) failed.add(payload.get("unitId"));
                return job;
            },jobId,user).stream().findFirst().orElseThrow(()->new BusinessException(404,"任务不可用"));
    }

    @GetMapping(value="/agent/runs/{jobId}/events",headers=V2,produces="text/event-stream")
    SseEmitter jobEvents(@PathVariable String jobId,@RequestParam(defaultValue="0") long after,
                         @RequestHeader(value="Last-Event-ID",defaultValue="0") long last) throws java.io.IOException {
        var current=snapshot(owner(),jobId);
        var emitter=new SseEmitter(15000L);
        long event=current.path("lastEventId").asLong();
        if(event>Math.max(after,last)) {
            String name=switch(required(current,"state")) {
                case "PENDING","RUNNING" -> "progress";
                case "FAILED","STALE" -> "error";
                default -> "done";
            };
            emitter.send(SseEmitter.event().id(Long.toString(event)).name(name).data(current));
        }
        emitter.complete();
        return emitter;
    }

    @PostMapping(value="/agent/runs/{jobId}/cancel",headers=V2)
    BaseResponse<?> cancel(@PathVariable String jobId) {
        return ResultUtils.success(cancelJob(owner(),jobId));
    }

    ObjectNode cancelJob(String user,String jobId) {
        store.writable();
        return store.tx.execute(tx->{
            var initial=snapshot(user,jobId);
            store.read(user,required(initial,"projectId"),true);
            int changed=store.db.update("""
                    update generation_outbox set state='CANCELLED',lease_until=null
                    where id=? and project_id=? and state in ('PENDING','RUNNING','FAILED')
                    """,jobId,required(initial,"projectId"));
            if(changed==0&&!"CANCELLED".equals(initial.path("state").asText()))
                throw new BusinessException(409,"任务已经结束，无法取消");
            return snapshot(user,jobId);
        });
    }

    @PostMapping("/v2/jobs/{jobId}/retry")
    BaseResponse<?> retry(@PathVariable String jobId,@RequestBody(required=false) ObjectNode expected) {
        return ResultUtils.success(retryJob(owner(),jobId,expected));
    }

    ObjectNode retryJob(String user,String jobId) { return retryJob(user,jobId,null); }

    ObjectNode retryJob(String user,String jobId,ObjectNode expected) {
        store.writable();
        String pid=required(snapshot(user,jobId),"projectId");
        return store.tx.execute(tx->{
            var project=store.read(user,pid,true);
            var job=snapshot(user,jobId);
            if("lesson".equals(job.path("step").asText())) {
                if("STALE".equals(job.path("state").asText())||expected!=null&&expected.has("revision")
                        &&expected.path("revision").asLong(-1)!=job.path("revision").asLong()) throw stale(project);
                if(expected!=null&&expected.has("manualRetries")&&expected.path("manualRetries").asInt(-1)!=job.path("manualRetries").asInt())
                    return job;
            }
            if(!job.path("canRetry").asBoolean()) return job;
            store.db.update("""
                update generation_outbox o join learning_project p on p.id=o.project_id
                set o.state='PENDING',o.next_at=utc_timestamp(6),
                    o.payload=json_set(o.payload,'$.manualRetries',coalesce(o.payload->>'$.manualRetries',0)+1,'$.progressAttempt',o.attempts+1)
                where o.id=? and p.owner_id=? and p.status<>'ARCHIVED' and o.state in ('FAILED','CANCELLED')
                """,jobId,user);
            return snapshot(user,jobId);
        });
    }

    @org.springframework.beans.factory.annotation.Autowired EvidenceIndex evidence;

    @PutMapping("/v2/projects/{pid}/materials")
    BaseResponse<?> selectMaterials(@PathVariable String pid,@RequestBody ObjectNode body) {
        return ResultUtils.success(evidence.choose(owner(),pid,body));
    }

    @GetMapping("/v2/projects")
    BaseResponse<?> list(@RequestParam(required=false) String cursor) {
        String user=owner();
        if(cursor!=null) store.read(user,cursor,false);
        String after=cursor==null?"":" and (update_time,id)<(select update_time,id from learning_project where owner_id=? and id=?)";
        var ids=store.db.queryForList("select id from learning_project where owner_id=?"+after+" order by update_time desc,id desc limit 31",
                String.class,cursor==null?new Object[]{user}:new Object[]{user,user,cursor});
        var result=obj();
        var items=result.putArray("items");
        for(String id:ids.stream().limit(30).toList()) items.add(projectView(user,store.read(user,id,false)));
        var counts=result.putObject("counts");
        for(String k:List.of("ACTIVE","DRAFT","PAUSED","COMPLETED","ARCHIVED","LEGACY")) counts.put(k,0);
        store.db.query("select status,count(*) from learning_project where owner_id=? group by status",
                rs->{String k=category(rs.getString(1)); counts.put(k,counts.path(k).asLong()+rs.getLong(2));},user);
        long total=0;
        for(var n:counts) total+=n.asLong();
        result.put("total",total);
        if(ids.size()>30) result.put("cursor",ids.get(29));
        return ResultUtils.success(result);
    }

    static String category(String status) {
        return switch(status) {
            case "ACTIVE","PAUSED","COMPLETED","ARCHIVED","LEGACY" -> status;
            default -> "DRAFT";
        };
    }

    static ObjectNode view(ObjectNode p) {return view(p,Clock.systemUTC());}

    static ObjectNode view(ObjectNode p,Clock clock) {
        var result=obj().put("traceId",id()).put("serverTime",Instant.now().toString()).put("revision",p.get("version").asLong());
        for(String key:List.of("projectId","version","sessionId","title","status","goal","pending","timezone","anchor","planRev","adjustment","features","planningJob"))
            if(p.has(key)) result.set(key,p.get(key));
        result.put("category",category(p.path("status").asText()));
        for(String kind:List.of("profile","path","plan"))
            if(p.path(kind).hasNonNull("draftId")) result.set(kind+"DraftId",p.path(kind).get("draftId"));
        if("LEGACY".equals(p.path("status").asText())&&p.path("projectId").asText().startsWith("legacy-"))
            result.put("legacyProfileId",p.path("projectId").asText().substring(7));
        var days=p.at("/plan/days");
        result.put("totalDays",days.size());
        for(String key:List.of("stageTitle","dayIndex","overallProgress","todayMinutesPlanned","todayCompletedUnits","todayTotalUnits"))
            result.putNull(key);
        if(days.isArray()) {
            String today=LocalDate.now(clock.withZone(ZoneId.of(p.path("timezone").asText("Asia/Shanghai")))).toString();
            long done=0,total=0;
            for(var d:days) {
                total+=d.path("units").size();
                done+=d.path("completedUnits").asInt();
                if(today.equals(d.path("date").asText())) {
                    result.put("dayId",d.path("dayId").asText()).put("dayIndex",d.path("dayIndex").asInt())
                        .put("stageTitle",d.path("stageTitle").asText()).put("todayMinutesPlanned",d.path("minutesPlanned").asInt())
                        .put("todayCompletedUnits",d.path("completedUnits").asInt()).put("todayTotalUnits",d.path("units").size());
                }
            }
            if(total>0) result.put("overallProgress",100*done/total);
        }
        return result.put("title",ProjectLifecycle.title(p));
    }

    @org.springframework.beans.factory.annotation.Autowired ProjectLifecycle lifecycle;

    @PostMapping("/v2/projects/{pid}/lifecycle")
    BaseResponse<?> lifecycle(@PathVariable String pid,@RequestBody ObjectNode request) {
        return ResultUtils.success(lifecycle.change(owner(),pid,request));
    }

    private ObjectNode projectView(String user,ObjectNode p) {
        var result=view(p);
        result.put("updateTime",store.db.queryForObject(
            "select date_format(update_time,'%Y-%m-%dT%H:%i:%s.%fZ') from learning_project where id=? and owner_id=?",
            String.class,required(p,"projectId"),user));
        if(result.hasNonNull("sessionId")) {
            var sessions=store.db.queryForList("""
                    select session_id from project_session where owner_id=? and project_id=? and deleted=false and unit_id is null
                    order by (session_id=?) desc, updated desc, session_id desc limit 1
                    """,String.class,user,required(p,"projectId"),result.get("sessionId").asText());
            if(sessions.isEmpty()) result.remove("sessionId");
            else result.put("sessionId",sessions.get(0));
        }
        return result;
    }

    @GetMapping("/v2/projects/{pid}")
    BaseResponse<?> project(@PathVariable String pid) {
        var p=store.read(owner(),pid,false);
        var result=projectView(owner(),p);
        if(p.has("materials")) result.set("materials",p.get("materials"));
        return ResultUtils.success(result);
    }

    @PatchMapping("/v2/projects/{pid}/drafts/{did}")
    BaseResponse<?> patch(@PathVariable String pid,@PathVariable String did,@RequestBody ObjectNode input) {
        return ResultUtils.success(workflow.patch(owner(),pid,did,input));
    }

    @GetMapping("/v2/projects/{pid}/drafts/{did}")
    BaseResponse<?> draft(@PathVariable String pid,@PathVariable String did,@RequestParam(required=false) Long revision) {
        var p=store.read(owner(),pid,false);
        if(revision!=null) p=store.db.query("select snapshot from project_revision where project_id=? and rev=?",
                (rs,i)->store.parse(rs.getString(1)),pid,revision).stream().findFirst().orElseThrow(()->new BusinessException(404,"版本不存在"));
        for(String key:List.of("pending","profile","path","plan"))
            if(did.equals(p.path(key).path("draftId").asText())) return ResultUtils.success(p.get(key));
        throw new BusinessException(404,"草稿不可用");
    }
}
