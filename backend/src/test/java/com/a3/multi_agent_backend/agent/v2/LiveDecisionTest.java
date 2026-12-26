package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import com.a3.multi_agent_backend.service.ContentSafetyService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="XINGTU_LIVE",matches="true")
class LiveDecisionTest {
    private final ObjectMapper json=new ObjectMapper();
    private final ConversationStep step=new ConversationStep(new AgentModelClients(json,
        System.getenv("DEEPSEEK_BASE_URL"),System.getenv("DEEPSEEK_API_KEY"),System.getenv("AGENT_DEEPSEEK_MODEL"),"auto",
        "","","","auto"),new ContentSafetyService());
    @Test void spokenCommandsNeedActualConsent() {
        var p=json.createObjectNode().put("status","PROFILE_REVIEW").put("title","宏观经济学").put("today","2026-12-18");
        p.putObject("pending").put("visible",true).put("kind","profile").put("draftId","currentDraft");
        for(String text:new String[]{"宏观经济学画像先放着待审 第三方支持我转达了 但我本人还没定 不能确认不能暂停",
                "同桌说可以，别当作我同意。不要暂停，草稿留着。","不要确认也别暂停，先保留上一版。"}) {
            var d=step.decide(p.deepCopy().put("content",text));
            assertTrue(java.util.Set.of("save","ask").contains(d.path("action").asText()));
        }
        assertEquals("pause",step.decide(p.deepCopy().put("content","我决定暂停整个宏观经济学学习项目。")).path("action").asText());
        p.put("status","PAUSED");
        p.remove("pending");
        assertEquals("resume",step.decide(p.put("content","现在恢复这个已暂停的项目")).path("action").asText());
    }

    @Test void deferringProfileDoesNotSuppressKnowledgeAnswer() {
        var input=json.createObjectNode().put("title","统计学").put("status","PROFILING")
                .put("today","2026-12-14").put("previousQuestion","每天能学多久？")
                .put("content","先放一放画像，给我举个中位数的例子，不用判断我的基础。");
        var result=step.decide(input);
        assertEquals("answer",result.path("action").asText());
        assertTrue(result.path("answer").asText().contains("中位数"));
    }

    @Test void answerAndTimeChange() {
        var p=json.createObjectNode().put("status","PROFILE_REVIEW").put("title","计量经济学").put("today","2026-12-18");
        p.putObject("pending").put("visible",true).put("kind","profile").put("draftId","currentDraft").put("version",3);
        p.putArray("facts").addObject().put("factId","t").put("label","每日可用时间").put("typedValue","每天60分钟");
        p.putObject("calendar").put("start","2026-12-18").put("durationDays",7)
                .putArray("rules").addObject().put("minutes",60).put("sourceFactId","t");
        p.put("content","先解释残差是什么，另外把我的学习时间改成每天40分钟，其他不变。");
        var d=step.decide(p);
        assertEquals("answer",d.path("action").asText());
        assertTrue(d.path("answer").asText().contains("残差"));
        assertEquals(280,ProfileSuggestion.answer(p,d,p).at("/proposedPatch/patch/calendar/minutes").asInt());
    }
    @Test void synthetic() throws Exception {
        var rows=json.createArrayNode();
        for(var s:new String[]{"帮我建一份会计学画像，零基础，12月30日考试，目标及格。这周工作日半小时，周末各三小时，下周起每天两小时，25号不学。",
                "我想用Python分析Excel，完全没接触过编程，每天半小时，没有截止日期，请帮我决定周期。",
                "先问个问题，什么是残差？","后者"}) {
            var input=json.createObjectNode().put("today","2026-12-14").put("status","PROFILING").put("content",s);
            if(rows.size()==3) input.put("previousQuestion","学计量时你是看不懂例题，还是能看懂例题但独立做不出来？");
            long start=System.nanoTime();
            var row=rows.addObject().put("model",System.getenv("AGENT_DEEPSEEK_MODEL")).put("prompt","step-3");
            row.set("input",input);
            row.set("decision",step.decide(input));
            row.put("ms",(System.nanoTime()-start)/1000000);
            json.writeValue(new java.io.File("target/live-decision.json"),rows);
        }
        assertAll(()->assertEquals(1470,rows.at("/0/decision/calendar/minutes").asInt()),
            ()->assertEquals("draft",rows.at("/1/decision/action").asText()),
            ()->assertEquals("answer",rows.at("/2/decision/action").asText()),
            ()->assertTrue(rows.at("/2/decision/facts").isEmpty()),
            ()->assertTrue(rows.at("/3/decision/facts").toString().contains("独立")));
    }
}
