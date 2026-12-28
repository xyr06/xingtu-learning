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
class StudyEvents {
    private final ProjectStore store;
    @org.springframework.beans.factory.annotation.Autowired ProjectRecords records;
    StudyEvents(ProjectStore store) {this.store=store;}

    static ObjectNode day(JsonNode p,String id) {
        for(var d:p.has("days")?p.get("days"):p.at("/plan/days")) if(id.equals(required(d,"dayId"))) return (ObjectNode)d;
        throw new BusinessException(404,"学习日不可用");
    }

    ObjectNode apply(String user,ObjectNode input) {
        if(!input.hasNonNull("requestId")) input.put("requestId",required(input,"eventId"));
        var p=store.read(user,required(input,"projectId"),false);
        return store.mutate(user,"study",input,input.path("expectedVersion").asLong(p.get("version").asLong()),current->{
            if(!current.path("planRev").equals(p.path("planRev"))) throw stale(current);
        },state->{
            if(!"ACTIVE".equals(state.path("status").asText())) throw stale(state);
            var d=day(state,required(input,"dayId"));
            boolean wasComplete="COMPLETED".equals(d.path("status").asText());
            var data=input.path("payload");
            String kind=required(input,"kind");
            var now=Instant.now();
            switch(kind) {
                case "START_TIMER" -> {
                    if(!d.has("runningSince")) d.put("runningSince",now.toString());
                }
                case "PAUSE","PAUSE_TIMER" -> {
                    if(d.has("runningSince")) interval(d,Instant.parse(d.remove("runningSince").asText()),now);
                }
                case "EXTERNAL_TIME" -> {
                    try {interval(d,Instant.parse(required(data,"start")),Instant.parse(required(data,"end")));}
                    catch(DateTimeException ex) {throw new BusinessException(422,"请核对起止时间");}
                }
                case "SKIP_TEST" -> {
                    var a=(ObjectNode)d.get("assessment");
                    if(!"PENDING".equals(required(a,"status"))) throw stale(state);
                    a.put("status","SKIPPED");
                }
                case "COMPLETE_UNIT","START_UNIT","SKIP_UNIT","RESUME_UNIT","READ","ANCHOR" -> {
                    String uid=required(input,"unitId");
                    var spec=UnitAuthor.unit(state,uid);
                    if(!spec.get("dayId").equals(d.get("dayId"))) throw new BusinessException(404,"单元与日期不符");
                    int completed=0,skipped=0;
                    for(var unit:d.get("units")) {
                        var u=(ObjectNode)unit;
                        if(uid.equals(required(u,"unitId"))) {
                            if(kind.equals("COMPLETE_UNIT")) u.put("status","COMPLETED");
                            else if(!"COMPLETED".equals(required(u,"status"))) {
                                if(kind.equals("SKIP_UNIT")) u.put("status","SKIPPED");
                                else if(kind.equals("START_UNIT")||kind.equals("RESUME_UNIT")) u.put("status","IN_PROGRESS");
                            }
                        }
                        if("COMPLETED".equals(required(u,"status"))) completed++;
                        if("SKIPPED".equals(required(u,"status"))) skipped++;
                    }
                    d.put("completedUnits",completed).put("skippedUnits",skipped)
                            .put("status",completed==d.get("units").size()?"COMPLETED":"IN_PROGRESS");
                    var previous=state.path("anchor");
                    var anchor=uid.equals(previous.path("unitId").asText())?(ObjectNode)previous:
                            state.putObject("anchor").put("unitId",uid).put("dayId",required(d,"dayId"));
                    if(data.has("blockId")&&!data.get("blockId").equals(anchor.get("blockId")))
                        anchor.remove(List.of("parameters","selectedCell","offset"));
                    for(String k:List.of("blockId","offset","selectedCell","revision"))
                        if(data.has(k)) anchor.set(k,data.get(k));
                    if(data.has("parameters")) {
                        var params=RegressionDemo.parameters(data.get("parameters"));
                        var rows=store.db.queryForList("select blocks_json from lesson_snapshot where unit_id=? and rev=?",
                                String.class,uid,state.path("planRev").asLong());
                        boolean found=false;
                        for(var row:rows) for(var block:store.parse(row).path("blocks"))
                            if("scatterRegression".equals(block.at("/body/component").asText())&&
                                    required(block,"id").equals(required(anchor,"blockId"))) found=true;
                        if(!found) throw new BusinessException(404,"演示位置不可用");
                        anchor.set("parameters",params);
                    }
                }
                default -> throw new BusinessException(422,"不支持的学习事件");
            }
            store.db.update("insert into study_event values(?,?,?,utc_timestamp(6))",required(state,"projectId"),
                    required(input,"requestId"),input.toString());
            var result=obj().put("ok",true).put("kind",kind);
            if(!wasComplete&&"COMPLETED".equals(d.path("status").asText())) {
                var jobs=result.putArray("jobIds");
                int remaining=4;
                for(var next:state.at("/plan/days")) {
                    if("COMPLETED".equals(next.path("status").asText())) continue;
                    if(remaining==0) break;
                    for(var unit:next.path("units"))
                        if(!"COMPLETED".equals(unit.path("status").asText()))
                            jobs.add(store.prepareLesson(state,required(unit,"unitId"),14-remaining));
                    remaining--;
                }
            }
            records.finishDay(user,state,d,result);
            result.set("day",d);
            return result;
        });
    }

    static void interval(ObjectNode day,Instant start,Instant end) {
        if(!start.isBefore(end)||end.isAfter(Instant.now())||Duration.between(start,end).compareTo(Duration.ofDays(1))>0)
            throw new BusinessException(422,"请核对补录时间");
        var segments=new TreeMap<Instant,Instant>();
        for(var pair:day.path("intervals")) segments.put(Instant.parse(pair.get(0).asText()),Instant.parse(pair.get(1).asText()));
        segments.merge(start,end,(a,b)->a.isAfter(b)?a:b);
        var intervals=day.putArray("intervals");
        Duration elapsed=Duration.ZERO;
        Instant last=Instant.MIN;
        for(var e:segments.entrySet()) {
            var a=e.getKey().isAfter(last)?e.getKey():last;
            if(a.isBefore(e.getValue())) {
                last=e.getValue();
                elapsed=elapsed.plus(Duration.between(a,last));
                intervals.addArray().add(a.toString()).add(last.toString());
            }
        }
        day.put("minutesDone",elapsed.toMinutes()).put("secondsDone",elapsed.toSeconds());
    }
}
