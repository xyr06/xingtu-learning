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
import java.nio.file.*;

/** Real synthetic curriculum check without making any project writes. */
public class LongCourseReplay {
    public static void main(String[] args) throws Exception {
        if(!"true".equals(System.getenv("XINGTU_LIVE"))) throw new IllegalStateException();
        var json=new ObjectMapper();
        var models=new AgentModelClients(json,System.getenv("DEEPSEEK_BASE_URL"),System.getenv("DEEPSEEK_API_KEY"),
                System.getenv("AGENT_DEEPSEEK_MODEL"),"auto","","","","auto");
        var designer=new CurriculumDesigner(models);
        designer.evidence=new EvidenceIndex(null);
        for(int n:List.of(14,30)) {
            String title=n==14?"会计学基础":"Python 数据分析";
            var p=obj().put("title",title);
            var facts=p.putArray("facts");
            facts.addObject().put("label","基础").put("typedValue","零基础");
            facts.addObject().put("label","目标").put("typedValue",n==14?"能独立做常见业务分录并编制简易报表":"独立导入清洗和汇总 Excel 数据，交付图表和脚本");
            var cal=obj().put("start","2027-01-04").put("durationDays",n);
            cal.putArray("rules").addObject().put("minutes",60);
            p.set("calendar",CalendarCompiler.compile(cal));
            var file=Path.of("target","long-v2-"+n+".json");
            var prior=Files.exists(file)?(ObjectNode)json.readTree(file.toFile()):obj();
            try {
                if(!prior.has("path")) prior.set("path",designer.path(p));
                p.set("path",prior.get("path"));
                var plan=designer.plan(p,prior.path("days"),days->{
                    prior.set("days",days);
                    try { json.writeValue(file.toFile(),prior); }
                    catch(java.io.IOException failure){throw new java.io.UncheckedIOException(failure);}
                });
                for(var day:plan.get("days")) {
                    int used=day.at("/assessment/minutes").asInt()+day.get("reviewMinutes").asInt();
                    for(var unit:day.get("units")) used+=unit.get("minutes").asInt();
                    if(used!=60) throw new AssertionError("Budget drift");
                }
                System.out.println("Days validated: "+n);
            } catch(Exception e) {
                System.out.println("Course "+n+" failed at "+prior.path("days").size()+" "+e.getClass().getSimpleName()+
                        (e instanceof BusinessException ? e.getMessage():""));
            }
        }
    }
}
