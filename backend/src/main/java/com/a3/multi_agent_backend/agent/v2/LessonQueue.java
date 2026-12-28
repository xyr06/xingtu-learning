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
class LessonQueue {
    // Checkpoints let short interactive jobs run without losing a long plan's accepted days.
    private static final class YieldPlan extends RuntimeException {}
    private final ProjectStore store;
    private final CurriculumDesigner designer;
    private final UnitAuthor author;
    @org.springframework.beans.factory.annotation.Value("${agent.runtime.worker-enabled:true}") boolean enabled;
    LessonQueue(ProjectStore store,CurriculumDesigner designer,UnitAuthor author) {
        this.store=store;
        this.designer=designer;
        this.author=author;
    }
    record Job(String id,String owner,String project,long rev,ObjectNode payload,int attempt,long waitMs) {}

    private final java.util.concurrent.ExecutorService workers=java.util.concurrent.Executors.newFixedThreadPool(2,r->{
        var t=new Thread(r,"xingtu-lesson");
        t.setDaemon(true);
        return t;
    });
    private final java.util.concurrent.Semaphore capacity=new java.util.concurrent.Semaphore(2);

    @jakarta.annotation.PreDestroy void close() {
        enabled=false;
        workers.shutdownNow();
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay=1500)
    void tick() {
        if(!enabled||store.readOnly()||!capacity.tryAcquire()) return;
        try {
            workers.execute(()->{
                try {consume(null);}
                finally {capacity.release();}
            });
        } catch(java.util.concurrent.RejectedExecutionException stopped) {capacity.release();}
    }

    void consume(String project) {
        if(store.readOnly()) return;
        Job job=store.tx.execute(tx->{
            var jobs=store.db.query("""
                select o.id,p.owner_id,p.id,o.input_rev,o.payload,o.attempts,greatest(0,timestampdiff(microsecond,if(o.state='RUNNING',o.lease_until,o.next_at),utc_timestamp(6)) div 1000)
                from generation_outbox o join learning_project p on p.id=o.project_id
                where (? is null or p.id=?) and p.status not in ('PAUSED','ARCHIVED') and
                ((o.state='PENDING' and o.next_at<=utc_timestamp(6)) or (o.state='RUNNING' and o.lease_until<utc_timestamp(6)))
                order by o.priority,o.next_at,o.id limit 1 for update skip locked
                """,(rs,i)->new Job(rs.getString(1),rs.getString(2),rs.getString(3),rs.getLong(4),
                        store.parse(rs.getString(5)),rs.getInt(6)+1,rs.getLong(7)),project,project);
            if(jobs.isEmpty()) return null;
            var j=jobs.get(0);
            store.db.update("update generation_outbox set state='RUNNING',attempts=?,lease_until=utc_timestamp(6)+interval 5 minute where id=?",
                    j.attempt,j.id);
            return j;
        });
        if(job==null) return;
        String kind=required(job.payload,"kind");
        long start=System.nanoTime();
        var trace=new LessonTrace(kind.equals("lesson")?job.payload.withArray("diagnostics"):obj().arrayNode(),job.attempt);
        if(kind.equals("lesson")) job.payload.withArray("diagnostics").addObject()
                .put("attempt",job.attempt).put("draft",0).put("stage","QUEUE").put("code","OK").put("ms",job.waitMs);
        try {
            var p=store.read(job.owner,job.project,false);
            if(deferPaused(job,p)) return;
            if(!valid(job,p,kind)) {finish(job,"STALE");return;}
            if(kind.equals("lesson")) trace.begin(0,"INPUT");
            var lessonInput=kind.equals("lesson")?author.inputs(p,required(job.payload,"unitId")):null;
            var pathRegions=kind.equals("path")?designer.evidence.regions(p):null;
            var product=switch(kind) {
                case "path" -> designer.path(p,pathRegions,()->{
                    int updated=store.db.update("""
                            update generation_outbox set lease_until=utc_timestamp(6)+interval 5 minute
                            where id=? and attempts=? and state='RUNNING' and lease_until>utc_timestamp(6)
                            """,job.id,job.attempt);
                    if(updated!=1||store.readOnly()||!valid(job,store.read(job.owner,job.project,false),kind))
                        throw new BusinessException(409,"路径任务已暂停或变更");
                });
                case "plan" -> designer.plan(p,job.payload.path("days"),days->{
                    if(days.size()>job.payload.path("days").size())
                        job.payload.put("progressAttempt",job.attempt);
                    job.payload.set("days",days.deepCopy());
                    job.payload.put("total",p.at("/calendar/days").asInt());
                    int updated=store.db.update("""
                        update generation_outbox set payload=?,lease_until=utc_timestamp(6)+interval 5 minute
                        where id=? and attempts=? and state='RUNNING' and lease_until>utc_timestamp(6)
                        """,job.payload.toString(),job.id,job.attempt);
                    if(updated!=1) throw new BusinessException(409,"生成租约已失效");
                    String status=store.db.queryForObject("select status from learning_project where id=?",String.class,job.project);
                    if(store.readOnly()||!"PLANNING".equals(status)) throw new BusinessException(409,"计划已暂停或变更");
                    if(project==null && days.size()%2==0 && days.size()<job.payload.path("total").asInt()
                            && store.db.update("""
                            update generation_outbox current_job
                            join generation_outbox waiting on waiting.project_id<>current_job.project_id
                            join learning_project other on other.id=waiting.project_id
                            set current_job.state='PENDING',current_job.next_at=utc_timestamp(6),current_job.lease_until=null
                            where current_job.id=? and current_job.attempts=? and current_job.state='RUNNING'
                            and current_job.lease_until>utc_timestamp(6) and waiting.state='PENDING'
                            and waiting.priority<=current_job.priority and waiting.next_at<=utc_timestamp(6)
                            and other.status not in ('PAUSED','ARCHIVED')
                            """,job.id,job.attempt)==1) throw new YieldPlan();
                });
                case "lesson" -> author.write(lessonInput,trace);
                default -> throw new IllegalArgumentException();
            };
            trace.end("OK");
            store.tx.executeWithoutResult(tx->{
                var current=store.read(job.owner,job.project,true);
                if(deferPaused(job,current)) return;
                if(!valid(job,current,kind)) {finish(job,"STALE");return;}
                if(lessonInput!=null) {
                    var latest=author.inputs(current,required(job.payload,"unitId"));
                    if(!hash(lessonInput).equals(hash(latest))) {
                        store.db.update("""
                                update generation_outbox set state='PENDING',lease_until=null,next_at=utc_timestamp(6)
                                where id=? and attempts=? and state='RUNNING' and lease_until>utc_timestamp(6)
                                """,job.id,job.attempt);
                        return;
                    }
                } else {
                    var currentRegions=designer.evidence.regions(current);
                    if(pathRegions!=null&&!pathRegions.equals(currentRegions))
                        throw new BusinessException(409,"资料范围在生成期间发生变化，需重新审查");
                }
                if(finish(job,"READY")!=1) return;
                if(kind.equals("lesson")) {
                    store.db.update("insert into lesson_snapshot values(?,?,?,?,utc_timestamp(6))",
                            required(job.payload,"unitId"),job.rev,hash(lessonInput),product.toString());
                } else {
                    var cmd=obj().put("requestId","job-"+job.id).put("projectId",job.project);
                    store.mutate(job.owner,"publish",cmd,current.get("version").asLong(),state->{
                        ProjectWorkflow.publish(state,kind,product);
                        return obj();
                    });
                }
            });
        } catch(YieldPlan yielded) {
            org.slf4j.LoggerFactory.getLogger(getClass()).info("Plan checkpoint yielded days={}",job.payload.path("days").size());
        } catch(RuntimeException failure) {
            if(deferPaused(job,store.read(job.owner,job.project,false))) return;
            trace.end(failure instanceof BusinessException b?"HTTP_"+b.getCode():"EXCEPTION");
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("Project job {} failed: {}",job.id,failure instanceof BusinessException b?kind+" code="+b.getCode()+" cause="+category(b):failure.getClass().getSimpleName());
            finish(job,failures(job)<3?"PENDING":"FAILED");
        } finally {
            org.slf4j.LoggerFactory.getLogger(getClass()).info("R3job kind={} attempt={} elapsedMs={} completedDays={}",
                    kind,job.attempt,(System.nanoTime()-start)/1000000,job.payload.path("days").size());
        }
    }
    /** Short reviewer or validator reason for diagnostics; control characters removed and length capped. */
    static String reason(BusinessException b) {
        String m=b.getMessage()==null?"":b.getMessage().replaceAll("[\\p{Cntrl}]+"," ").trim();
        return m.length()>160?m.substring(0,160):m;
    }
    private static String category(BusinessException b) {
        if(b.getData()!=null&&"pathAudit".equals(b.getData().get("stage"))) return "pathAudit";
        if(b.getMessage()!=null&&b.getMessage().matches("请核对 [a-zA-Z]{1,32}")) return b.getMessage().substring(4);
        return "validationOrGeneration";
    }
    private boolean deferPaused(Job j,ObjectNode p) {
        if(!store.readOnly()&&!Set.of("PAUSED","ARCHIVED").contains(p.path("status").asText())) return false;
        store.db.update("""
                update generation_outbox set state='PENDING',lease_until=null,
                next_at=utc_timestamp(6)
                where id=? and attempts=? and state='RUNNING' and lease_until>utc_timestamp(6)
                """,j.id,j.attempt);
        return true;
    }
    private boolean valid(Job job,ObjectNode p,String kind) {
        return switch(kind) {
            case "path" -> job.id.equals(p.path("planningJob").asText(job.id)) && "DESIGNING".equals(p.path("status").asText());
            case "plan" -> job.id.equals(p.path("planningJob").asText(job.id)) && "PLANNING".equals(p.path("status").asText());
            case "lesson" -> "ACTIVE".equals(p.path("status").asText())&&p.path("planRev").asLong()==job.rev;
            default -> false;
        };
    }
    // A failure on a later day does not consume the retry budget for an earlier checkpoint.
    static int failures(Job j) {
        return Math.max(1,j.attempt-j.payload.path("progressAttempt").asInt(1)+1);
    }
    private int finish(Job j,String state) {
        return store.db.update("""
            update generation_outbox set state=?,payload=if(payload->>'$.kind'='lesson',cast(? as json),payload),lease_until=null,next_at=timestampadd(second,?,utc_timestamp(6))
            where id=? and attempts=? and state='RUNNING' and lease_until>utc_timestamp(6)
            """,state,j.payload.toString(),10*Math.min(3,failures(j))*Math.min(3,failures(j)),j.id,j.attempt);
    }
}
