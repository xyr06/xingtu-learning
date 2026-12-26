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
class Reallocation {
    private final ProjectStore store;
    Reallocation(ProjectStore store) {this.store=store;}

    int protectedDays(ObjectNode project) {
        var used=new HashSet<>(store.db.queryForList(
                "select distinct paper->>'$.dayId' from practice_instance where project_id=?",
                String.class,required(project,"projectId")));
        var days=project.at("/plan/days");
        for(int i=days.size()-1;i>=0;i--) {
            var d=days.get(i);
            String id=required(d,"dayId");
            if(Adjustments.locked(d)||d.has("shortReview")||used.contains(id)
                    ||id.equals(project.at("/anchor/dayId").asText())) return i+1;
        }
        return 0;
    }

    private static int capacity(int minutes) {
        int available=minutes-Math.max(1,minutes/18);
        return Math.min(available/7,(available-Math.max(1,minutes/6))/4);
    }

    // Each stage occupies a contiguous range. Retain one predecessor per feasible end.
    private record Range(int end, Range previous) {}
    private static int[] boundaries(List<List<JsonNode>> stages,JsonNode dates,int start) {
        int[] capacity=new int[dates.size()+1];
        for(int i=start;i<dates.size();i++) {
            int minutes=dates.get(i).path("minutes").asInt();
            if(capacity(minutes)<1) throw new BusinessException(422,"当天不足以安排一节讲练和检测",
                    Map.of("date",required(dates.get(i),"date"),"missingMinutes",8-minutes));
            capacity[i+1]=capacity[i]+capacity(minutes);
        }
        Map<Integer,Range> reachable=new TreeMap<>();
        reachable.put(start,new Range(start,null));
        int maxDays=0;
        for(var stage:stages) {
            maxDays+=stage.size();
            Map<Integer,Range> next=new TreeMap<>();
            int last=start;
            for(var range:reachable.values()) {
                int first=Arrays.binarySearch(capacity,range.end+1,capacity.length,capacity[range.end]+stage.size());
                if(first<0) first=-first-1;
                int limit=Math.min(dates.size(),range.end+stage.size());
                for(int j=Math.max(first,last+1);j<=limit;j++) next.put(j,new Range(j,range));
                last=Math.max(last,limit);
            }
            reachable=next;
        }
        Range tail=reachable.get(dates.size());
        if(tail==null) throw new BusinessException(422,"请调整可用日期或时长，每天至少一个单元，阶段不能混排",
                Map.of("availableDays",dates.size()-start,"minimumStages",stages.size(),"remainingUnits",maxDays,
                        "missingUnitSlots",Math.max(0,maxDays-capacity[dates.size()])));
        int[] ends=new int[stages.size()];
        for(int i=ends.length-1;i>=0;i--,tail=tail.previous) ends[i]=tail.end;
        return ends;
    }

    private static Set<String> removals(ObjectNode p,JsonNode requested,ObjectNode delta,int start) {
        if(requested.isMissingNode()||requested.isArray()&&requested.isEmpty()) return Set.of();
        if(!requested.isArray()) throw new BusinessException(422,"请逐项指定要移除的单元");
        var ids=new LinkedHashSet<String>();
        for(var item:requested) {
            if(!item.isTextual()||item.asText().isBlank()||!ids.add(item.asText()))
                throw new BusinessException(422,"请核对单元编号，不能重复或为空");
        }
        var removed=delta.putArray("removedUnits");
        var dropped=new LinkedHashSet<String>();
        var kept=new HashSet<String>();
        int index=0;
        for(var day:p.at("/plan/days")) {
            for(var unit:day.path("units")) {
                boolean remove=ids.contains(required(unit,"unitId"));
                if(remove) {
                    if(index<start) throw new BusinessException(409,"不能移除已锁定日期的单元");
                    removed.add(unit.deepCopy());
                }
                for(var node:unit.path("nodeIds")) (remove?dropped:kept).add(node.asText());
            }
            index++;
        }
        if(removed.size()!=ids.size()) throw new BusinessException(422,"请从当前计划选择要移除的单元");
        dropped.removeAll(kept);
        var found=new HashSet<String>();
        for(var phase:p.at("/path/phases")) {
            int remaining=0;
            for(var node:phase.path("nodes")) {
                if(dropped.contains(required(node,"nodeId"))) {
                    found.add(required(node,"nodeId"));
                    continue;
                }
                remaining++;
                for(var dep:node.path("requires")) if(dropped.contains(dep.asText()))
                    throw new BusinessException(422,"保留的知识点仍需前置内容",Map.of(
                            "requiredNodeId",dep.asText(),"dependentNodeId",required(node,"nodeId")));
            }
            if(remaining==0) throw new BusinessException(422,"不可清空整个阶段，请重新设计学习路径");
        }
        if(!found.equals(dropped)) throw stale(p);
        dropped.forEach(delta.putArray("removedNodeIds")::add);
        delta.put("risk","移除的内容将不再安排讲练和考查，可能影响原学习目标。最低预算沿用原路径估算。");
        return ids;
    }

    void preview(ObjectNode p,ObjectNode delta,JsonNode requested) {
        var before=p.at("/plan/days");
        var dates=delta.at("/new/dates");
        int start=protectedDays(p);
        var proposed=delta.putArray("proposedDays");
        for(int i=0;i<start;i++) {
            var d=before.get(i);
            if(i>=dates.size()||!d.get("date").equals(dates.get(i).get("date"))
                    ||d.path("minutes").asInt()!=dates.get(i).path("minutes").asInt())
                throw new BusinessException(409,"请保留已学、已安排复习或已有作答的日期和时长");
            proposed.add(d.deepCopy());
        }
        var excluded=removals(p,requested,delta,start);
        if(excluded.isEmpty()&&delta.at("/old/dates").equals(dates)) throw new BusinessException(422,"学习日期和预算没有变化");
        var stages=new LinkedHashMap<String,List<JsonNode>>();
        var originals=new HashMap<String,List<JsonNode>>();
        for(int i=start;i<before.size();i++) {
            var d=before.get(i);
            String phase=required(d,"phaseId");
            originals.computeIfAbsent(phase,k->new ArrayList<>()).add(d);
            var future=stages.computeIfAbsent(phase,k->new ArrayList<>());
            for(var unit:d.path("units")) if(!excluded.contains(required(unit,"unitId"))) future.add(unit);
        }
        if(stages.values().stream().anyMatch(List::isEmpty))
            throw new BusinessException(422,"每个未完成阶段至少保留一个待学单元");
        int[] ends=boundaries(new ArrayList<>(stages.values()),dates,start);
        int phaseIndex=0;
        for(var entry:stages.entrySet()) {
            int end=ends[phaseIndex++],offset=0,dayNo=0;
            var units=entry.getValue();
            var days=originals.get(entry.getKey());
            int available=0;
            for(int i=proposed.size();i<end;i++) available+=capacity(dates.get(i).path("minutes").asInt());
            while(proposed.size()<end) {
                int i=proposed.size(),remaining=units.size()-offset;
                var date=dates.get(i);
                int minutes=date.path("minutes").asInt(),slots=capacity(minutes);
                int count=Math.min(remaining-(end-i-1),(int)Math.ceil((double)remaining*slots/available));
                available-=slots;
                int review=Math.max(1,minutes/18),test=Math.max(count*3,minutes/6),study=minutes-review-test;
                var day=proposed.addObject().put("dayIndex",i+1).put("date",required(date,"date"))
                        .put("dayId",dayNo<days.size()?required(days.get(dayNo),"dayId"):id())
                        .put("phaseId",entry.getKey()).put("stageTitle",days.get(0).path("stageTitle").asText())
                        .put("minutes",minutes).put("minutesPlanned",minutes).put("reviewMinutes",review)
                        .put("totalUnits",count).put("completedUnits",0).put("status","NOT_STARTED");
                dayNo++;
                day.putObject("assessment").put("minutes",test).put("status","PENDING")
                        .put("scope",i+1==dates.size()?"final":i+1==end?"phase":"daily");
                var items=day.putArray("units");
                var titles=new StringJoiner("、");
                var goals=new StringJoiner("；");
                for(int j=0;j<count;j++) {
                    ObjectNode u=units.get(offset++).deepCopy();
                    u.remove("lessonRev");
                    items.add(u.put("ordinal",j+1).put("minutes",study/count+(j<study%count?1:0)));
                    titles.add(required(u,"title"));
                    goals.add(required(u,"objective"));
                }
                day.put("title",titles.toString()).put("objective",goals.toString());
            }
        }
        if(p.path("path").has("minimumMinutes")) {
            ObjectNode estimate=p.get("path").deepCopy();
            CurriculumDesigner.updateBudget(estimate,delta.get("new"));
            delta.set("budgetOptions",estimate.get("budgetOptions"));
            delta.set("deficitMinutes",estimate.get("deficitMinutes"));
        }
        var affected=(ArrayNode)delta.path("affected");
        for(int i=start;i<Math.max(before.size(),proposed.size());i++) {
            var d=affected.addObject();
            if(i<before.size()) d.put("old",required(before.get(i),"date")).put("oldDayId",required(before.get(i),"dayId"));
            if(i<proposed.size()) d.put("new",required(proposed.get(i),"date")).put("dayId",required(proposed.get(i),"dayId"));
        }
        delta.put("kind","REALLOCATE").put("protectedDays",start)
                .put("minuteDifference",delta.at("/new/minutes").asInt()-delta.at("/old/minutes").asInt());
    }

    ObjectNode apply(ObjectNode p,ObjectNode delta) {
        int start=delta.path("protectedDays").asInt();
        if(start!=protectedDays(p)) throw stale(p);
        long previous=p.path("planRev").asLong(),rev=p.get("version").asLong();
        String pid=required(p,"projectId");
        var plan=(ObjectNode)p.get("plan");
        var days=delta.get("proposedDays");
        var cal=delta.get("new");
        plan.set("days",days.deepCopy());
        plan.put("totalMinutes",cal.get("minutes").asInt()).put("totalStudyDays",days.size());
        var path=(ObjectNode)p.get("path");
        path.put("totalMinutes",cal.get("minutes").asInt()).put("totalStudyDays",days.size());
        if(path.has("minimumMinutes")) CurriculumDesigner.updateBudget(path,cal);
        p.set("calendar",cal);
        p.put("planRev",rev);
        var removed=new HashSet<String>();
        delta.path("removedNodeIds").forEach(n->removed.add(n.asText()));
        int index=0;
        for(var node:p.at("/path/phases")) {
            var phase=(ObjectNode)node;
            if(!removed.isEmpty()) {
                var nodes=(ArrayNode)phase.get("nodes");
                for(int j=nodes.size()-1;j>=0;j--)
                    if(removed.contains(required(nodes.get(j),"nodeId"))) nodes.remove(j);
            }
            var dates=phase.putArray("days");
            int minutes=0;
            while(index<days.size()&&phase.get("phaseId").equals(days.get(index).get("phaseId"))) {
                minutes+=days.get(index).get("minutes").asInt();
                dates.add(cal.get("dates").get(index++));
            }
            if(dates.isEmpty()) throw stale(p);
            phase.put("daysCount",dates.size()).put("minutes",minutes).put("dateRange",
                    required(dates.get(0),"date")+" — "+required(dates.get(dates.size()-1),"date"));
        }
        if(index!=days.size()) throw stale(p);
        store.db.update("insert into availability_rule values(?,?,?)",pid,rev,cal.toString());
        var result=delta.deepCopy().put("requiresConfirmation",false).put("applied",true);
        var jobs=result.putArray("jobIds");
        for(int i=0;i<days.size();i++) {
            var day=days.get(i);
            int order=0;
            for(var unit:day.path("units")) {
                String uid=required(unit,"unitId");
                store.db.update("insert into study_unit values(?,?,?,?,?,?)",uid,pid,required(day,"dayId"),rev,++order,unit.toString());
                if(i<start) {
                    int copied=store.db.update("""
                            insert into lesson_snapshot(unit_id,rev,input_hash,blocks_json,verified_at)
                            select unit_id,?,input_hash,blocks_json,verified_at from lesson_snapshot where unit_id=? and rev=?
                            """,rev,uid,previous);
                    if(copied==0&&!Adjustments.locked(day)) jobs.add(store.prepareLesson(p,uid,10));
                } else if(i<start+4) jobs.add(store.prepareLesson(p,uid,10+i-start));
            }
        }
        p.remove("adjustment");
        p.set("lastAdjustment",delta);
        return result;
    }
}
