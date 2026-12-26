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
import java.util.concurrent.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="XINGTU_LIVE",matches="true")
class LiveTeachingTest {
    record Topic(String title,String objective,String criterion,String example) {}
    final List<Topic> topics=List.of(
        new Topic("一元线性回归","计算带符号残差及残差平方和","独立说明残差和与平方和的差别，区分预测与因果",
            "残差为实际值减预测值。观察值 10、15、20，预测值 8、17、19。"),
        new Topic("Python 数据清洗","用 Python 清洗含缺失值和零的销售金额列表","正确处理零、空值和非法字符串，交付可运行函数与断言",
            "输入销售金额列表为 [0, None, '12.50', 'bad']，只跳过缺失和无法解析的条目，保留零。"),
        new Topic("基础会计","编制不含税的赊购与还款会计分录","按永续盘存制，分别列示两笔业务借贷双方，核对余额",
            "原材料已验收入库，价款 3000 元未付。次日银行转账偿还 1200 元。忽略税费。")
    );

    @Test void matrix() throws Exception {
        var pool=Executors.newFixedThreadPool(3);
        var tasks=new ArrayList<Future<Boolean>>();
        var json=new ObjectMapper();
        Path dir=Files.createDirectories(Path.of("target","teaching-"+System.currentTimeMillis()));
        try {
            for(int index=0;index<18;index++) {
                int i=index;
                tasks.add(pool.submit(()->{
                    var topic=topics.get(i/6);
                    var level=List.of("第一次接触，先解释每个术语","能跟做示范，独立时容易忽略边界条件","可独立完成基本题，要求纠错和迁移").get(i%6/2);
                    boolean supplied=i%2!=0;
                    var p=obj().put("title",topic.title);
                    p.putArray("facts").addObject().put("label","基础").put("typedValue",level);
                    var day=p.putObject("plan").putArray("days").addObject().put("dayId","day");
                    var unit=day.putArray("units").addObject().put("unitId","unit").put("title",topic.title)
                            .put("objective",topic.objective).put("criterion",topic.criterion).put("minutes",15);
                    unit.put("exampleLanguage",i/6==1?"python":"none");
                    unit.putArray("nodeIds").add("n");
                    unit.putArray("activities").add("动手预测").add("对照例题过程并验算").add("独立迁移").add("自查错因");
                    var trace=obj().putArray("attempts");
                    var client=new AgentModelClients(json,System.getenv("DEEPSEEK_BASE_URL"),System.getenv("DEEPSEEK_API_KEY"),
                            System.getenv("AGENT_DEEPSEEK_MODEL"),"auto","","","","auto") {
                        @Override public JsonNode json(Role role,String system,String user,List<String> images) {
                            var result=super.json(role,system,user,images);
                            var row=trace.addObject().put("prompt",hash(TextNode.valueOf(system)));
                            row.set("response",result.deepCopy());
                            try {
                                row.set("corrections",json.readTree(user).path("corrections"));
                            } catch(java.io.IOException invalid) {throw new AssertionError(invalid);}
                            return result;
                        }
                    };
                    var author=new UnitAuthor(client);
                    author.evidence=new EvidenceIndex(null) {
                        @Override List<Region> regions(ObjectNode state) {
                            return supplied?List.of(new Region("sample",hash(TextNode.valueOf(topic.example)),1,1,"text",topic.example,1)):List.of();
                        }
                    };
                    var row=obj().put("index",i).put("level",level).put("subject",topic.title).put("supplied",supplied);
                    if(supplied) row.put("source",topic.example);
                    long start=System.nanoTime();
                    boolean reference=false;
                    try {
                        var lesson=author.write(p,"unit");
                        row.set("lesson",lesson);
                        for(var block:lesson.path("blocks")) if(block.at("/body/materialId").isTextual()) reference=true;
                    } catch(RuntimeException failure) {
                        row.put("failure",failure instanceof BusinessException b?b.getCode():500);
                        if(failure instanceof BusinessException b) row.put("reason",b.getMessage());
                    }
                    row.put("calls",client.capability(AgentModelClients.Role.STAR).get("modelCalls").toString());
                    row.put("ms",(System.nanoTime()-start)/1000000).put("reference",reference);
                    row.set("attempts",trace);
                    json.writeValue(dir.resolve(i+".json").toFile(),row);
                    return row.has("lesson")&&supplied==reference;
                }));
            }
            int good=0;
            for(var task:tasks) if(task.get()) good++;
            if("true".equals(System.getenv("XINGTU_SYNTHETIC_AUDIT"))) TeachingAudit.reviewSyntheticLessons(dir);
            assertEquals(18,good,"讲义发布与资料引用覆盖");
        } finally {pool.shutdownNow();}
    }
}
