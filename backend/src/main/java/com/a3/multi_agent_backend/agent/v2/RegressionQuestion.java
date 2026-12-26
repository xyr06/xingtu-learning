package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

/** A calculator owns the prompt, key and intermediate values as one unit. */
final class RegressionQuestion {
    private RegressionQuestion() {}

    static String metric(JsonNode context) {
        if(!context.path("prior").isEmpty()) return "";
        var unit=context.path("unit");
        String course=context.path("course").asText().toLowerCase(Locale.ROOT);
        if(!course.contains("线性回归")&&!course.contains("ols")&&!"ols".equals(unit.path("exampleTool").asText())) return "";
        String goal=unit.path("title").asText()+" "+unit.path("objective").asText();
        if(goal.contains("预测")&&goal.contains("因果")) return "PREDICT";
        if(goal.contains("残差")&&goal.contains("平方和")) return "SSE";
        if(goal.contains("残差之和")||goal.contains("残差和")) return "SUM";
        if(goal.contains("最小二乘")||goal.contains("离差乘积")) {
            if(goal.contains("截距")) return "INTERCEPT";
            if(goal.contains("斜率")) return "SLOPE";
        }
        return "";
    }

    static ObjectNode build(String metric,boolean negative) {
        return build(metric,negative,0);
    }

    private record Scenario(String x,String y,String confounder) {}

    private static ObjectNode prediction(int seed) {
        var scenarios=List.of(new Scenario("课外阅读时间（小时）","词汇测验分数（分）","原有词汇量"),
                new Scenario("广告投入（百元）","商品销量（件）","节假日促销"),
                new Scenario("家庭人数（人）","日用水量（升）","住房面积"),
                new Scenario("每日运动时间（十分钟）","体能测试得分（分）","原有健康状况"));
        var scene=scenarios.get(Math.floorMod(seed,scenarios.size()));
        int x=2+Math.floorMod(seed/4,4),a=20+Math.floorMod(seed/16,20),b=2+Math.floorMod(seed/320,5);
        int y=a+b*x;
        var item=obj().put("questionType","short").put("prompt",
                "一项观察性调查以"+scene.x+"为 x，以"+scene.y+"为 y。样本中 x 从 1 到 6，回归方程为 ŷ = "+a+" + "+b+"x。"
                +"请写出 x = "+x+" 时的预测值和计算步骤。有人认为只要主动增加 x 就一定能提高 y。能否从这项调查推出这一因果结论？请结合情境说明理由。");
        String solution="将 x = "+x+" 代入，ŷ = "+a+" + "+b+" × "+x+" = "+y+
                "。观察数据的正相关不能单独证明因果。例如，"+scene.confounder+"可能同时影响两者。";
        var key=item.putObject("grading").put("expectedAnswer",solution).put("explanation",solution)
                .put("rubric","代入过程20分，预测数值30分，判断证据不足20分，结合情境说明混杂或其他合理解释30分。允许等价表述和不同的合理例子。");
        key.putArray("hints").add("先确认自变量和单位。").add("把给定的自变量代入直线。")
                .add("想想两组接受调查的人或对象还可能有哪些差别。");
        return item;
    }

    static ObjectNode build(String metric,boolean negative,int seed) {
        if("PREDICT".equals(metric)) return prediction(seed);
        int[][] samples={{2,1,3,3,6},{1,3,1,5,5},{1,1,4,5,4},{0,3,3,4,5},{2,2,2,4,5},
                {0,2,4,3,6},{1,2,3,5,4},{1,3,2,3,6},{2,1,2,5,5},{1,1,3,4,6}};
        var input=obj();
        var x=input.putArray("x").add(0).add(1).add(2).add(3).add(4);
        var y=input.putArray("y");
        for(int n:samples[Math.floorMod(seed,samples.length)]) y.add(negative?6-n:n);
        var params=obj().put("a",negative?4:1).put("b",negative?-0.5:0.5);
        var vector=RegressionDemo.evaluate(x,y,params);
        var out=obj().put("questionType","numeric");
        var key=out.putObject("grading");
        String data="给定五个样本，x 依次为 "+x+"，对应的 y 为 "+y+"。";
        String line=negative?"ŷ = 4 − 0.5x":"ŷ = 1 + 0.5x";
        var hints=key.putArray("hints");
        switch(metric) {
            case "SSE","SUM" -> {
                boolean squared="SSE".equals(metric);
                String goal=squared?"残差平方和":"带符号的残差之和";
                out.put("prompt",data+"对指定直线 "+line+"，按实际值减预测值定义残差。求"+goal+"。只填数值。");
                key.set("expectedAnswer",vector.get(squared?"SSE":"sum"));
                key.put("explanation","预测值依次为 "+vector.get("predictions")+"。残差依次为 "+vector.get("residuals")
                        +"。"+(squared?"分别平方再求和":"保留符号求和")+"得到 "+key.get("expectedAnswer")+"。");
                hints.add("先按题目给定的直线预测。").add("每个 y 减去同一行的预测值。")
                    .add("先做第一行，x=0 时预测值等于截距。");
            }
            case "SLOPE","INTERCEPT" -> {
                boolean slope="SLOPE".equals(metric);
                out.put("prompt",data+"用含截距的一元最小二乘回归拟合 y 对 x 的直线，求"+(slope?"斜率":"截距")+"。只填数值。");
                int xx=0,xy=0;
                for(int i=0;i<5;i++) {
                    xx+=(i-2)*(i-2);
                    xy+=(i-2)*(y.get(i).asInt()-3);
                }
                double b=(double)xy/xx,a=(3*xx-2*xy)/(double)xx;
                key.put("expectedAnswer",slope?b:a).put("explanation","均值 x̄=2，ȳ=3。Sxx="+xx+"，Sxy="+xy
                        +"。斜率 Sxy/Sxx="+b+"，截距 ȳ−b x̄="+a+"。");
                hints.add("先计算两列均值。").add("分别求离均差乘积之和与 x 离均差平方和。")
                        .add("斜率是两者之比，拟合直线通过样本均值点。");
            }
            default -> throw new IllegalArgumentException("unknown regression metric");
        }
        key.put("tolerance",0).put("relativeTolerance",0).put("calculation",metric);
        return out;
    }
}
