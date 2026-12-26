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
import static com.a3.multi_agent_backend.agent.AgentModelClients.Role.STAR;
import java.math.BigDecimal;
import static com.a3.multi_agent_backend.agent.v2.CurriculumDesigner.require;

@Service
class GradeEvidence {
    private final AgentModelClients models;
    GradeEvidence(AgentModelClients models) {this.models=models;}

    ObjectNode score(JsonNode question,JsonNode key,JsonNode answer) {
        String type=required(question,"questionType");
        var expected=key.get("expectedAnswer");
        var result=obj().put("explanation",key.path("explanation").asText());
        result.set("expectedAnswer",expected);
        if(answer==null||answer.isNull()||answer.isTextual()&&answer.asText().isBlank())
            return result.put("correct",false).put("score",0).put("errorType","OMITTED");
        boolean correct;
        switch(type) {
            case "numeric" -> {
                try {
                    if(answer.isObject()) {
                        require(answer.hasNonNull("value"),"请提供数值");
                        if(question.hasNonNull("unit")&&!question.path("unit").asText().strip().equals(answer.path("unit").asText().strip()))
                            return result.put("correct",false).put("score",0).put("errorType","UNIT")
                                    .put("feedback","请按题目指定的单位换算后作答");
                        answer=answer.get("value");
                    }
                    var actual=decimal(answer);
                    var target=decimal(expected);
                    var abs=decimal(key.path("tolerance").isMissingNode()?IntNode.valueOf(0):key.get("tolerance"));
                    var rel=decimal(key.path("relativeTolerance").isMissingNode()?IntNode.valueOf(0):key.get("relativeTolerance"));
                    require(abs.signum()>=0&&rel.signum()>=0,"题目精度设置有误");
                    correct=actual.subtract(target).abs().compareTo(abs.max(target.abs().multiply(rel)))<=0;
                } catch(NumberFormatException invalid) { throw new BusinessException(422,"请核对数值和符号"); }
            }
            case "single","boolean" -> correct=answer.asText().strip().equalsIgnoreCase(expected.asText().strip());
            case "multiple" -> correct=choices(answer).equals(choices(expected));
            case "fill" -> {
                require(answer.isArray()&&expected.isArray()&&expected.size()==answer.size(),"请按空格逐项作答");
                var marks=result.putArray("parts");
                correct=true;
                for(int i=0;i<answer.size();i++) {
                    boolean ok=!answer.get(i).isNull()&&answer.get(i).isValueNode()
                            &&answer.get(i).asText().strip().equals(expected.get(i).asText().strip());
                    marks.add(ok);
                    correct&=ok;
                }
                var feedback=new StringJoiner("；");
                for(int i=0;i<marks.size();i++)
                    feedback.add("第"+(i+1)+"空"+(marks.get(i).asBoolean()?"正确":"需订正，应为"+expected.get(i).asText()));
                result.put("feedback",feedback.toString());
            }
            default -> {
                return result.setAll(Rubric.grade(models,question,key,answer));
            }
        }
        return result.put("correct",correct).put("score",correct?100:0).put("errorType",correct?"NONE":"CHECK_REQUIRED");
    }

    static BigDecimal decimal(JsonNode n) {
        String s=n.asText().strip().replace('−','-');
        if(s.length()>80) throw new NumberFormatException();
        var number=new BigDecimal(s);
        if(Math.abs((long)number.scale())>100) throw new NumberFormatException();
        return number;
    }
    static Set<String> choices(JsonNode n) {
        require(n.isArray()&&!n.isEmpty(),"请选择选项");
        var choices=new HashSet<String>();
        n.forEach(v->choices.add(v.asText().strip()));
        return choices;
    }

    static String project(List<ObjectNode> evidence) {
        String level="UNSEEN";
        Set<String> independentlySolved=new HashSet<>();
        LocalDate first=null;
        // Keep the original chronological slot even when a later event corrects an old grade.
        var effective=new LinkedHashMap<String,ObjectNode>();
        for(var e:evidence) {
            String instance=required(e,"instance");
            if(e.has("disposition")) effective.put(instance,e);
            else effective.putIfAbsent(instance,e);
        }
        for(var e:effective.values()) {
            if("VOID".equals(e.path("disposition").asText())) continue;
            if(!e.path("correct").asBoolean()) {
                if(e.path("critical").asBoolean()||independentlySolved.isEmpty()) level="REVIEW";
                continue;
            }
            if(e.path("hints").asInt()>0) {
                if(level.equals("UNSEEN")) level="GUIDED";
                continue;
            }
            if(!independentlySolved.add(required(e,"instance"))) continue;
            var date=LocalDate.parse(required(e,"date"));
            if(first==null) first=date;
            if(!date.isBefore(first.plusDays(2))) level="STABLE";
            else if(!level.equals("STABLE")) {
                if(e.path("transfer").asBoolean()) level="TRANSFER";
                else if(independentlySolved.size()>=2&&!level.equals("TRANSFER")) level="BASIC";
                else if(level.equals("UNSEEN")) level="EXPOSED";
            }
        }
        return level;
    }
}
