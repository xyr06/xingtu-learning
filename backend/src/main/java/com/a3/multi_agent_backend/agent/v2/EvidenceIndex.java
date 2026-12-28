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
class EvidenceIndex {
    private final ProjectStore store;
    EvidenceIndex(ProjectStore store) { this.store=store; }

    ObjectNode choose(String owner,String pid,ObjectNode input) {
        input.put("projectId",pid);
        if(!input.path("materials").isArray()) throw new BusinessException(422,"请指定资料清单");
        return store.mutate(owner,"scope",input,input.path("expectedVersion").asLong(-1),p->{
            if(!input.path("materials").isEmpty()) store.enabled(p,"ocrV2");
            var selected=validate(owner,input.get("materials"));
            if("ACTIVE".equals(required(p,"status"))) {
                if(selected.equals(p.path("materials"))) throw new BusinessException(422,"资料范围没有变化");
                var delta=obj().put("adjustmentId",id()).put("kind","MATERIALS").put("version",p.get("version").asLong())
                        .put("requiresConfirmation",true).put("reason","保留已开始日，仅重新准备尚未开始日期的讲义，目标和分钟不变");
                delta.set("old",p.has("materials")?p.get("materials"):obj().putArray("empty"));
                delta.set("new",selected);
                var affected=delta.putArray("affected");
                for(var day:p.at("/plan/days")) if(!Adjustments.locked(day))
                    for(var unit:day.path("units")) affected.addObject().set("unitId",unit.get("unitId"));
                delta.put("contentHash",hash(delta));
                p.set("adjustment",delta);
                return delta.deepCopy();
            }
            if("PATH_REVIEW".equals(p.path("status").asText())&&input.path("designPath").asBoolean()) {
                if(selected.equals(p.path("materials"))) throw stale(p);
                p.remove("pending");
                p.put("status","MATERIALS");
            }
            if(!Set.of("MATERIALS","PROFILING","PROFILE_REVIEW").contains(required(p,"status"))) throw stale(p);
            replace(p,selected);
            var result=obj();
            result.set("materials",selected);
            if(input.path("designPath").asBoolean()) {
                if(!"MATERIALS".equals(required(p,"status"))) throw stale(p);
                p.put("status","DESIGNING");
                result.putArray("jobIds").add(store.enqueue(p,"path",obj(),10));
            }
            return result;
        });
    }

    record Region(String source,String hash,int page,int region,String type,String text,int priority) {
        String key() {return source+"-"+hash+"-"+page+"-"+region;}
        ObjectNode ref() {
            return obj().put("evidenceId",key()).put("sourceId",source).put("fileRev",hash).put("page",page)
                    .put("region",region).put("type",type).put("regionHash",ProjectStore.hash(TextNode.valueOf(text)));
        }
    }
    List<Region> regions(ObjectNode p) {
        if(p.path("materials").isEmpty()) return List.of();
        List<Region> out=new ArrayList<>();
        Set<String> active=new HashSet<>();
        store.db.query("""
            select m.material_id,m.file_rev,m.page_no,m.regions,pm.settings from project_material pm
            join learning_project x on x.id=pm.project_id
            join agent_material a on a.id=CAST(pm.material_id AS BINARY) and a.user_id=CAST(x.owner_id AS BINARY) and a.checksum=CAST(pm.file_rev AS BINARY) and a.status='READY'
            join material_page m on m.material_id=CAST(a.id AS BINARY) and m.file_rev=CAST(a.checksum AS BINARY) and m.state='READY'
            where x.id=? order by m.material_id,m.page_no
            """,r->{
                String source=r.getString(1);
                active.add(source);
                var data=store.parse(r.getString(4));
                for(var b:data.path("regions")) {
                    String type=b.path("blockType").asText("text");
                    if(!b.path("text").asText("").isBlank())
                        out.add(new Region(source,r.getString(2),r.getInt(3),b.get("region").asInt(),type,b.get("text").asText(),
                            store.parse(r.getString(5)).get("priority").asInt()));
                }
            },required(p,"projectId"));
        for(var m:p.get("materials")) if(!active.contains(required(m,"sourceId")))
            throw new BusinessException(409,"资料已变更，请重新选择可用来源");
        return out;
    }

    List<String> recentErrors(ObjectNode p) {
        if(!p.hasNonNull("projectId")) return List.of();
        return store.db.query("""
            select left(concat_ws(' ',m.knowledge_point,m.error_point),180),m.source_answer_id,i.state_json->'$.result'
            from record_link l join mistake_record m on l.record_id=cast(m.mistake_id as binary)
            join learning_project p on p.id=l.project_id and p.owner_id=cast(m.user_id as binary)
            left join practice_instance i on i.id=cast(l.source_ref->>'$.instance' as binary)
                and i.owner_id=p.owner_id and i.project_id=p.id
            where l.project_id=? and l.record_type='mistake' and l.archived=false
            order by m.record_date desc,m.mistake_id limit 3
            """,(rs,row)->{
                String topic=rs.getString(1);
                if(rs.getString(3)==null) return topic;
                var missed=new StringJoiner("、");
                for(var mark:store.parse(rs.getString(3)).path("results")) {
                    if(!mark.path("questionId").asText().equals(rs.getString(2))) continue;
                    for(var point:mark.path("criteria"))
                        if(point.path("met").isBoolean()&&!point.path("met").asBoolean())
                            missed.add(point.path("criterion").asText());
                }
                return missed.length()==0?topic:topic+" 未达标："+missed.toString().substring(0,Math.min(160,missed.length()));
            },required(p,"projectId"));
    }

    ObjectNode forLesson(ObjectNode p,JsonNode unit) {
        var query=new StringJoiner(" ");
        for(String field:List.of("title","objective","criterion","materialScope"))
            query.add(unit.path(field).asText(""));
        for(var activity:unit.path("activities")) query.add(activity.asText());
        var all=regions(p);
        var matched=rank(all,query.toString());

        // A small, self-contained source may describe the task without sharing the unit's vocabulary.
        var candidates=all.stream().filter(r->!"homework".equals(r.type)).toList();
        if(candidates.size()<=8&&candidates.stream().mapToLong(r->r.text.length()).sum()<=8000)
            for(var r:candidates) matched.set(r.key(),r.ref().put("text",r.text));
        return matched;
    }

    ObjectNode retrieve(ObjectNode p,String query) {
        return rank(regions(p),query);
    }
    private ObjectNode rank(List<Region> all,String query) {
        var result=obj();
        var tokens=tokens(query);
        var ranked=new TreeMap<Double,List<Region>>(Comparator.reverseOrder());
        for(var r:all) {
            if("homework".equals(r.type)) continue;
            var match=tokens(r.text);
            match.retainAll(tokens);
            if(match.isEmpty()) continue;
            double score=match.size()/(1+Math.log(r.priority));
            ranked.computeIfAbsent(score,k->new ArrayList<>()).add(r);
        }
        int left=16000;
        for(var group:ranked.values()) for(var r:group) {
            if(left<=0) return result;
            String text=r.text.substring(0,Math.min(r.text.length(),left));
            result.set(r.key(),r.ref().put("text",text));
            left-=text.length();
        }
        return result;
    }
    private static Set<String> tokens(String text) {
        var tokens=new HashSet<String>();
        for(var w:text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if(w.length()>1) tokens.add(w);
            if(w.codePoints().anyMatch(Character::isIdeographic))
                for(int i=1;i<w.length();i++) tokens.add(w.substring(i-1,i+1));
        }
        return tokens;
    }

    ArrayNode visibleBlocks(String owner,ObjectNode snapshot) {
        var blocks=(ArrayNode)snapshot.get("blocks").deepCopy();
        for(var block:blocks) {
            var body=block.path("body");
            if(!body.hasNonNull("materialId")) {
                if(Set.of("original","explained","external").contains(block.path("origin").asText())) {
                    var unverified=(ObjectNode)block;
                    unverified.put("sourceUnavailable",true).putArray("evidenceIds");
                    unverified.putObject("body").put("text","原引用缺少定位信息，暂不可用");
                }
                continue;
            }
            var pages=store.db.queryForList("""
                    select m.regions,a.file_name,a.version from agent_material a join material_page m on m.material_id=CAST(a.id AS BINARY) and m.file_rev=CAST(a.checksum AS BINARY)
                    where a.id=? and a.user_id=? and a.checksum=? and a.status='READY' and m.page_no=? and m.state='READY'
                    """,required(body,"materialId"),owner,body.path("fileRev").asText(),body.path("sourcePage").asInt());
            boolean available=false;
            for(var page:pages) for(var region:store.parse(page.get("regions").toString()).path("regions"))
                if(region.path("region").equals(body.get("region"))&&
                        (!body.has("regionHash")||hash(region.path("text")).equals(body.path("regionHash").asText()))) available=true;
            String key=body.path("materialId").asText()+"-"+body.path("fileRev").asText()+"-"+body.path("sourcePage").asInt()+"-"+body.path("region").asInt();
            boolean explained="explained".equals(block.path("origin").asText());
            if(available&&(!explained||snapshot.path("sourceReview").asInt()==1
                    &&body.hasNonNull("regionHash")&&key.equals(block.at("/evidenceIds/0").asText()))) {
                var page=pages.get(0);
                String name=page.get("file_name").toString();
                String id=required(body,"materialId");
                ((ObjectNode)body).put("fileName",name).put("materialVersion",((Number)page.get("version")).intValue())
                    .put("sourceLabel",name+" · "+id.substring(Math.max(0,id.length()-8)));
                continue;
            }
            var hidden=(ObjectNode)block;
            hidden.put("type","paragraph").put("sourceUnavailable",true).putArray("evidenceIds");
            hidden.putObject("body").put("text","原引用失效或尚未核验，暂不可用");
        }
        return blocks;
    }

    private ArrayNode validate(String owner,JsonNode materials) {
        var selected=obj().putArray("selected");
        Set<String> unique=new HashSet<>();
        for(var item:materials) {
            String source=required(item,"sourceId");
            if(!unique.add(source)) throw new BusinessException(422,"资料重复");
            String rev=required(item,"fileRev");
            var matches=store.db.queryForList("""
                select title from agent_material a where a.id=? and a.user_id=? and a.checksum=? and a.status='READY'
                and exists (select 1 from material_page m where m.material_id=CAST(a.id AS BINARY) and m.file_rev=CAST(a.checksum AS BINARY) and m.state='READY')
                for update
                """,String.class,source,owner,rev);
            if(matches.isEmpty()) throw new BusinessException(404,"资料版本不可用，请核对解析状态");
            selected.addObject().put("sourceId",source).put("fileRev",rev).put("title",matches.get(0))
                    .put("role",required(item,"role")).put("priority",CalendarCompiler.integer(item.get("priority"),1,1000));
        }
        return selected;
    }

    private void replace(ObjectNode p,ArrayNode selected) {
        String pid=required(p,"projectId");
        store.db.update("delete from project_material where project_id=?",pid);
        for(var m:selected) store.db.update("insert into project_material values(?,?,?,?)",pid,
                required(m,"sourceId"),required(m,"fileRev"),m.toString());
        p.set("materials",selected);
    }

    ObjectNode apply(String owner,ObjectNode p,ObjectNode delta) {
        var selected=validate(owner,delta.get("new"));
        if(!selected.equals(delta.get("new"))) throw stale(p);
        long rev=p.path("planRev").asLong();
        replace(p,selected);
        p.put("planRev",p.get("version").asLong());
        var result=delta.deepCopy().put("requiresConfirmation",false).put("applied",true);
        var jobs=result.putArray("jobIds");
        int remaining=2;
        for(var day:p.at("/plan/days")) {
            boolean locked=Adjustments.locked(day);
            for(var raw:day.path("units")) {
                var unit=(ObjectNode)raw;
                if(locked) {
                    store.db.update("""
                            insert into lesson_snapshot(unit_id,rev,input_hash,blocks_json,verified_at)
                            select unit_id,?,input_hash,blocks_json,verified_at from lesson_snapshot where unit_id=? and rev=?
                            """,p.get("version").asLong(),required(unit,"unitId"),rev);
                    continue;
                }
                unit.remove(List.of("materialIds","materialScope","lessonRev"));
                if(remaining>0) jobs.add(store.prepareLesson(p,required(unit,"unitId"),10));
            }
            if(!locked) remaining--;
        }
        p.remove(List.of("adjustment","proposedMaterials"));
        p.set("lastAdjustment",delta);
        return result;
    }
}
