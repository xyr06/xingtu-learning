package com.a3.multi_agent_backend.agent.v2;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;
import static org.junit.jupiter.api.Assertions.*;

class CatchUpTest {
    @Test void prioritizesTransitivePrerequisitesWithoutChangingHistory() {
        var p=obj().put("projectId","p").put("title","电路");
        var phases=p.putObject("path").putArray("phases");
        var nodes=phases.addObject().putArray("nodes");
        nodes.addObject().put("nodeId","a");
        nodes.addObject().put("nodeId","b").putArray("requires").add("a");
        phases.addObject().putArray("nodes").addObject().put("nodeId","c").putArray("requires").add("b");
        var days=p.putObject("plan").putArray("days");
        var prior=days.addObject().put("dayId","old").put("date","2026-12-12");
        add(prior,"other","IN_PROGRESS");
        add(prior,"b","SKIPPED");
        add(prior,"a","NOT_STARTED");
        var today=days.addObject().put("dayId","new").put("date","2026-12-14").put("reviewMinutes",10);
        today.putObject("assessment").put("status","PENDING");
        add(today,"c","NOT_STARTED");
        var before=p.deepCopy();
        var r=obj();
        CatchUp.suggest(p,"2026-12-14",r);
        assertEquals("a",r.at("/continueItem/unitId").asText());
        assertEquals(2,r.at("/catchUps/0/missedUnits").asInt());
        assertEquals(p,before);
        today.putObject("shortReview").putObject("new").put("minutes",5);
        r=obj();
        CatchUp.suggest(p,"2026-12-14",r);
        assertFalse(r.has("continueItem"));
        assertEquals(5,r.at("/catchUps/0/availableReviewMinutes").asInt());
        r=obj();
        CatchUp.suggest(p,"2026-12-13",r);
        assertFalse(r.has("continueItem"));
        assertFalse(r.at("/catchUps/0/prerequisite").asBoolean());
        assertEquals("other",r.at("/catchUps/0/unitId").asText());
    }

    private void add(ObjectNode day,String id,String status) {
        day.withArray("units").addObject().put("status",status).put("title",id).put("unitId",id)
                .put("minutes",10).putArray("nodeIds").add(id);
    }
}
