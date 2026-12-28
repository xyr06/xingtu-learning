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
class ProjectRecords {
    private final ProjectStore store;
    @org.springframework.beans.factory.annotation.Autowired EvidenceIndex evidenceIndex;
    ProjectRecords(ProjectStore store) {this.store=store;}

    void note(String user,ObjectNode p,ObjectNode d) {
        String pid=required(p,"projectId"),day=required(d,"dayId");
        if(!store.db.queryForList("select record_id from record_link where record_type='note' and node_id='' and project_id=? and day_id=?",pid,day).isEmpty()) return;
        var summary=new StringBuilder("## 今日重点\n");
        var sources=obj().putArray("sources");
        for(var u:d.get("units")) {
            summary.append("- ").append(u.get("title").asText()).append(" · ").append(u.path("criterion").asText()).append("\n");
            var rows=store.db.queryForList("select blocks_json from lesson_snapshot where unit_id=? and rev=?",
                    String.class,required(u,"unitId"),p.path("planRev").asLong());
            for(var row:rows) for(var b:evidenceIndex.visibleBlocks(user,store.parse(row))) {
                if(b.at("/body/materialId").isTextual()) {
                    sources.addObject().put("sourceId",b.at("/body/materialId").asText()).put("fileRev",b.at("/body/fileRev").asText())
                            .put("page",b.at("/body/sourcePage").asInt()).put("blockId",required(b,"id"));
                }
                if(!Set.of("mastery","formula").contains(b.path("type").asText())) continue;
                if(!b.path("evidenceIds").isEmpty()) continue;
                summary.append(b.at("/body/text").asText()).append("\n");
                sources.addObject().put("unitId",required(u,"unitId")).put("blockId",required(b,"id"));
            }
        }
        var errors=store.db.queryForList("""
            select distinct m.knowledge_point from record_link l join mistake_record m on l.record_id=CAST(m.mistake_id AS BINARY)
            where l.record_type='mistake' and m.user_id=? and l.project_id=? and l.day_id=?
            """,String.class,user,pid,day);
        if(!errors.isEmpty()) summary.append("\n## 待巩固\n").append(String.join("、",errors));
        var note=id();
        String title="学习小结 · "+d.path("title").asText();
        store.db.update("insert into study_note(note_id,user_id,record_date,title,content) values(?,?,?,?,?)",
                note,user,required(d,"date"),title.substring(0,Math.min(100,title.length())),summary.toString());
        store.db.update("insert into record_link(record_type,record_id,project_id,day_id,node_id,source_ref) values('note',?,?,?,'',?)",
                note,pid,day,sources.toString());
        d.put("noteId",note);
    }

    void finishDay(String user,ObjectNode p,ObjectNode day,ObjectNode result) {
        if(!"COMPLETED".equals(day.path("status").asText())||
                !Set.of("GRADED","SKIPPED").contains(day.at("/assessment/status").asText())) return;
        if(!day.has("reviewDecision")) {
            var topics=store.db.query("""
                select m.knowledge_point,m.source_answer_id,i.state_json->'$.result'
                from record_link l join mistake_record m on l.record_id=CAST(m.mistake_id AS BINARY)
                left join practice_instance i on i.id=cast(l.source_ref->>'$.instance' as binary)
                    and i.project_id=l.project_id and i.owner_id=cast(m.user_id as binary)
                where l.record_type='mistake' and m.user_id=? and l.project_id=? and l.day_id=? and l.archived=false
                order by m.knowledge_point
                """,(rs,index)->{
                    String topic=rs.getString(1);
                    if(rs.getString(3)!=null) for(var mark:store.parse(rs.getString(3)).path("results")) {
                        if(!mark.path("questionId").asText().equals(rs.getString(2))) continue;
                        for(var point:mark.path("criteria")) if(point.path("met").isBoolean()&&!point.path("met").asBoolean()) {
                            var focus=ResidualFocus.from(topic+" 未达标："+point.path("criterion").asText());
                            if(focus!=ResidualFocus.GENERAL) return topic+" · "+focus.review;
                        }
                    }
                    return topic;
                },user,required(p,"projectId"),required(day,"dayId")).stream().distinct().toList();
            Adjustments.scheduleReview(p,day,result,topics);
        }
        note(user,p,day);
        result.put("learningStatus","COMPLETED").put("assessmentStatus",day.at("/assessment/status").asText());
        if(day.has("noteId")) result.set("noteId",day.get("noteId"));
        var reminders=result.putArray("reminders");
        if(p.path("materials").isEmpty()) return;
        var shown=p.withObject("/shownReminders");
        var rows=store.db.queryForList("""
            select m.material_id,m.file_rev,m.page_no,m.regions from material_page m join project_material pm
            on pm.material_id=m.material_id and pm.file_rev=m.file_rev join agent_material a on a.id=CAST(m.material_id AS BINARY)
            where pm.project_id=? and a.user_id=? and a.checksum=CAST(pm.file_rev AS BINARY) and a.status='READY' and m.state='READY'
            """,required(p,"projectId"),user);
        for(var row:rows) {
            String key=row.get("material_id")+"-"+row.get("file_rev")+"-"+row.get("page_no");
            if(shown.has(key)||!readyForReminder(p,row.get("material_id").toString())) continue;
            for(var r:store.parse(row.get("regions").toString()).path("regions")) {
                if(!"homework".equals(r.path("blockType").asText())) continue;
                reminders.addObject().put("sourceId",row.get("material_id").toString()).put("fileRev",row.get("file_rev").toString())
                        .put("page",Integer.parseInt(row.get("page_no").toString()));
                shown.put(key,true);
                break;
            }
        }
    }

    static boolean readyForReminder(ObjectNode p,String source) {
        boolean linked=false,hasIncomplete=false;
        for(var candidate:p.at("/plan/days")) {
            boolean finished="COMPLETED".equals(candidate.path("status").asText());
            if(!finished) hasIncomplete=true;
            for(var unit:candidate.path("units")) for(var id:unit.path("materialIds")) {
                if(!source.equals(id.asText())) continue;
                if(!finished) return false;
                linked=true;
            }
        }
        // For older plans without explicit material mapping, never guess a chapter from a filename.
        return linked||!hasIncomplete;
    }

    ObjectNode report(String user,ObjectNode p) {
        return report(user,p,null,null,null);
    }

    ObjectNode report(String user,ObjectNode p,String scope,String dayId,String phaseId) {
        if(scope==null) scope=dayId!=null?"day":phaseId!=null?"phase":"final";
        if("stage".equals(scope)) scope="phase";
        if(!Set.of("day","phase","final").contains(scope)) throw new BusinessException(422,"报告范围不支持");
        if(dayId!=null) {
            var anchor=StudyEvents.day(p,dayId);
            if(phaseId!=null&&!phaseId.equals(anchor.path("phaseId").asText())) throw new BusinessException(422,"阶段不匹配");
            if("phase".equals(scope)) phaseId=anchor.path("phaseId").asText();
        }
        if("day".equals(scope)&&dayId==null||"phase".equals(scope)&&phaseId==null)
            throw new BusinessException(422,"请指定报告日期或阶段");
        var days=obj().arrayNode();
        var ids=new HashSet<String>();
        String pid=required(p,"projectId");
        int minutes=0,actual=0,completed=0,skipped=0,tests=0;
        long actualSeconds=0;
        for(var day:p.at("/plan/days")) {
            String did=day.path("dayId").asText();
            if("day".equals(scope)&&!did.equals(dayId)||"phase".equals(scope)&&!phaseId.equals(day.path("phaseId").asText())) continue;
            days.add(day);
            ids.add(did);
            minutes+=day.path("minutesPlanned").asInt();
            actual+=day.path("minutesDone").asInt();
            actualSeconds+=ProjectController.daySeconds(day);
            completed+=day.path("completedUnits").asInt();
            skipped+=day.path("skippedUnits").asInt();
            if("GRADED".equals(day.at("/assessment/status").asText())) tests++;
        }
        var r=obj().put("minutesPlanned",minutes).put("minutesDone",actual).put("secondsDone",actualSeconds).put("completedUnits",completed)
                .put("skippedUnits",skipped).put("gradedAssessments",tests);
        if(!"final".equals(scope)&&ids.isEmpty()) throw new BusinessException(404,"未找到报告范围");
        r.put("scope",scope).set("days",days);
        r.put("masteryScope","project");
        r.set("mastery",p.path("mastery"));
        var records=store.db.queryForList("""
            select l.record_type recordType,l.record_id recordId,l.node_id nodeId,l.day_id dayId,l.archived,l.due_on dueOn
            from record_link l join learning_project p on p.id=l.project_id
            where l.project_id=? and p.owner_id=?
                and not exists (select 1 from mastery_evidence e where l.record_type='mistake'
                    and e.project_id=l.project_id and e.node_id=l.node_id
                    and e.instance_id=l.source_ref->>'$.instance' and e.evidence->>'$.disposition' in ('ACCEPT','VOID'))
            """,pid,user);
        boolean all="final".equals(scope);
        if(!all) records.removeIf(row->!ids.contains(row.get("dayId")));
        r.set("records",store.json.valueToTree(records));
        var evidence=r.putArray("evidence");
        var adjustments=r.putArray("adjustments");
        var history=r.putArray("reviewHistory");
        for(var source:days) if(source.has("reviewOutcome")) history.add(source.get("reviewOutcome"));
        for(var target:p.at("/plan/days")) {
            var change=target.path("shortReview");
            if(change.isObject()&&ids.contains(change.path("sourceDayId").asText())) {
                var active=((ObjectNode)change).deepCopy().put("state","APPLIED").put("budgetDeltaMinutes",0)
                        .put("canUndo","ACTIVE".equals(p.path("status").asText())&&!Adjustments.locked(target))
                        .put("expectedVersion",p.path("version").asLong());
                adjustments.add(active);
                history.add(active);
            }
        }
        store.db.query("""
                select e.node_id,e.evidence,i.paper,
                    date_format(a.occurred_at,'%Y-%m-%dT%H:%i:%s.%fZ'),i.state_json->'$.result'
                from mastery_evidence e join practice_instance i on i.id=e.instance_id and i.project_id=e.project_id
                left join attempt_event a on a.instance_id=i.id and a.payload->>'$.kind'='submit'
                where e.project_id=? and i.owner_id=? and not exists (
                    select 1 from mastery_evidence newer where newer.project_id=e.project_id
                    and newer.node_id=e.node_id and newer.instance_id=e.instance_id and newer.rev>e.rev)
                order by a.occurred_at,e.instance_id,e.node_id
                """,rs->{
            var paper=store.parse(rs.getString(3));
            String did=paper.path("dayId").asText(),node=rs.getString(1);
            if(!all&&!ids.contains(did)) return;
            var item=store.parse(rs.getString(2)).put("nodeId",node).put("dayId",did)
                    .put("submittedAt",rs.getString(4));
            var questions=paper.path("questions");
            for(int index=0;index<questions.size();index++) {
                var q=questions.get(index);
                if(!node.equals(q.path("nodeId").asText())) continue;
                item.put("questionIndex",index).set("questionId",q.path("questionId"));
                item.set("unitId",q.path("unitId"));
                if(rs.getString(5)!=null) {
                    var score=store.parse(rs.getString(5)).path("results").path(index);
                    if("VOID".equals(item.path("disposition").asText())) item.putNull("correct").putNull("score");
                    else if(score.path("correct").equals(item.path("correct")))
                        for(String field:List.of("score","feedback","errorType","parts","rawScore","maxScore","criteria","reviewFeedback","disposition"))
                            if(score.hasNonNull(field)) item.set(field,score.get(field));
                }
                break;
            }
            item.put("nextStep","VOID".equals(item.path("disposition").asText())?"本题作废，请重新练习":
                    !item.path("correct").asBoolean()?"回看错因并重做":
                    item.path("hints").asInt()>0?"不看提示再做一道同类题":"尝试独立迁移");
            evidence.add(item);
        },pid,user);
        return r;
    }
}
