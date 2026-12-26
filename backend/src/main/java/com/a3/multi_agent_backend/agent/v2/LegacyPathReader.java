package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

/** Legacy readers see only the confirmed plan and previously verified lesson snapshots. */
@Service
public class LegacyPathReader {
    private final ProjectStore store;
    private final EvidenceIndex evidence;

    LegacyPathReader(ProjectStore store,EvidenceIndex evidence) {
        this.store=store;
        this.evidence=evidence;
    }

    private ObjectNode project(String pid) {
        if(pid==null||pid.isBlank()) return null;
        String owner=ProjectController.owner();
        if(store.db.queryForList("select id from learning_project where id=? and owner_id=? and status<>'LEGACY'",
                String.class,pid,owner).isEmpty()) return null;
        return store.read(owner,pid,false);
    }

    public Map<String,Object> read(String pid,boolean todayOnly) {
        var p=project(pid);
        if(p==null) return null;
        var days=p.at("/plan/days");
        var result=new LinkedHashMap<String,Object>();
        result.put("profileId",pid);
        result.put("pathId",pid);
        result.put("courseName",ProjectLifecycle.title(p));
        result.put("readOnly",true);
        result.put("status",p.path("status").asText());
        result.put("version",p.path("planRev").asLong());
        result.put("overview",p.at("/path/overview").asText(p.path("title").asText()));
        result.put("dailyPlanStatus",days.isEmpty()?"pending":"generated");
        var plans=obj().putArray("plans");
        var phases=obj().putArray("phases");
        for(var phase:p.at("/path/phases")) {
            var summary=phases.addObject();
            for(String field:List.of("phaseId","title","goal","daysCount","minutes","dateRange"))
                if(phase.has(field)) summary.set(field,phase.get(field));
        }
        result.put("phases",phases);
        result.put("milestones",phases);
        result.put("displayMilestones",phases);
        var now=LocalDate.now(ZoneId.of(required(p,"timezone")));
        int completed=0,elapsed=0;
        result.put("todayPlan",null);
        for(var day:days) {
            LocalDate date=LocalDate.parse(required(day,"date"));
            if(!date.isAfter(now)) elapsed++;
            if("COMPLETED".equals(day.path("status").asText())) completed++;
            if(todayOnly&&!now.equals(date)) continue;
            var plan=dayView(day);
            plans.add(plan);
            if(now.equals(date)) result.put("todayPlan",plan);
        }
        if(!todayOnly) {
            result.put("dailyPlans",plans);
            result.put("displayDailyPlans",plans);
        }
        if(!days.isEmpty()) {
            String start=required(days.get(0),"date"),end=required(days.get(days.size()-1),"date");
            result.put("pathStartDate",start);
            result.put("pathEndDate",end);
            result.put("startDate",start);
            result.put("endDate",end);
        }
        result.put("plannedDays",days.size());
        result.put("pathTotalDays",days.size());
        result.put("completedPlanDays",completed);
        result.put("pathElapsedDays",elapsed);
        result.put("completionProgress",completed*100/Math.max(1,days.size()));
        result.put("pathProgress",result.get("completionProgress"));
        result.put("scheduleProgress",elapsed*100/Math.max(1,days.size()));
        return result;
    }

    private ObjectNode dayView(JsonNode day) {
        int minutes=day.path("minutes").asInt();
        var plan=obj().put("dailyPlanId",required(day,"dayId")).put("milestoneId",day.path("phaseId").asText())
                .put("date",required(day,"date")).put("title",day.path("title").asText())
                .put("knowledgePoint",day.path("title").asText()).put("expectedOutcome",day.path("objective").asText())
                .put("estimatedMinutes",minutes).put("actualMinutes",day.path("minutesDone").asInt()).put("readOnly",true);
        var tasks=plan.putArray("tasks");
        var indexes=plan.putArray("completedTaskIndexes");
        var detail=plan.putObject("dayDetail").put("budgetMinutes",minutes).put("plannedMinutes",day.path("minutesPlanned").asInt(minutes))
                .put("date",required(day,"date")).put("readOnly",true);
        var units=detail.putArray("units");
        for(var unit:day.path("units")) {
            String title=unit.path("title").asText();
            if("COMPLETED".equals(unit.path("status").asText())) indexes.add(tasks.size());
            tasks.add(title);
            var projected=units.addObject();
            for(String key:List.of("unitId","title","minutes","objective","criterion","status","activities"))
                if(unit.has(key)) projected.set(key,unit.get(key));
        }
        int rate=indexes.size()*100/Math.max(1,tasks.size());
        return plan.put("completionRate",rate).put("status",rate==100?"completed":rate>0?"in_progress":"todo");
    }

    public JsonNode guide(String pid,String did) {
        var p=project(pid);
        if(p==null) return null;
        var day=StudyEvents.day(p,did);
        var result=obj().put("readOnly",true);
        var sections=result.putArray("sections");
        String owner=ProjectController.owner();
        for(var unit:day.path("units")) {
            var snapshots=store.db.queryForList("select blocks_json from lesson_snapshot where unit_id=? and rev=?",
                    String.class,required(unit,"unitId"),p.path("planRev").asLong());
            if(snapshots.isEmpty()) continue;
            var explanation=new StringJoiner("\n");
            var example=new StringJoiner("\n");
            var check=new StringJoiner("\n");
            var sources=obj().putArray("sources");
            for(var block:evidence.visibleBlocks(owner,store.parse(snapshots.get(0)))) {
                if(block.path("sourceUnavailable").asBoolean()) continue;
                String text=block.at("/body/text").asText("");
                if(text.isBlank()) continue;
                switch(block.path("type").asText()) {
                    case "case" -> example.add(text);
                    case "mastery" -> check.add(text);
                    case "paragraph","heading" -> explanation.add(text);
                    default -> {continue;}
                }
                if(block.at("/body/materialId").isTextual()) sources.addObject()
                        .put("materialId",block.at("/body/materialId").asText()).put("page",block.at("/body/sourcePage").asInt());
            }
            if(explanation.length()+example.length()==0) continue;
            sections.addObject().put("title",unit.path("title").asText()).put("explanation",explanation.toString())
                    .put("example",example.toString()).put("check",check.length()==0?unit.path("criterion").asText():check.toString())
                    .set("sources",sources);
        }
        if(sections.isEmpty()) throw new BusinessException(409,"当前没有可回看的讲义");
        result.put("partial",sections.size()!=day.path("units").size());
        return result.put("contextHash",hash(sections));
    }
}
