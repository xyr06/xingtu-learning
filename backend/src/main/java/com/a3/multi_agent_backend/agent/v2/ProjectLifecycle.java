package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;
import java.util.Set;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

@Service
class ProjectLifecycle {
    private final ProjectStore store;
    ProjectLifecycle(ProjectStore store) {this.store=store;}

    static String title(JsonNode p) {
        return p.path("displayTitle").asText(p.path("title").asText());
    }

    ObjectNode change(String owner,String pid,ObjectNode request) {
        var input=request.deepCopy().put("projectId",pid);
        String action=required(input,"action");
        return store.mutate(owner,"lifecycle",input,input.path("expectedVersion").asLong(-1),p->{
            String status=required(p,"status");
            if("ARCHIVED".equals(status)&&!"RESTORE".equals(action)) throw stale(p);
            var result=obj().put("action",action).put("previousStatus",status);
            switch(action) {
                case "RENAME" -> {
                    String name=requiredText(input,"title",96).strip();
                    if(name.codePoints().anyMatch(Character::isISOControl)) throw new BusinessException(422,"标题不能含控制字符");
                    p.put("displayTitle",name);
                }
                case "PAUSE" -> {
                    if(!"ACTIVE".equals(status)) throw stale(p);
                    checkExams(p);
                    p.put("resumeStatus",status).put("status","PAUSED");
                }
                case "RESUME" -> {
                    if(!"PAUSED".equals(status)||!p.hasNonNull("resumeStatus")) throw stale(p);
                    p.set("status",p.remove("resumeStatus"));
                }
                case "ARCHIVE" -> {
                    checkExams(p);
                    p.put("archivedFrom",status).put("status","ARCHIVED");
                }
                case "RESTORE" -> {
                    if(!"ARCHIVED".equals(status)||!p.hasNonNull("archivedFrom")) throw stale(p);
                    p.set("status",p.remove("archivedFrom"));
                }
                case "COMPLETE" -> {
                    if(!"ACTIVE".equals(status)||p.at("/plan/days").isEmpty()) throw stale(p);
                    checkExams(p);
                    for(var day:p.at("/plan/days")) {
                        if(!"COMPLETED".equals(day.path("status").asText())
                                ||!Set.of("GRADED","SKIPPED").contains(day.at("/assessment/status").asText()))
                            throw new BusinessException(409,"请先完成学习日并提交或明确跳过检测");
                    }
                    p.put("status","COMPLETED");
                }
                case "REOPEN" -> {
                    if(!"COMPLETED".equals(status)) throw stale(p);
                    p.put("status","ACTIVE");
                }
                default -> throw new BusinessException(422,"不支持的项目操作");
            }
            return result.put("title",title(p));
        });
    }

    private void checkExams(ObjectNode p) {
        for(var day:p.at("/plan/days")) {
            if("IN_PROGRESS".equals(day.at("/assessment/status").asText()))
                throw new BusinessException(409,"请先处理进行中的测验");
            if(day.hasNonNull("runningSince")) throw new BusinessException(409,"请先结束学习计时");
        }
    }
}
