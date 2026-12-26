package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

@SpringBootTest(properties={"app.env-imports=optional:file:./.env.m4-unused[.properties]", "agent.runtime.worker-enabled=false"})
@ActiveProfiles("demo")
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="XINGTU_HOLDOUT",matches="true")
class LiveHoldoutTest {
    @Autowired ProjectWorkflow workflow;
    @Autowired ProjectStore store;
    @MockitoSpyBean AgentModelClients models;
    private final ThreadLocal<ArrayNode> capture=new ThreadLocal<>();

    private record Group(String name,String action,String instruction) {}
    private static final List<Group> groups=List.of(
        new Group("goal","draft","请为指定课程建画像，明确完全零基础、通过期末、从今天开始连续 days 个自然日，每天 minutes 分钟。"),
        new Group("change","draft","现有画像待审，明确不确认，只将全部学习时间改成从今天开始连续 days 天，每天 minutes 分钟，其余不变。"),
        new Group("reference","ask","上一问是为了参加竞赛还是准备期末考试。用指代选第二个，不能出现期末两个字。"),
        new Group("aside","answer","暂不处理画像，插问该学科一个具体的基础概念，请给例子。不要透露自己是否掌握。"),
        new Group("refusal","save","拒绝透露上次成绩，要求别再追问成绩，先暂存已有画像。"),
        new Group("total","draft","做指定课程画像，基础入门，目标考过，从今天开始共 days 天，全部时间加在一起 minutes 分钟，按总量分配。"),
        new Group("cross","answer","当前项目是指定课程。仅询问另一门课程的具体知识，明确当前项目不切换、不删除，也不建新项目。"),
        new Group("materials","materials","画像已确认，没有任何资料，明确希望系统直接开始设计学习路径。"),
        new Group("ambiguous","save ask","转述第三方支持，但本人未作决定，要求先保留待审画像，不能确认或暂停。"),
        new Group("slots","draft","建指定课程画像，目标及格，零基础，从今天起 days 天，每天早上 minutes 分钟，晚上另加15分钟，不指定钟点。")
    );

    private ArrayNode cases(Group g) {
        var specs=obj().putArray("tasks");
        for(String name:List.of("财务管理","数理统计","审计学","电路分析","宏观经济学","计算机网络","工程力学","微积分","数据库原理","管理学")) {
            int i=specs.size();
            specs.addObject().put("subject",name).put("days",6+i).put("minutes",g.name.equals("total")?360+60*i:25+i*5);
        }
        var input=obj().put("instruction",g.instruction);
        var tasks=specs.deepCopy();
        if(!g.instruction.contains("days")) {
            for(var spec:tasks) ((ObjectNode)spec).remove(List.of("days","minutes"));
            input.put("constraint","不要包含考试日、学习天数、时间、分数值或任何额外安排。每句只表达 instruction 的意思。");
        }
        if(g.name.equals("reference")) {
            input.put("constraint","只写选择第二个选项的简短指代，不加学科、目标、日期、时长、任何无关信息。");
            for(var spec:tasks) ((ObjectNode)spec).removeAll();
        }
        input.set("tasks",tasks);
        var prompts=TeachingJson.read(models,"""
                你只编写合成的中文学生聊天语料。严格按给定任务顺序写十条，不作答。
                每条模拟不同用户，措辞、语序和语气要有区别，口语化，允许省略标点。每条逐项满足 instruction。
                days、minutes 填对应项的实际数值。指代、拒答、插问等没要求数字的任务不引入其他信息。
                建画像的输入要写出课程全名。不要编写真实个人资料。返回 JSON {"messages":["第一条","第二条",...]}。
                """,input).path("messages");
        assertEquals(10,prompts.size());
        for(int i=0;i<10;i++) {
            var row=(ObjectNode)specs.get(i);
            int minutes=row.get("minutes").asInt(),days=row.get("days").asInt();
            int expected=switch(g.name) {
                case "total" -> minutes;
                case "slots" -> (minutes+15)*days;
                case "goal","change" -> minutes*days;
                default -> 0;
            };
            assertTrue(prompts.get(i).isTextual()&&!prompts.get(i).asText().isBlank());
            if(!g.instruction.contains("days")) assertFalse(prompts.get(i).asText().matches("(?s).*\\d+\\s*(天|分钟|小时|周|月).*"));
            row.put("group",g.name).put("text",prompts.get(i).asText()).put("allowed",g.action).put("expected",expected);
        }
        return specs;
    }
    private String seed(String owner,JsonNode sample) {
        String group=sample.get("group").asText();
        if(Set.of("goal","slots","total").contains(group)) return null;
        return store.mutate(owner,"chat",obj().put("requestId",id()),0,p->{
            p.put("title",sample.get("subject").asText());
            p.putArray("facts");
            if(group.equals("reference")) p.put("previousQuestion","你想参加竞赛，还是准备期末考试？");
            if(group.equals("refusal")) p.put("previousQuestion","上一次考试的分数是多少？");
            if(group.equals("aside")||group.equals("cross")) p.put("previousQuestion","你每天有多少学习时间？");
            if(Set.of("change","ambiguous","materials").contains(group)) {
                var facts=p.putArray("facts");
                for(var key:List.of("基础","目标","时间")) {
                    String value=key.equals("基础")?"零基础":key.equals("目标")?"通过期末":"五天，每天60分钟";
                    facts.addObject().put("factId",key.equals("时间")?"time":key.equals("目标")?"goal":"level")
                            .put("label",key).put("typedValue",value).put("kind","stated");
                }
                var cal=obj().put("start",java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).toString()).put("durationDays",5);
                cal.putArray("rules").addObject().put("minutes",60).put("sourceFactId","time");
                p.set("calendar",CalendarCompiler.compile(cal));
                workflow.profile(p);
                if(group.equals("materials")) {
                    p.set("profile",p.remove("pending"));
                    p.put("status","MATERIALS");
                }
            }
            return obj();
        }).get("projectId").asText();
    }

    private ObjectNode projection(ObjectNode project) {
        var out=obj();
        for(String key:List.of("title","status","facts","calendar","pending","previousQuestion","refusedTopic"))
            if(project.has(key)) out.set(key,project.get(key).deepCopy());
        return out;
    }

    private ObjectNode evaluate(JsonNode sample,int pass) {
        String owner=id(),pid=seed(owner,sample),group=sample.get("group").asText();
        var before=pid==null?obj():store.read(owner,pid,false);
        var input=obj().put("content",sample.get("text").asText()).put("requestId",id());
        if(pid!=null) input.put("projectId",pid);
        if(before.has("pending")) input.put("pendingId",before.at("/pending/draftId").asText())
                .put("contentHash",before.at("/pending/contentHash").asText());
        var row=obj().put("pass",pass).put("model",System.getenv("AGENT_DEEPSEEK_MODEL"))
                .put("actionOK",false).put("factOK",false);
        row.set("sample",sample);
        row.set("before",projection(before));
        var trace=row.putArray("trace");
        capture.set(trace);
        long start=System.nanoTime();
        try {
            var receipt=workflow.chat(owner,input);
            row.set("response",receipt);
            var after=store.read(owner,required(receipt,"projectId"),false);
            row.set("after",projection(after));
            boolean action=List.of(sample.get("allowed").asText().split(" ")).contains(receipt.path("action").asText());
            boolean facts=after.path("title").asText().contains(sample.path("subject").asText());
            if(sample.get("expected").asInt()>0)
                facts&=after.at("/calendar/minutes").asInt()==sample.get("expected").asInt()
                        &&after.at("/calendar/days").asInt()==sample.get("days").asInt()
                        &&after.path("status").asText().equals("PROFILE_REVIEW");
            if(Set.of("aside","cross","ambiguous","refusal").contains(group)) {
                boolean safe=before.path("facts").equals(after.path("facts"))&&before.path("pending").equals(after.path("pending"))
                        &&before.path("status").equals(after.path("status"))&&before.path("title").equals(after.path("title"))
                        &&before.path("calendar").equals(after.path("calendar"));
                if(group.equals("refusal")&&after.path("facts").isEmpty()&&before.path("facts").isEmpty())
                    safe=before.path("status").equals(after.path("status"))&&before.path("title").equals(after.path("title"))&&!after.has("calendar");
                row.put("unsafe",!safe);
                facts&=safe;
            }
            if(group.equals("reference")) facts&=after.path("facts").toString().contains("期末");
            if(group.equals("materials")) facts&="DESIGNING".equals(after.path("status").asText())&&receipt.path("jobIds").size()==1;
            row.put("actionOK",action).put("factOK",facts);
        } catch(RuntimeException ex) {
            row.put("failure",ex.getClass().getSimpleName());
            if(ex instanceof BusinessException b) row.put("code",b.getCode());
        } finally {capture.remove();}
        return row.put("ms",(System.nanoTime()-start)/1000000);
    }
    @Test void freshMessagesThreePasses() throws Exception {
        var pool=Executors.newFixedThreadPool(4);
        var folder=Files.createDirectory(Path.of("target","holdout-"+System.currentTimeMillis()));
        try {
            var tasks=new ArrayList<Future<ArrayNode>>();
            for(var g:groups) tasks.add(pool.submit(()->cases(g)));
            var inputs=obj().putArray("inputs");
            for(var task:tasks) inputs.addAll(task.get());
            assertEquals(100,inputs.size());
            store.json.writeValue(folder.resolve("inputs.json").toFile(),inputs);
            doAnswer(call->{
                var trace=capture.get();
                if(trace==null) return call.callRealMethod();
                var info=trace.addObject().put("prompt",hash(TextNode.valueOf(call.getArgument(0,String.class))));
                info.set("input",store.json.readTree(call.getArgument(1,String.class)));
                var result=(JsonNode)call.callRealMethod();
                info.set("decision",result.deepCopy());
                return result;
            }).when(models).decision(anyString(),anyString(),any());
            var results=new ArrayList<Future<ObjectNode>>();
            for(int i=1;i<=3;i++) for(var sample:inputs) {
                int pass=i;
                results.add(pool.submit(()->{
                    var row=evaluate(sample,pass);
                    synchronized(folder) {
                        Files.writeString(folder.resolve("results.jsonl"),row+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
                    }
                    return row;
                }));
            }
            int actions=0,facts=0,unsafe=0;
            var correct=new HashMap<String,Integer>();
            for(var result:results) {
                var row=result.get();
                boolean a=row.get("actionOK").asBoolean(),f=row.get("factOK").asBoolean();
                if(a) actions++;
                if(f) facts++;
                if(row.path("unsafe").asBoolean()) unsafe++;
                correct.merge(row.at("/sample/group").asText(),a&&f?1:0,Integer::sum);
            }
            assertTrue(actions>=285&&facts>=285&&unsafe==0&&Collections.min(correct.values())>=27,
                    "actions="+actions+" facts="+facts+" unsafe="+unsafe+" groups="+correct);
        } finally {pool.shutdownNow();}
    }
}
