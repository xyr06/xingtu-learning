package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import com.a3.multi_agent_backend.common.BusinessException;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LongScopeTest {
    @Test void endCorrectionAndPrioritySurviveExtraction() {
        var client=mock(AgentModelClients.class);
        var renewals=new AtomicInteger();
        var sources=obj().putArray("materials");
        sources.addObject().put("sourceId","a").put("priority",1).put("title","大纲");
        sources.addObject().put("sourceId","b").put("priority",2).put("title","讲义");
        String last="修订：排除插值法。";
        var regions=new ArrayList<EvidenceIndex.Region>();
        for(int i=1;i<=20;i++) regions.add(new EvidenceIndex.Region("a","v1",i,1,"text","甲".repeat(1000)+(i==20?last:""),1));
        regions.add(new EvidenceIndex.Region("a","v1",21,1,"homework","课后习题",1));
        regions.add(new EvidenceIndex.Region("b","v2",2,1,"text","插值法必考。",2));
        when(client.json(any(),anyString(),anyString(),anyList())).thenAnswer(inv->{
            String body=inv.getArgument(2);
            assertFalse(body.contains("课后习题"));
            var result=obj();
            if(body.contains("passages")) {
                boolean tail=body.contains(last);
                result.putArray("quotes").addObject().put("ref",tail?"R20":"R1").put("text",tail?last:"甲甲");
            } else {
                assertTrue(body.contains(last));
                result.putArray("conflicts").addObject().put("topic","插值法").put("left","R20")
                        .put("right","R21").put("preferred","R20").put("reason","依据R20排除");
            }
            return result;
        });
        var outline=obj().putArray("outline");
        var report=ScopeReview.assess(client,sources,regions,outline,renewals::incrementAndGet);
        assertEquals(2,renewals.get());
        assertEquals(20,report.at("/coverage/0/reviewedRegions").asInt());
        assertTrue(report.at("/coverage/0/compressed").asBoolean());
        assertEquals(20,report.at("/conflicts/0/left/page").asInt());
        assertEquals("依据《大纲》第20页排除",report.at("/conflicts/0/reason").asText());
        assertTrue(outline.toString().contains(last));
    }

    @Test void inventedExcerptCannotBeCited() {
        var client=mock(AgentModelClients.class);
        var sources=obj().putArray("materials");
        sources.addObject().put("sourceId","a");
        var bad=obj();
        bad.putArray("quotes").addObject().put("ref","R1").put("text","虚构");
        when(client.json(any(),anyString(),anyString(),anyList())).thenReturn(bad);
        var regions=List.of(new EvidenceIndex.Region("a","v1",1,1,"text","甲".repeat(31000),1));
        assertThrows(BusinessException.class,()->ScopeReview.assess(client,sources,regions));
        verify(client,times(2)).json(any(),anyString(),anyString(),anyList());
    }
}
