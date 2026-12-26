package com.a3.multi_agent_backend.agent.v2;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

/** Read-only recommendation. A missed unit keeps its original day and completion history. */
final class CatchUp {
    private CatchUp() {}

    static void suggest(ObjectNode project,String today,ObjectNode response) {
        JsonNode current=null;
        var backlog=new ArrayList<JsonNode>();
        var days=new HashMap<String,JsonNode>();
        var needed=new HashSet<String>();
        for(var day:project.at("/plan/days")) {
            String date=day.path("date").asText();
            if(date.isEmpty()||date.compareTo(today)>0) continue;
            if(date.equals(today)) current=day;
            for(var unit:day.path("units")) {
                if(Set.of("SKIPPED","COMPLETED").contains(unit.path("status").asText())) continue;
                if(date.equals(today)) {
                    for(var node:unit.path("nodeIds")) needed.add(node.asText());
                } else {
                    backlog.add(unit);
                    days.put(required(unit,"unitId"),day);
                }
            }
        }
        if(backlog.isEmpty()) return;
        var nodes=new ArrayList<JsonNode>();
        for(var phase:project.at("/path/phases")) phase.path("nodes").forEach(nodes::add);
        // Path validation requires every prerequisite to appear earlier in this order.
        Collections.reverse(nodes);
        for(var node:nodes) if(needed.contains(node.path("nodeId").asText()))
            for(var prior:node.path("requires")) needed.add(prior.asText());
        var selected=backlog.get(0);
        boolean prerequisite=false;
        outer: for(var unit:backlog) for(var node:unit.path("nodeIds"))
            if(needed.contains(node.asText())) {
                selected=unit;
                prerequisite=true;
                break outer;
            }
        var original=days.get(required(selected,"unitId"));
        int available=0;
        if(current!=null&&!Adjustments.locked(current))
            available=Math.max(0,current.path("reviewMinutes").asInt()-current.at("/shortReview/new/minutes").asInt());
        int minutes=selected.path("minutes").asInt();
        boolean fits=minutes>0&&minutes<=available;
        var item=response.withArray("catchUps").addObject().put("projectId",required(project,"projectId"))
                .put("projectTitle",ProjectLifecycle.title(project)).put("dayId",required(original,"dayId"))
                .put("date",required(original,"date")).put("unitId",required(selected,"unitId"))
                .put("unitTitle",required(selected,"title")).put("minutes",minutes).put("missedUnits",backlog.size())
                .put("prerequisite",prerequisite).put("availableReviewMinutes",available).put("withinReviewBudget",fits)
                .put("reason",prerequisite?"今日内容依赖此前未完成的学习":"此前有未完成的学习")
                .put("suggestion",fits?"可用今日剩余订正时间补学":"可另选时间补学或申请调整计划，原安排不变");
        if(prerequisite&&fits&&!response.has("continueItem")) response.set("continueItem",item.deepCopy());
    }
}
