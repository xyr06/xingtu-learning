package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

@Service
public class RecordScope {
    private final ProjectStore store;
    RecordScope(ProjectStore store) { this.store=store; }

    public List<Map<String,Object>> select(String type,String pid,Boolean archived,List<Map<String,Object>> records) {
        String owner=ProjectController.owner();
        if(pid!=null) store.read(owner,pid,false);
        var links=new HashMap<String,Map<String,Object>>();
        store.db.query("""
                select l.record_id,l.project_id,l.day_id,l.node_id,l.archived,l.due_on,l.source_ref,p.title,
                    exists(select 1 from mastery_evidence e where l.record_type='mistake' and e.project_id=l.project_id
                        and e.node_id=l.node_id and e.instance_id=l.source_ref->>'$.instance'
                        and e.evidence->>'$.disposition' in ('ACCEPT','VOID'))
                from record_link l join learning_project p on p.id=l.project_id
                where p.owner_id=? and l.record_type=? and (? is null or p.id=?)
                """,(org.springframework.jdbc.core.RowCallbackHandler)r->{
            var link=new LinkedHashMap<String,Object>();
            link.put("projectId",r.getString(2));
            link.put("projectTitle",r.getString(8));
            link.put("dayId",r.getString(3));
            link.put("nodeId",r.getString(4));
            link.put("archived",r.getBoolean(5));
            if(r.getBoolean(9)) link.put("invalidated",true);
            link.put("dueOn",r.getString(6));
            try {link.put("note".equals(type)?"sources":"evidence",store.json.readTree(r.getString(7)));}
            catch(java.io.IOException ex) {throw new IllegalStateException(ex);}
            links.put(r.getString(1),link);
        },owner,type,pid,pid);
        var legacy=new HashMap<String,Map<String,Object>>();
        if(records.stream().anyMatch(row->row.get("dailyPlanId")!=null))
            store.db.query("""
                select d.daily_plan_id,p.id,p.title from daily_plan d
                join learning_path a on a.path_id=d.path_id
                join learning_project p on p.profile_id=a.profile_id and p.owner_id=a.user_id
                where p.owner_id=? and (? is null or p.id=?)
                """,(org.springframework.jdbc.core.RowCallbackHandler)r->{
                legacy.put(r.getString(1),Map.of("projectId",r.getString(2),"projectTitle",r.getString(3),
                        "dayId",r.getString(1),"legacy",true,"archived",false));
            },owner,pid,pid);
        var result=new ArrayList<Map<String,Object>>();
        for(var row:records) {
            var link=links.get(row.get("id"));
            if(link!=null&&Boolean.TRUE.equals(link.get("invalidated"))) continue;
            if(link==null) link=legacy.get(row.get("dailyPlanId"));
            if(pid!=null&&link==null) continue;
            boolean status=link!=null&&Boolean.TRUE.equals(link.get("archived"));
            if(archived!=null&&archived!=status) continue;
            var item=new LinkedHashMap<>(row);
            if(link!=null) item.putAll(link);
            else {
                item.put("pendingAssociation",true);
                item.put("archived",false);
            }
            result.add(item);
        }
        return result;
    }
}
