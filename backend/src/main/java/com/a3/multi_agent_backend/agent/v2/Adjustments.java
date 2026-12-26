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
class Adjustments {
    private final ProjectStore store;
    Adjustments(ProjectStore store) {this.store=store;}

    @org.springframework.beans.factory.annotation.Autowired EvidenceIndex evidence;

    @org.springframework.beans.factory.annotation.Autowired Reallocation reallocation;

    private static void active(ObjectNode p) {
        if(!"ACTIVE".equals(p.path("status").asText())) throw stale(p);
    }

    // Dates alone can change without invalidating teaching content or completed answers.
    ObjectNode propose(String owner,String pid,ObjectNode input) {
        input.put("projectId",pid);
        return store.mutate(owner,"reschedule",input,input.path("expectedVersion").asLong(-1),p->{
            active(p);
            if(!(input.path("calendar") instanceof ObjectNode rules)) throw new BusinessException(422,"请提供完整时间规则");
            ObjectNode cal;
            try {cal=CalendarCompiler.compile(rules);}
            catch(DateTimeException|IllegalArgumentException e) {throw new BusinessException(422,"请核对日期和可用时长。"+e.getMessage());}
            var dates=cal.path("dates");
            var days=p.at("/plan/days");
            var delta=obj().put("adjustmentId",id()).put("kind","RESCHEDULE").put("reason",required(input,"reason"))
                    .put("version",p.get("version").asLong()).put("requiresConfirmation",true);
            delta.set("old",p.path("calendar"));
            delta.set("new",cal);
            var affected=delta.putArray("affected");
            if(input.has("removeUnitIds")&&!BooleanNode.TRUE.equals(input.get("redistribute")))
                throw new BusinessException(422,"移除内容需要先申请重新分配");
            if(input.path("redistribute").isBoolean()&&input.get("redistribute").asBoolean()) {
                reallocation.preview(p,delta,input.path("removeUnitIds"));
                delta.put("contentHash",hash(delta));
                p.set("adjustment",delta);
                return delta.deepCopy();
            }
            int protectedDays=reallocation.protectedDays(p);
            if(dates.size()!=days.size()) throw new BusinessException(422,"学习日数量变化，需要重新分配单元",
                    Map.of("availableDays",dates.size(),"plannedDays",days.size(),"minuteDifference",
                            cal.get("minutes").asInt()-p.at("/calendar/minutes").asInt()));
            for(int i=0;i<days.size();i++) {
                var day=days.get(i);
                var date=dates.get(i);
                String from=required(day,"date"),to=required(date,"date");
                int change=date.get("minutes").asInt()-day.get("minutes").asInt();
                if(change!=0) throw new BusinessException(422,to+" 与原任务相差 "+Math.abs(change)+" 分钟，需重新分配讲练时间",
                        Map.of("date",to,"minuteDifference",change));
                if(from.equals(to)) continue;
                if(i<protectedDays) throw new BusinessException(409,from+" 已开始，不能移动已学记录");
                affected.addObject().put("dayId",required(day,"dayId")).put("old",from).put("new",to);
            }
            if(affected.isEmpty()) throw new BusinessException(422,"没有需要移动的学习日");
            delta.put("contentHash",hash(delta));
            p.set("adjustment",delta);
            return delta.deepCopy();
        });
    }

    static boolean locked(JsonNode day) {
        if(day.has("runningSince")||!day.path("intervals").isEmpty()||day.path("secondsDone").asLong()>0||day.path("minutesDone").asLong()>0||day.has("noteId")
                ||!"PENDING".equals(day.at("/assessment/status").asText())
                ||!"NOT_STARTED".equals(day.path("status").asText("NOT_STARTED"))) return true;
        for(var u:day.path("units")) if(!"NOT_STARTED".equals(u.path("status").asText())) return true;
        return false;
    }

    ObjectNode confirm(String owner,String aid,ObjectNode input) {
        input.put("adjustmentId",aid);
        long version=input.path("expectedVersion").asLong(-1);
        return store.mutate(owner,"confirmAdjustment",input,version,p->{
            active(p);
            if(!(p.path("adjustment") instanceof ObjectNode delta)||!aid.equals(delta.path("adjustmentId").asText())
                    ||version!=delta.path("version").asLong()||!required(input,"contentHash").equals(delta.path("contentHash").asText()))
                throw stale(p);
            if("REALLOCATE".equals(delta.path("kind").asText())) return reallocation.apply(p,delta);
            if("MATERIALS".equals(delta.path("kind").asText())) return evidence.apply(owner,p,delta);
            var dates=delta.at("/new/dates");
            var days=p.at("/plan/days");
            for(int i=0;i<days.size();i++) ((ObjectNode)days.get(i)).set("date",dates.get(i).get("date"));
            int index=0;
            for(var ph:p.at("/path/phases")) {
                var phase=(ObjectNode)ph;
                int count=phase.path("days").size();
                var updated=phase.putArray("days");
                for(int i=0;i<count;i++) updated.add(dates.get(index++));
                if(count>0) phase.put("dateRange",required(updated.get(0),"date")+" — "+required(updated.get(count-1),"date"));
            }
            p.set("calendar",delta.get("new"));
            store.db.update("insert into availability_rule values(?,?,?)",required(p,"projectId"),p.get("version").asLong(),delta.get("new").toString());
            p.remove("adjustment");
            p.set("lastAdjustment",delta);
            return delta.deepCopy().put("requiresConfirmation",false).put("applied",true);
        });
    }

    static void scheduleReview(ObjectNode p,ObjectNode day,ObjectNode result,List<String> topics) {
        if(topics.isEmpty()||day.has("reviewDecision")) return;
        boolean found=false;
        for(var next:p.at("/plan/days")) {
            if(next==day) {found=true;continue;}
            if(!found||locked(next)||next.has("shortReview")) continue;
            int minutes=Math.min(next.path("reviewMinutes").asInt(),5);
            if(minutes<1) continue;
            var delta=obj().put("adjustmentId",id()).put("kind","SHORT_REVIEW").put("reason","用原订正时间复习上次错题")
                    .put("version",p.get("version").asLong()).put("requiresConfirmation",false).put("applied",true)
                    .put("sourceDayId",required(day,"dayId")).put("dayId",required(next,"dayId"));
            delta.putArray("affected").add(required(next,"dayId"));
            delta.putNull("old");
            var target=delta.putObject("new").put("minutes",minutes).put("withinReviewBudget",true);
            var items=target.putArray("topics");
            topics.stream().distinct().limit(Math.min(2,minutes)).forEach(items::add);
            ((ObjectNode)next).set("shortReview",delta);
            day.put("reviewDecision",required(delta,"adjustmentId"));
            result.set("adjustment",delta);
            return;
        }
        day.putObject("reviewOutcome").put("state","NOT_APPLIED").put("sourceDayId",required(day,"dayId"))
                .put("applied",false).put("reason","没有可用的后续订正时段，错题保留在复习清单")
                .put("version",p.path("version").asLong()).set("topics",obj().arrayNode().addAll(
                        topics.stream().map(TextNode::valueOf).toList()));
    }

    ObjectNode undo(String owner,String aid,ObjectNode input) {
        input.put("adjustmentId",aid);
        return store.mutate(owner,"undoReview",input,input.path("expectedVersion").asLong(-1),p->{
            active(p);
            for(var day:p.at("/plan/days")) if(aid.equals(day.at("/shortReview/adjustmentId").asText())) {
                if(locked(day)) throw new BusinessException(409,"已开始学习，保留当时的复习安排");
                var change=(ObjectNode)((ObjectNode)day).remove("shortReview");
                var source=StudyEvents.day(p,required(change,"sourceDayId"));
                source.set("reviewOutcome",change.put("state","UNDONE").put("applied",false)
                        .put("undoneVersion",p.path("version").asLong()).put("budgetDeltaMinutes",0));
                return obj().put("adjustmentId",aid).put("undone",true);
            }
            throw new BusinessException(404,"复习调整不可用");
        });
    }
}
