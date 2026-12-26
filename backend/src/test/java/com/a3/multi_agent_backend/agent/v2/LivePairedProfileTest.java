package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import com.a3.multi_agent_backend.agent.run.*;
import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.node.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import java.nio.file.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

@SpringBootTest(properties={"app.env-imports=optional:file:./.env.m4-unused[.properties]", "agent.runtime.worker-enabled=false"})
@ActiveProfiles("demo")
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="XINGTU_LIVE",matches="true")
class LivePairedProfileTest {
    @Autowired NativeChatAgent legacy;
    @Autowired AgentRunStore runs;
    @Autowired ProjectWorkflow workflow;
    @Autowired ProjectStore store;
    @MockitoSpyBean AgentModelClients models;

    /** Only the three groups with no existing project have a comparable legacy first turn. */
    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="XINGTU_HOLDOUT_PAIR",matches="[0-9]{13}")
    void replayUnboundHoldout() throws Exception {
        var dir=Path.of("target","holdout-"+System.getenv("XINGTU_HOLDOUT_PAIR"));
        var destination=dir.resolve("legacy-"+System.currentTimeMillis()+".jsonl");
        var work=java.util.concurrent.Executors.newFixedThreadPool(3);
        var tasks=new ArrayList<java.util.concurrent.Future<ObjectNode>>();
        try {
            for(String line:Files.readAllLines(dir.resolve("results.jsonl"))) {
                var row=store.json.readTree(line);
                if(!Set.of("goal","slots","total").contains(row.at("/sample/group").asText())) continue;
                assertTrue(row.path("before").isEmpty());
                assertEquals(System.getenv("AGENT_DEEPSEEK_MODEL"),row.path("model").asText());
                tasks.add(work.submit(()->{
                    String owner=id(),sid=id();
                    store.db.update("insert into user(id,mobile,password) values(?,?,?)",owner,owner.substring(0,18),"test-only");
                    store.db.update("insert into chat_session(id,user_id,title) values(?,?,'paired')",sid,owner);
                    var pair=obj().put("pass",row.path("pass").asInt()).put("v2ms",row.path("ms").asLong())
                            .put("v2action",row.at("/response/action").asText()).put("v2facts",row.path("factOK").asBoolean());
                    pair.set("sample",row.get("sample"));
                    long start=System.nanoTime();
                    try {
                        var old=LegacyProfileProbe.run(legacy,runs,store.json,owner,sid,row.at("/sample/text").asText());
                        pair.set("legacy",old);
                    } catch(BusinessException ex) {pair.put("failure",ex.getCode());}
                    return pair.put("legacyMs",(System.nanoTime()-start)/1000000);
                }));
            }
            assertEquals(90,tasks.size());
            int completed=0;
            for(var task:tasks) {
                var row=task.get();
                Files.writeString(destination,row+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
                if(row.hasNonNull("legacy")) completed++;
            }
            assertEquals(90,completed,"旧引擎未完成全部回放");
        } finally {work.shutdownNow();}
    }

    @Test void identicalFirstMessages() throws Exception {
        var path=Path.of("target","paired-profile-"+System.currentTimeMillis()+".jsonl");
        var calls=obj().putArray("calls");
        var current=Thread.currentThread();
        doAnswer(call->{
            if(Thread.currentThread()!=current) return call.callRealMethod();
            var info=calls.addObject().put("prompt",hash(TextNode.valueOf(call.getArgument(0,String.class))));
            var decision=(com.fasterxml.jackson.databind.JsonNode)call.callRealMethod();
            info.set("decision",decision.deepCopy());
            return decision;
        }).when(models).decision(anyString(),anyString(),any());
        var inputs=List.of(
                "为我建立线性代数学习画像。零基础，要通过期末，从今天起连续学习九天，每天四十分钟。",
                "想做一份成本会计的学习画像，学过基础会计，12天后要能独立算分步成本，每日一小时。",
                "请制定概率论复习画像，我只会背公式，想把条件概率的题做对。接下来十天，每天半小时。",
                "帮忙规划数据结构复习，我会链表但树很差。目标80分，未来3周周一到周五各45分钟，周末不学。",
                "建立英语学习画像。词汇量约两千，想提高阅读速度。之后四周一共只能拿出八小时。",
                "准备软件工程期末，没学过，每天一小时，先做学习画像。没截止日期，帮我估一个阶段并说明原因。",
                "帮我建立高等数学学习画像。零基础，从今天起10天，早20分钟晚30分钟，要学会求导。",
                "请做统计学学习画像。学过描述统计，想学假设检验。明天开始七天每天35分钟，不带教材。",
                "制定审计学习画像，刚入门，希望通过考试。我还不清楚时间安排，先存下来。",
                "建立大学物理学习画像。我会微积分，目标学懂力学。未来两周每天本来想学90分钟，改成每天50分钟。");
        int finished=0;
        int[] expected={360,720,300,675,480,-1,500,245,0,700};
        String[] subjects={"线性代数","成本会计","概率论","数据结构","英语","软件工程","高等数学","统计学","审计","大学物理"};
        int index=0;
        for(String text:inputs) {
            var row=obj().put("text",text).put("model",System.getenv("AGENT_DEEPSEEK_MODEL"));
            for(String engine:List.of("legacy","v2")) {
                String owner=id(),sid=id();
                store.db.update("insert into user(id,mobile,password) values(?,?,?)",owner,owner.substring(0,18),"test-only");
                var result=row.putObject(engine);
                calls.removeAll();
                long start=System.nanoTime();
                try {
                    if(engine.equals("legacy")) {
                        store.db.update("insert into chat_session(id,user_id,title) values(?,?,'paired')",sid,owner);
                        result.set("response",LegacyProfileProbe.run(legacy,runs,store.json,owner,sid,text));
                    } else {
                        var response=workflow.chat(owner,obj().put("requestId",id()).put("content",text));
                        result.set("response",response);
                        if(response.has("projectId")) {
                            var state=store.read(owner,required(response,"projectId"),false);
                            for(String field:List.of("facts","calendar","title","status")) result.set(field,state.path(field));
                        }
                        int minutes=result.at("/calendar/minutes").asInt();
                        int budget=expected[index];
                        boolean valid=budget==0?"save".equals(response.path("action").asText()):
                                "PROFILE_REVIEW".equals(result.path("status").asText())&&
                                (budget>0?minutes==budget:minutes>0&&minutes==60*result.at("/calendar/durationDays").asInt());
                        boolean course=result.path("title").asText().contains(subjects[index]);
                        result.put("budgetMatches",valid).put("subjectMatches",course);
                        valid&=course;
                        result.put("matches",valid);
                        if(valid) finished++;
                    }
                } catch(RuntimeException ex) {
                    result.put("failure",ex.getClass().getSimpleName());
                    if(ex instanceof BusinessException b) result.put("code",b.getCode());
                }
                result.put("ms",(System.nanoTime()-start)/1000000);
                result.set("calls",calls.deepCopy());
            }
            row.put("expectedMinutes",expected[index++]);
            Files.writeString(path,row+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
        }
        assertEquals(inputs.size(),finished);
    }
}
