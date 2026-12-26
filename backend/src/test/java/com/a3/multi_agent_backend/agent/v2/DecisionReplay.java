package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import com.a3.multi_agent_backend.service.ContentSafetyService;
import java.util.concurrent.*;
import java.nio.file.*;

/** Explicit opt-in, synthetic inputs only. Does not run with the default test suite. */
public class DecisionReplay {
    record Case(String group,ObjectNode input,String allowed,String key,int minutes) {}
    static List<Case> cases() {
        var cases=new ArrayList<Case>();
        String[] subjects={"数据结构","法语","成本会计","概率论","线性代数","素描","有机化学","离散数学","经济学","编译原理"};
        String[] terms={"二叉树","阴性名词","固定成本","条件概率","特征向量","透视","同分异构","偏序","边际成本","词法分析"};
        for(int i=0;i<10;i++) {
            var course=subjects[i];
            var p=obj().put("today","2027-01-04").put("status","PROFILING").put("timezone","Asia/Shanghai");
            int n=25+5*i;
            cases.add(new Case("duration",p.deepCopy().put("content","给我规划"+course+"期末复习，完全零基础，目标考到70分。从今天起两周，每天"+n+"分钟。"),"draft",course,14*n));
            cases.add(new Case("aside",p.deepCopy().put("title",course).put("previousQuestion","每天有多少时间？").put("content","打断一下，"+terms[i]+"是什么意思？"),"answer","",0));
            cases.add(new Case("reference",p.deepCopy().put("title",course).put("previousQuestion","是想通过期末，还是打算参加竞赛？").put("content",i%2==0?"后者":"前者"),"ask draft",i%2==0?"竞赛":"期末",0));
            cases.add(new Case("refusal",p.deepCopy().put("title",course).put("previousQuestion","上次考了多少分？").put("content","不想透露成绩，别再问这个了，先保存。"),"save","",0));
            cases.add(new Case("authorize",p.deepCopy().put("content","我零基础，想入门"+course+"，每天"+n+"分钟，不赶时间。你决定第一阶段学多久和达标要求。"),"draft","", -1));
            cases.add(new Case("week",p.deepCopy().put("content","学"+course+"从零开始，只求期末及格。1月4到17日，每周一三五各"+n+"分钟，1月8日请假，其余不学。"),"draft",course,5*n));
            var pending=p.deepCopy().put("status","PROFILE_REVIEW").put("title",course);
            pending.putObject("pending").put("kind","profile").put("draftId","p"+i).put("version",1);
            cases.add(new Case("change",pending.deepCopy().put("content","别确认，"+course+"的学习时间改为从今天起7天每天"+n+"分钟。"),"draft ask","",7*n));
            cases.add(new Case("ambiguous",pending.deepCopy().put("content","同学说可以，我还没决定，先存着。"),"save ask","",0));
            cases.add(new Case("materials",p.deepCopy().put("status","MATERIALS").put("title",course).put("content","我没有资料，用你的知识开始设计路径。"),"materials","",0));
            cases.add(new Case("switch",p.deepCopy().put("title",course).put("content","暂时先暂停"+course+"这个项目，别删除。"),"pause","",0));
        }
        return cases;
    }
    public static void main(String[] args) throws Exception {
        if(!"true".equals(System.getenv("XINGTU_LIVE"))) throw new IllegalStateException();
        var json=new ObjectMapper();
        var pool=Executors.newFixedThreadPool(4);
        var path=Path.of("target","decision-"+System.currentTimeMillis()+".jsonl");
        System.out.println(path);
        var tasks=new ArrayList<Future<?>>();
        try {
            for(int pass=1;pass<=3;pass++) for(var c:cases()) {
                final int trial=pass;
                tasks.add(pool.submit(()->{
                    var models=new AgentModelClients(json,System.getenv("DEEPSEEK_BASE_URL"),System.getenv("DEEPSEEK_API_KEY"),
                            System.getenv("AGENT_DEEPSEEK_MODEL"),"auto","","","","auto");
                    var row=obj().put("group",c.group).put("pass",trial).put("model",System.getenv("AGENT_DEEPSEEK_MODEL"))
                            .put("prompt",hash(TextNode.valueOf(ConversationStep.PROMPT))).put("allowed",c.allowed).put("key",c.key)
                            .put("minutes",c.minutes).put("actionOK",false).put("factOK",false);
                    row.set("input",c.input);
                    long start=System.nanoTime();
                    try {
                        var d=new ConversationStep(models,new ContentSafetyService()).decide(c.input);
                        row.set("decision",d);
                        boolean valid=List.of(c.allowed.split(" ")).contains(d.path("action").asText());
                        int actual=d.at("/calendar/minutes").asInt();
                        boolean fact=(c.minutes==0||actual==c.minutes||c.minutes<0&&actual>0)
                                &&(d.path("facts").toString()+d.path("title")).contains(c.key)
                                &&(!c.group.equals("aside")||d.path("facts").isEmpty());
                        row.put("actionOK",valid).put("factOK",fact);
                    } catch(Exception e) {row.put("failure",e.getClass().getSimpleName());}
                    row.put("ms",(System.nanoTime()-start)/1000000).put("calls",models.capability(AgentModelClients.Role.STAR).get("modelCalls").toString());
                    synchronized(path) {Files.writeString(path,row+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);}
                    return null;
                }));
            }
            for(var f:tasks) f.get();
        } finally {pool.shutdown();}
    }
}
