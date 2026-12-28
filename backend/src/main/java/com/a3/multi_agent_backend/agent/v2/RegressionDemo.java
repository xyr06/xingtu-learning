package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;


import static com.a3.multi_agent_backend.agent.v2.CurriculumDesigner.require;

/** The server owns the dataset and computes the vectors without rounding intermediate values. */
final class RegressionDemo {
    private RegressionDemo() {}
    static double finite(JsonNode n,double min,double max) {
        require(n!=null&&n.isNumber()&&Double.isFinite(n.asDouble())&&n.asDouble()>=min&&n.asDouble()<=max,
                "演示参数不是有效数字或超出范围");
        return n.asDouble();
    }
    static ObjectNode parameters(JsonNode input) {
        require(input.isObject()&&input.size()==2,"请提供截距 a 和斜率 b");
        return obj().put("a",finite(input.get("a"),-2,4)).put("b",finite(input.get("b"),-1,3.5));
    }
    static ObjectNode evaluate(JsonNode x,JsonNode y,JsonNode input) {
        require(x.isArray()&&y.isArray()&&x.size()==y.size()&&x.size()>=2&&x.size()<=100,"请核对演示数据长度");
        var out=parameters(input);
        var predictions=out.putArray("predictions");
        var errors=out.putArray("residuals");
        double sse=0,sum=0;
        boolean varied=false;
        for(int i=0;i<x.size();i++) {
            double xi=finite(x.get(i),0,4),yi=finite(y.get(i),0,7);
            varied|=xi!=x.get(0).asDouble();
            double prediction=out.get("a").asDouble()+out.get("b").asDouble()*xi;
            predictions.add(prediction);
            double residual=yi-prediction;
            errors.add(residual);
            sum+=residual;
            sse+=residual*residual;
        }
        require(varied,"所有 x 相同，不能唯一确定斜率");
        return out.put("sum",sum).put("SSE",sse);
    }

    static ObjectNode workedExample(boolean descending) {
        return workedExample(descending?new int[]{4,2,4,0,0}:new int[]{1,3,1,5,5});
    }

    static ObjectNode zeroLinearTrend() {
        return workedExample(new int[]{4,1,0,1,4});
    }

    private static ObjectNode workedExample(int[] observations) {
        var data=obj();
        var x=data.putArray("x").add(0).add(1).add(2).add(3).add(4);
        var y=data.putArray("y");
        for(int n:observations) y.add(n);
        double meanY=0;
        for(var v:y) meanY+=v.asDouble();
        meanY/=y.size();
        var products=data.putArray("crossProducts");
        var squares=data.putArray("squaredXDeviations");
        double xx=0,xy=0,yy=0;
        for(int i=0;i<x.size();i++) {
            double dx=x.get(i).asDouble()-2;
            xx+=dx*dx;
            double dy=y.get(i).asDouble()-meanY;
            yy+=dy*dy;
            xy+=dx*dy;
            squares.add(dx*dx);
            products.add(dx*dy);
        }
        data.put("meanX",2).put("meanY",meanY).put("Sxx",xx).put("Sxy",xy);
        data.put("Syy",yy).put("correlation",xy/Math.sqrt(xx*yy));
        double b=xy/xx;
        data.set("fit",evaluate(x,y,obj().put("a",meanY-2*b).put("b",b)));
        data.set("comparison",evaluate(x,y,obj().put("a",2).put("b",0.5)));
        return data;
    }

    static String contrastTask(String unitId) {
        int actual=24+Math.floorMod(unitId.hashCode(),17);
        int shift=3+Math.floorMod(unitId.hashCode()/17,5);
        return "独立练习（星图自拟）\n两次配送实际都用了 "+actual+" 分钟。甲预测 "+(actual-shift)+"、"+(actual+shift)
                +" 分钟，乙两次都预测 "+actual+" 分钟。先遮住下文，分别写出甲组和乙组每次的带符号残差及预测方向。"
                +"每组分别计算残差和、残差平方和、残差和的平方。只比较残差和能判断谁更准吗？说明依据。\n\n做完再核对\n"
                +"甲组实际减预测分别为 +"+shift+"（低估）、−"+shift+"（高估），和为 0 分钟。平方和为 "
                +shift+"²＋(−"+shift+")²＝"+(2*shift*shift)+" 平方分钟，先相加再平方却是 0。"
                +"乙组两次预测都准确，残差为 0、0，和为 0 分钟，两种算法都得 0 平方分钟。"
                +"同一组记录中乙更准。两组残差和相同，甲组正负抵消。若甲组平方和也算成零，检查是否先相加再平方。";
    }

    static String residualTable(JsonNode data) {
        var line=data.get("comparison");
        StringBuilder text=new StringBuilder("星图自拟。指定直线 ŷ = "+line.get("a")+" + "+line.get("b")+"x。先盖住后两列，逐行用实际值减预测值。");
        text.append("\nx | 实际值 | 预测值 | 残差 | 残差平方");
        for(int i=0;i<data.path("x").size();i++) {
            double e=line.get("residuals").get(i).asDouble();
            text.append("\n").append(data.get("x").get(i)).append(" | ").append(data.get("y").get(i))
                    .append(" | ").append(line.get("predictions").get(i)).append(" | ").append(e).append(" | ").append(e*e);
        }
        return text.append("\n逐列求和，残差和为 ").append(line.get("sum")).append("，残差平方和为 ")
                .append(line.get("SSE")).append("。先用第一行核对减法方向。")
                .append("指定直线经过均值点 (").append(data.get("meanX")).append(", ").append(data.get("meanY"))
                .append(")，因此残差和为零。用同组数据比较另一条直线 ŷ = ")
                .append(data.at("/fit/a")).append(data.at("/fit/b").asDouble()<0?" − ":" + ")
                .append(Math.abs(data.at("/fit/b").asDouble())).append("x，预测值依次为 ").append(data.at("/fit/predictions"))
                .append("，逐行相减为 ").append(data.at("/fit/residuals")).append("，残差和为 ").append(data.at("/fit/sum"))
                .append("，残差平方和为 ").append(data.at("/fit/SSE"))
                .append("。可见只看残差和为零，无法判定平方和最小。").toString();
    }

    static ObjectNode example() {
        var demo=obj().put("component","scatterRegression").put("title","调整直线观察残差平方和")
                .put("initialA",0).put("initialB",2).put("caption","先预测直线下移时各点的残差符号，再拖动验证。");
        var x=demo.putArray("x").add(1).add(2).add(3);
        var y=demo.putArray("y").add(2).add(4).add(5);
        var tests=demo.putArray("vectors");
        tests.add(evaluate(x,y,obj().put("a",0).put("b",2)));
        tests.add(evaluate(x,y,obj().put("a",2.0/3).put("b",1.5)));
        demo.put("fallback","演示暂不可用。三组点 (1,2)、(2,4)、(3,5) 在 y=2x 下的预测值为 2、4、6，残差为 0、0、−1，平方和为 1。请换成 y=2/3+1.5x 手算比较。");
        return demo;
    }
}
