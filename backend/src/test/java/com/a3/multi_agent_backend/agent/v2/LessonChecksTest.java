package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.obj;

class LessonChecksTest {
    @Test void originalDiagram() {
        String original="""
            本例自拟：8+7。
            补十量：8差2到10。
            从7中取出2根给8，8凑成一捆10根。
            取走量：2根。
            剩余量：7中剩下5根。
            最后：10+5=15。
            文字小棒图：
            8：||||||||
            7：|||||||||  → 取2根给8
            8+2=10；7剩下5
            10+5=15""";
        assertEquals(original.replace("7：|||||||||","7：|||||||"),LessonChecks.display(original));
    }
    @Test void countAndConservation() throws Exception {
        assertEquals("4个：○○○○",LessonChecks.display("4个：○○○"));
        assertEquals("3：● ● ●",LessonChecks.display("3：● ● ● ●"));
        assertEquals("3根：|||  2根：||",LessonChecks.display("3根：||||  2根：||"));
        for(String s:java.util.List.of("| 2 | 5 |","a || b","$|x|$","x: |1|","代码 `print('\\\\n')`"))
            assertEquals(s,LessonChecks.display(s));
        assertNotNull(LessonChecks.error("从7中取走2根，还剩6根"));
        assertNotNull(LessonChecks.error("8＋7＝16"));
        assertNull(LessonChecks.error("8＋7＝15"));
        assertNotNull(LessonChecks.error("3排，每排4个，一共11个"));
        assertNull(LessonChecks.error("3组，每组4根，共12根"));
        assertNotNull(LessonChecks.error("8+7=8+2+6=15"));
        assertNull(LessonChecks.error("8+7=8+2+5=15"));
        assertNotNull(LessonChecks.direction("残差是预测值与实际值之差"));
        assertNull(LessonChecks.direction("残差是实际值减预测值"));
        assertEquals(LessonChecks.examples("8+7"),LessonChecks.examples("7根，第二堆有8根"));
        assertEquals(LessonChecks.examples("5+8"),LessonChecks.examples("8根：||||||||\n2格空：□□\n5根：|||||"));
        assertEquals(LessonChecks.examples("9+4"),LessonChecks.examples("左边摆9根，右边摆4根"));
        assertEquals(LessonChecks.examples("9+5"),LessonChecks.examples("第一行9根，第二行5根"));
        assertNotNull(LessonChecks.error("错样本：8+7，差3是对的，8+3=11，11+4=15"));
        assertNull(LessonChecks.error("错样本：8+7，误说差3。更正：8+2=10；7-2=5；10+5=15"));
        assertEquals(LessonChecks.examples("4+9"),LessonChecks.examples("小明做了9个纸鹤，又做了4个纸鹤。"));
        assertEquals(LessonChecks.examples("6+9"),LessonChecks.examples("第一筐有6个，第二筐有9个。"));
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper();
        var body=obj().put("text",LessonChecks.display("已有8。\\n请补齐。"));
        assertEquals("已有8。\n请补齐。",mapper.readTree(mapper.writeValueAsBytes(body)).path("text").asText());
        assertTrue(LessonChecks.examples("大数9用▮▮▮▮▮▮▮▮▮表示，另一个加数4用◇◇◇◇表示。").contains("4+9"));
        assertTrue(LessonChecks.examples("大数8用小棒▮▮▮▮▮▮▮▮表示，另一个加数7用◇◇◇◇◇◇◇表示。").contains("7+8"));
    }
    @Test void headingCountMustMatchBody() {
        assertNotNull(LessonChecks.headingCount("八笔小店业务分录","先做六笔业务，逐笔写出借贷方向"));
        assertNotNull(LessonChecks.headingCount("六道题巩固","本节完成四道题并自查"));
        assertNull(LessonChecks.headingCount("六笔小店业务分录","先做六笔业务，逐笔写出借贷方向"));
        assertNull(LessonChecks.headingCount("十二步破十法","共12步，逐步核对"));
        assertNull(LessonChecks.headingCount("小店业务分录","先做六笔业务"));
        assertNull(LessonChecks.headingCount("八笔小店业务","示范两笔，自己再做六笔，共八笔"));
        assertNull(LessonChecks.headingCount("破十法一步","第1步拆十"));
    }
    @Test void dayAuditRejectsHeadingCountMismatch() {
        var client=mock(AgentModelClients.class);
        var pass=obj();
        pass.putArray("issues");
        pass.putArray("checks").addObject().put("proof","独立核对").put("feasible",true);
        when(client.json(any(),anyString(),anyString(),anyList())).thenReturn(pass);
        var day=obj().put("title","八笔小店业务回顾").put("objective","独立完成分录");
        day.putArray("units").addObject().put("title","先做六笔业务");
        assertNotNull(SelfStudy.auditDay(client,obj(),day));
        verifyNoInteractions(client);
        day.put("title","六笔小店业务回顾");
        assertNull(SelfStudy.auditDay(client,obj(),day));
    }
    @Test void dayCannotOverrideArithmetic() {
        var client=mock(AgentModelClients.class);
        var pass=obj();
        pass.putArray("issues");
        pass.putArray("checks").addObject().put("proof","独立核对").put("feasible",true);
        when(client.json(any(),anyString(),anyString(),anyList())).thenReturn(pass);
        var day=obj().put("objective","十几拆成十和几，先算十减减数，再与剩余的几合并");
        day.putArray("units").addObject().put("title","破十法");
        for(var title:java.util.List.of("破十法：从十几里先减十再合并剩余","先从被减数中减去10，然后合并个位"))
            assertNotNull(SelfStudy.auditDay(client,obj(),day.put("title",title)));
        assertNull(SelfStudy.auditDay(client,obj(),day.put("title","拆出十，先算十减减数，再合并个位")));
    }
}
