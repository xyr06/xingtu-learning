package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import com.fasterxml.jackson.databind.node.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceCheckTest {
    static final String LAKE="计量经济学讲义。青湖校车样本：实际乘客23人，预测乘客19人。残差等于实际值减预测值，23减19等于4，正残差表示低估。负残差表示高估。";
    static final String HILL="计量经济学练习。松岭快线的实际人数为14，预测为17，残差为负3。两条线的残差分别为4和负3，残差平方和为16加9等于25。平方可以避免正负相抵。";
    static final String NORTH="青岚站：水温17摄氏度。用温度计测量水温，表示水的冷热程度。";
    static final String SOUTH="赤石站：水深17厘米。用刻度尺测量水深，表示水面到河床的垂直距离。";
    @Test void alternativeMeasurementLabels() {
        var sources=obj();
        for(String noun:new String[]{"载客","载客量","上车人数","搭乘人数","乘车人数"}) {
            String page="冬青快线实际"+noun+"23人，预测乘客19人。残差为4。";
            sources.putObject("new").put("text",page);
            assertTrue(SourceCheck.supports("冬青实际23，预测19，23−19=4。",page,sources,"new"));
            assertFalse(SourceCheck.supports("冬青实际19，预测23，19−23=−4。",page,sources,"new"));
            assertTrue(SourceCheck.usesSource("实际23，预测19。",sources));
        }
    }
    @Test void singleRecordForecast() {
        assertFalse(SourceCheck.directionMatches("14−17＝−3，属于低估",HILL));
        assertTrue(SourceCheck.directionMatches("14−17＝−3，属于高估",HILL));
        assertFalse(SourceCheck.directionMatches("正残差说明高估",LAKE));
        assertTrue(SourceCheck.directionMatches("正残差说明低估",LAKE));
    }
    @Test void sameNumberDifferentStations() {
        var sources=obj();
        sources.putObject("a").put("text",NORTH);
        sources.putObject("b").put("text",SOUTH);
        assertTrue(SourceCheck.supports("青岚站水温17摄氏度",NORTH,sources,"a"));
        assertFalse(SourceCheck.supports("青岚站水深17厘米",NORTH,sources,"a"));
        assertFalse(SourceCheck.supports("赤石站水深17厘米",NORTH,sources,"a"));
        assertFalse(SourceCheck.supports("青岚站、赤石站均为17",SOUTH,sources,"b"));
        assertTrue(SourceCheck.usesSource("青岚站水温17摄氏度",sources));
    }
    @Test void mismatchedSamePage() {
        // 5805c33b638540f8bd4f0d585b85cec4
        String claim="练手：松岭快线实际14人，预测17人。你来写14－17＝负3，并判断这是低估还是高估。自查只看三处：一是算式是不是“实际－预测”，二是结果符号对不对（14减17得负数），三是方向说明对不对（预测17比实际14多，估多了，是负残差、高估）。";
        var sources=obj();
        sources.putObject("lake").put("page",1).put("text",LAKE);
        sources.putObject("hill").put("page",1).put("text",HILL);
        assertEquals("lake",SourceCheck.requestedRecord("只用青湖这条线路举例，残差为什么为正？",sources));
        assertNull(SourceCheck.requestedRecord("只用青湖和松岭两条线路",sources));
        assertNull(SourceCheck.requestedRecord("请用两份资料的实际数据",sources));
        assertFalse(SourceCheck.supports("青湖实际23预测19；反过来实际14预测17",LAKE,sources,"lake"));
        assertFalse(SourceCheck.supports(claim,LAKE,sources,"lake"));
        assertTrue(SourceCheck.usesSource("正残差4平方得16，负3平方得9，平方和25",sources));
        assertTrue(SourceCheck.usesSource("本例自拟。青湖实到23人、预测19人",sources));
        assertTrue(SourceCheck.supports(claim,HILL,sources,"hill"));
        assertTrue(SourceCheck.supports("松岭快线实际人数14，预测17，残差按实际减预测为14−17＝−3，方向为负。平方和16＋9＝25。",HILL,sources,"hill"));
        assertTrue(SourceCheck.supports("松岭快线实际人数14，预测人数17，残差＝实际数值−预测数值＝14−17＝−3。",HILL,sources,"hill"));
        assertFalse(SourceCheck.usesSource("残差等于实际值减预测值，分别求平方和。",sources));
        assertFalse(SourceCheck.supports("按实际减预测为17−14＝3",HILL,sources,"hill"));
        assertFalse(SourceCheck.supports("按实际减预测为14−17＝3",HILL,sources,"hill"));
        assertFalse(SourceCheck.supports("预测为14，按实际减预测为14−17＝−3",HILL,sources,"hill"));
        for(String wrong:new String[]{"松岭快线实际23人，预测19人","青湖23-19=4，松岭14-17=-3","实际23，预测19，23-19=5","实际19，预测23","青湖4×4＝17","青湖实际23，4＋9＝12"})
            assertFalse(SourceCheck.supports(wrong,LAKE,sources,"lake"));
        sources.putObject("other").put("text","无关资料");
        assertFalse(SourceCheck.supports(claim,"无关资料",sources,"other"));
        assertFalse(SourceCheck.supports("14−17＝−3","无关资料",sources,"other"));
    }
}
