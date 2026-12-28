package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.service.LearningRecordService;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.requiredText;

@Service
class MistakeExports {
    private final LearningRecordService records;
    private final RecordScope scope;
    private final NoteExports renderer;
    MistakeExports(LearningRecordService records,RecordScope scope,NoteExports renderer) {
        this.records=records;
        this.scope=scope;
        this.renderer=renderer;
    }
    private static BusinessException limit() {
        return new BusinessException(422,"每卷限1至100题，正文不超过300000个UTF-16单位，请缩小日期范围或按原顺序分卷");
    }
    @org.springframework.transaction.annotation.Transactional(readOnly=true)
    public ResponseEntity<byte[]> download(ObjectNode input) {
        String format=requiredText(input,"format",8).toLowerCase(Locale.ROOT);
        boolean pdf=format.equals("pdf");
        if(!pdf&&!Set.of("md","markdown").contains(format)) throw new BusinessException(422,"仅支持 Markdown 和 PDF");
        if(input.has("recordIds")&&input.has("ids")&&!input.get("ids").equals(input.get("recordIds")))
            throw new BusinessException(422,"错题范围不一致");
        var selection=input.path(input.has("recordIds")?"recordIds":"ids");
        String title=input.hasNonNull("title")?requiredText(input,"title",100):"学习错题整理";
        if(title.codePoints().anyMatch(Character::isISOControl)) throw new BusinessException(422,"标题不能包含控制字符");
        if(!selection.isArray()||selection.isEmpty()||selection.size()>100) throw limit();
        var ids=new LinkedHashSet<String>();
        for(var value:selection)
            if(!value.isTextual()||!value.asText().matches("[A-Za-z0-9_-]{1,64}")||!ids.add(value.asText()))
                throw new BusinessException(422,"错题编号非法或重复");
        String pid=input.hasNonNull("projectId")?requiredText(input,"projectId",64):null;
        LocalDate date=null;
        try {if(input.hasNonNull("date")) date=LocalDate.parse(requiredText(input,"date",10));}
        catch(DateTimeParseException ex) {throw new BusinessException(422,"日期应为 yyyy-MM-dd");}
        if(input.hasNonNull("archived")&&!input.get("archived").isBoolean()) throw new BusinessException(422,"归档状态必须是布尔值");
        Boolean archived=input.hasNonNull("archived")?input.get("archived").booleanValue():null;
        var order=List.copyOf(ids);
        var byId=new HashMap<String,Map<String,Object>>();
        // 404 denotes an absent endpoint in older clients and triggers a note-based fallback.
        try {
            for(var row:scope.select("mistake",pid,archived,records.listMistakeRecords(date,order)))
                byId.put(row.get("id").toString(),row);
        } catch(BusinessException ex) {
            if(ex.getCode()!=404) throw ex;
            throw new BusinessException(409,"项目不可见，请重新筛选");
        }
        if(!byId.keySet().equals(ids)) throw new BusinessException(409,"部分记录不可见，请刷新筛选后重试");
        String total="共 "+ids.size()+" 题";
        var text=new StringBuilder("# "+title+" · "+total+"\n");
        int n=0;
        for(String id:ids) {
            var row=byId.get(id);
            text.append("\n## 第 ").append(++n).append(" 题 · ").append(row.get("knowledgePoint")).append(" · ").append(id)
                    .append("\n日期：").append(row.get("date")).append("  已复盘 ").append(row.get("reviewCount")).append(" 次")
                    .append("\n题目：").append(row.get("question")).append("\n答案：").append(Objects.toString(row.get("answer"),""))
                    .append("\n解析：").append(row.get("analysis")).append("\n易错点：").append(row.get("errorPoint")).append('\n');
            if(row.get("images") instanceof List<?> images)
                for(int i=1;i<=images.size();i++) text.append("附件：原题 ").append(id).append(" 第 ").append(i).append(" 张\n");
            if(text.length()>300000) throw limit();
        }
        text.append("\n").append(total).append(" · 完\n");
        if(text.length()>300000) throw limit();
        try {
            byte[] bytes=pdf?renderer.render(text.toString(),Map.of()):text.toString().getBytes(StandardCharsets.UTF_8);
            return ResponseEntity.ok().header("Cache-Control","private, no-store")
                    .header("Content-Disposition","attachment; filename=mistakes."+(pdf?"pdf":"md"))
                    .header("Content-Type",pdf?"application/pdf":"text/markdown; charset=utf-8")
                    .header("X-Export-Count",String.valueOf(ids.size())).header("X-Export-Truncated","false")
                    .header("X-Record-Count",String.valueOf(ids.size())).header("X-First-Id",order.get(0))
                    .header("X-Last-Id",order.get(order.size()-1)).contentLength(bytes.length).body(bytes);
        } catch(IOException ex) {throw new BusinessException(503,"错题导出失败，请检查字体配置或稍后重试");}
    }
}
