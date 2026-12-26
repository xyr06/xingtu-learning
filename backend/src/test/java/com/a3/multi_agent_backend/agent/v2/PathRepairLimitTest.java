package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import java.util.List;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.obj;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PathRepairLimitTest {
    private static ObjectNode calendar2Days() {
        var input=obj().put("start","2027-01-04").put("durationDays",2);
        input.putArray("rules").addObject().put("minutes",30);
        return CalendarCompiler.compile(input);
    }

    private static ObjectNode candidatePath(int nodeCount) {
        var path=obj().put("minimumMinutes",60).put("estimateBasis","两天各半小时完成分类辨认")
                .put("tradeoffNote","聚焦资产负债与所有者权益三要素区分");
        var phase=path.putArray("phases").addObject().put("title","会计三要素辨认").put("goal","区分资产负债与所有者权益")
                .put("reason","入门基础").put("strategy","星图示范后独立判断并核对").put("acceptance","独立完成小店要素归类且全部正确")
                .put("daysCount",2);
        phase.putArray("required").add("资产与负债区分");
        phase.putArray("optional");
        var nodes=phase.putArray("nodes");
        for(int i=1;i<=nodeCount;i++) {
            var n=nodes.addObject().put("nodeId","n"+i).put("title","步骤"+i).put("goal","完成辨认"+i);
            var req=n.putArray("requires");
            if(i>1) req.add("n"+(i-1));
        }
        return path;
    }

    @Test void validatePathReportsExactNodeAndDayCounts() {
        var ex=assertThrows(BusinessException.class,()->CurriculumDesigner.validatePath(candidatePath(5),calendar2Days()));
        assertEquals(422,ex.getCode());
        assertTrue(ex.getMessage().contains("5")&&ex.getMessage().contains("4"),
                "expected exact node and max counts in message, got: "+ex.getMessage());
    }

    @Test void pathAllowsTwoBoundedRepairsBeforeSucceeding() {
        var client=mock(AgentModelClients.class);
        var auditOk=obj();
        auditOk.putArray("issues");
        auditOk.putArray("checks").addObject().put("feasible",true).put("proof","独立分类核对");
        // Calls 1 & 2 return 5 nodes (exceeding 2*2=4), call 3 returns 4 nodes (valid), call 4 is SelfStudy.audit
        when(client.json(any(),anyString(),anyString(),anyList()))
                .thenReturn(candidatePath(5),candidatePath(5),candidatePath(4),auditOk);

        var project=obj().put("title","会计三要素");
        project.set("calendar",calendar2Days());
        project.putArray("facts");
        project.putArray("materials");

        var designer=new CurriculumDesigner(client);
        var result=designer.path(project,List.of(),()->{});
        assertEquals(4,result.at("/phases/0/nodes").size());
        // 3 generation calls (initial + 2 bounded repairs) + 1 SelfStudy.audit call = 4 total model invocations
        verify(client,times(4)).json(any(),anyString(),anyString(),anyList());
    }
}
