package com.a3.multi_agent_backend.agent.v2;

import java.util.List;
import java.util.Map;
import com.a3.multi_agent_backend.agent.AgentModelClients;
import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.node.ObjectNode;
import static com.a3.multi_agent_backend.agent.AgentModelClients.Role.STAR;

final class TeachingJson {
    private TeachingJson() {}
    static ObjectNode read(AgentModelClients client,String instructions,ObjectNode input) {
        for(int i=0;i<2;i++) {
            try {
                var response=client.json(STAR,instructions,input.toString(),List.of());
                if(response instanceof ObjectNode object) return object;
            } catch(BusinessException ex) {
                if(ex.getData()==null||!"invalidJson".equals(ex.getData().get("stage"))) throw ex;
            }
            instructions+="\n上次格式无效。返回完整 JSON 对象，正确转义字符串中的双引号、换行及反斜杠。公式优先用纯文本和 Unicode。";
        }
        throw new BusinessException(502,"教学内容结构不完整，可重试",Map.of("stage","teachingJson"));
    }
}
