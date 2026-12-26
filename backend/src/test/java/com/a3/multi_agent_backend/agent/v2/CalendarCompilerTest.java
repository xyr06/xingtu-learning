package com.a3.multi_agent_backend.agent.v2;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CalendarCompilerTest {
    ObjectNode compile(String body) throws Exception {
        return CalendarCompiler.compile((ObjectNode)new ObjectMapper().readTree(
            ("{'start':'2026-12-14','end':'2026-12-30','examDate':'2026-12-30',"+body+"}").replace('\'','"')));
    }

    @Test void relativeDays() throws Exception {
        var r=compile("'durationDays':14,'rules':[{'minutes':65}]");
        assertEquals(910,r.get("minutes").asInt());
        assertEquals("2026-12-27",r.get("end").asText());
    }
    @Test void separateDayPartsAndTotalOnly() throws Exception {
        assertEquals(500,compile("'durationDays':10,'rules':[{'slots':[{'slotId':'am','minutes':20},"
                +"{'slotId':'pm','minutes':30}]}]").path("minutes").asInt());
        assertEquals(480,compile("'totalMinutes':480,'rules':[]").path("minutes").asInt());
        assertThrows(IllegalArgumentException.class,()->compile("'rules':[{'minutes':20,'startMinute':0}]"));
        assertThrows(IllegalArgumentException.class,()->compile("'rules':[{'minutes':20,'weekdays':1}]"));
        assertThrows(IllegalArgumentException.class,()->compile("'rules':[{'minutes':20,'slots':{}}]"));
        assertThrows(IllegalArgumentException.class,()->compile("'rules':[{'slots':[{'minutes':20,'slotId':'am','endMinute':200}]}]"));
    }

    @Test void schedule() throws Exception {
        var work="'rules':[{'weekdays':[1,2,3,4,5],'minutes':120}";
        assertEquals(1440,compile(work+"]").get("minutes").intValue());
        assertEquals(1800,compile(work+",{'weekdays':[6],'minutes':180}]").get("minutes").intValue());
        var result=compile("'off':['2026-12-25'],'rules':[{'to':'2026-12-18','minutes':30},"
            +"{'from':'2026-12-19','to':'2026-12-20','minutes':180},{'from':'2026-12-21','minutes':120}]");
        assertEquals(1470,result.get("minutes").intValue());
        assertEquals(15,result.get("days").intValue());
    }

    @Test void capsAndConflicts() throws Exception {
        var r=compile("'totalMinutes':1200,'rules':[]");
        assertEquals(1200,r.get("dates").findValues("minutes").stream().mapToInt(n->n.intValue()).sum());
        assertThrows(IllegalArgumentException.class,()->compile("'rules':[{'minutes':30},{'minutes':60}]"));
        assertThrows(IllegalArgumentException.class,()->compile("'totalMinutes':1200,'rules':[{'minutes':20}]"));
        var slots=compile("'rules':[{'weekdays':[1,3,5],'slots':[{'slotId':'am','minutes':30},"
            +"{'startMinute':1000,'endMinute':1050},{'startMinute':1030,'endMinute':1060}]},"
            +"{'from':'2026-12-14','to':'2026-12-14','minutes':20}]");
        assertEquals(560,slots.get("minutes").intValue());
    }
}
