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
class ProjectWorkflow {
    private final ProjectStore store;
    @org.springframework.beans.factory.annotation.Autowired EvidenceIndex evidence;
    @org.springframework.beans.factory.annotation.Autowired ExamGuard guard;
    @org.springframework.beans.factory.annotation.Autowired GeneralDialogue general;
    @org.springframework.beans.factory.annotation.Autowired LessonSelection selections;
    @org.springframework.beans.factory.annotation.Autowired ChatAttachments attachments;
    private final ConversationStep decisions;
    ProjectWorkflow(ProjectStore store,ConversationStep decisions) {
        this.store=store;
        this.decisions=decisions;
    }

    static void publish(ObjectNode p,String kind,ObjectNode body) {
        long rev=p.get("version").asLong();
        var draft=body.deepCopy().put("kind",kind).put("projectId",required(p,"projectId"))
                .put("draftId",p.at("/pending/draftId").asText(id())).put("version",rev)
                .put("expectedVersion",rev).put("status","PENDING_CONFIRM").put("projectTitle",ProjectLifecycle.title(p));
        draft.remove("contentHash");
        draft.put("contentHash",hash(draft));
        p.put("status",kind.toUpperCase(Locale.ROOT)+"_REVIEW").set("pending",draft);
    }

    void profile(ObjectNode p) {
        var profile=obj();
        profile.set("facts",p.get("facts"));
        profile.set("calendar",p.get("calendar"));
        profile.set("examDate",p.at("/calendar/examDate"));
        profile.putArray("groups").addObject().put("groupId","profile").put("title","项目画像").set("facts",p.get("facts"));
        publish(p,"profile",profile);
    }

    ObjectNode patch(String owner,String pid,String did,ObjectNode input) {
        input.put("projectId",pid).put("draftId",did);
        var p=store.read(owner,pid,false);
        return store.mutate(owner,"patch",input,p.get("version").asLong(),state->{
            if(!state.has("pending")||!did.equals(state.at("/pending/draftId").asText())
                    ||input.path("expectedVersion").asLong(-1)!=state.at("/pending/version").asLong()) throw stale(state);
            var old=state.get("pending").deepCopy();
            var patch=input.path("patch");
            String kind=required(old,"kind");
            store.enabled(state,kind.equals("profile")?"conversationV2":"plannerV2");
            switch(kind) {
                case "profile" -> {
                    String target=required(input,"factId");
                    boolean found=false;
                    for(var fact:state.path("facts")) if(target.equals(required(fact,"factId"))) {
                        if(patch.hasNonNull("calendar")) {
                            try {state.set("calendar",CalendarCompiler.compile((ObjectNode)patch.get("calendar")));}
                            catch(RuntimeException ex) {throw new BusinessException(422,"请核对日期及时间规则");}
                        } else for(var rule:state.at("/calendar/rules"))
                            if(target.equals(rule.path("sourceFactId").asText())) throw new BusinessException(422,"修改时间时请同时提供日历规则");
                        if(!patch.hasNonNull("typedValue")) throw new BusinessException(422,"请输入更正值");
                        ((ObjectNode)fact).put("kind","stated").put("sourceRef",required(input,"requestId"))
                                .set("typedValue",patch.get("typedValue"));
                        found=true;
                    }
                    if(!found) throw new BusinessException(404,"字段不可用");
                    profile(state);
                }
                case "path" -> {
                    ObjectNode copy=((ObjectNode)old).deepCopy();
                    String target=required(input,"pathNodeId");
                    boolean found=false;
                    ObjectNode selected=null;
                    for(var phase:copy.path("phases")) for(var n:phase.path("nodes"))
                        if(target.equals(required(n,"nodeId"))) {
                            selected=(ObjectNode)phase;
                            for(String field:List.of("goal","title","requires")) if(patch.has(field)) ((ObjectNode)n).set(field,patch.get(field));
                            found=true;
                        }
                    if(!found) throw new BusinessException(404,"节点不可用");
                    if(patch.has("daysCount")) {
                        String other=required(patch,"balancePhaseId");
                        ObjectNode donor=null;
                        for(var phase:copy.path("phases")) if(other.equals(required(phase,"phaseId"))) donor=(ObjectNode)phase;
                        if(donor==null||donor==selected) throw new BusinessException(422,"请指定另一个调配阶段");
                        int next;
                        try {next=CalendarCompiler.integer(patch.get("daysCount"),1,state.at("/calendar/days").asInt());}
                        catch(IllegalArgumentException ex) {throw new BusinessException(422,"阶段天数超出范围");}
                        int difference=next-selected.get("daysCount").asInt();
                        donor.put("daysCount",donor.get("daysCount").asInt()-difference);
                        selected.put("daysCount",next);
                        copy.put("adjustmentReason",required(patch,"reason"));
                    }
                    var updated=CurriculumDesigner.validatePath(copy,state.get("calendar"));
                    var changes=updated.putArray("affectedPhases");
                    for(var phase:updated.path("phases")) {
                        var prior=old.path("phases").get(phase.get("ordinal").asInt()-1);
                        if(!phase.path("days").equals(prior.path("days"))) {
                            var entry=changes.addObject().put("phaseId",required(phase,"phaseId"));
                            entry.set("old",prior.path("days"));
                            entry.set("new",phase.get("days"));
                        }
                    }
                    publish(state,kind,updated);
                }
                case "plan" -> {
                    var copy=((ObjectNode)old).deepCopy();
                    var day=StudyEvents.day(copy,required(input,"dayId"));
                    boolean found=false;
                    int minutes=day.path("reviewMinutes").asInt()+day.at("/assessment/minutes").asInt();
                    for(var u:day.get("units")) {
                        if(required(u,"unitId").equals(required(input,"unitId"))) {
                            for(String key:List.of("title","objective","activities","criterion","minutes"))
                                if(patch.has(key)) ((ObjectNode)u).set(key,patch.get(key));
                            found=true;
                        }
                        if(!u.path("minutes").isInt()||u.get("minutes").asInt()<1||u.get("minutes").asInt()>1440
                                ||u.path("activities").isEmpty()) throw new BusinessException(422,"请核对单元时长和活动");
                        minutes+=u.get("minutes").asInt();
                    }
                    if(!found) throw new BusinessException(404,"单元不可用");
                    if(minutes>day.get("minutes").asInt()) throw new BusinessException(422,"超过每日预算",
                            Map.of("deficitMinutes",minutes-day.get("minutes").asInt()));
                    day.put("minutesPlanned",minutes);
                    publish(state,kind,copy);
                }
                default -> throw stale(state);
            }
            var result=obj();
            result.setAll((ObjectNode)state.get("pending"));
            result.set("previous",old);
            return result;
        });
    }

    ObjectNode confirm(String owner,ObjectNode input) {
        var previous=store.replay(owner,"confirm",input,false);
        if(previous!=null) return previous;
        var p=store.read(owner,required(input,"projectId"),false);
        return store.mutate(owner,"confirm",input,p.get("version").asLong(),state->accept(state,input));
    }

    private ObjectNode accept(ObjectNode p,JsonNode request) {
        var draft=p.path("pending");
        String kind=required(request,"kind");
        store.enabled(p,kind.equals("profile")?"conversationV2":"plannerV2");
        if(!p.path("status").asText().equals(kind.toUpperCase(Locale.ROOT)+"_REVIEW")
                || !kind.equals(draft.path("kind").asText())
                || !required(request,"draftId").equals(draft.path("draftId").asText())
                || request.path("expectedVersion").asLong(-1)!=draft.path("version").asLong()
                || !required(request,"contentHash").equals(draft.path("contentHash").asText())) throw stale(p);
        var result=obj().put("confirmed",true).put("kind",kind);
        String project=required(p,"projectId");
        long version=p.get("version").asLong();
        p.set(kind,p.remove("pending"));
        switch(kind) {
            case "profile" -> {
                for(var f:p.path("facts")) store.db.update("insert into project_fact values(?,?,?,?)",
                        project,required(f,"factId"),version,f.toString());
                store.db.update("insert into availability_rule values(?,?,?)",project,version,p.get("calendar").toString());
                p.put("status","MATERIALS");
                result.put("message","已确认画像。请选择学习资料，也可以无资料继续。");
            }
            case "path" -> {
                evidence.regions(p);
                p.put("status","PLANNING");
                result.putArray("jobIds").add(store.enqueue(p,"plan",obj(),10));
                result.put("message","已确认路径，正在准备逐日清单。");
            }
            case "plan" -> {
                evidence.regions(p);
                p.put("status","ACTIVE").put("planRev",version);
                var jobs=result.putArray("jobIds");
                int index=0;
                for(var day:draft.path("days")) {
                    int order=0;
                    for(var u:day.path("units")) {
                        String uid=required(u,"unitId");
                        store.db.update("insert into study_unit values(?,?,?,?,?,?)",uid,project,required(day,"dayId"),version,++order,u.toString());
                        if(index<4) jobs.add(store.enqueue(p,"lesson",obj().put("unitId",uid),10+index));
                    }
                    index++;
                }
                result.put("message","已启用每日计划，正在准备首日教学。");
            }
            default -> throw stale(p);
        }
        return result;
    }

    ObjectNode chat(String owner,ObjectNode request) {
        var input=request.deepCopy();
        if(!input.hasNonNull("requestId")) input.put("requestId",required(input,"clientTurnId"));
        var receipt=store.once(owner,"chat",input,()->decideTurn(owner,input));
        if(input.hasNonNull("contextRef")) {
            var current=store.read(owner,required(input,"projectId"),false);
            selections.verifyReferences(current,selections.resolve(owner,current,input.get("contextRef")),receipt);
            if(store.db.queryForList("select session_id from project_session where owner_id=? and project_id=? and session_id=? and deleted=false",
                    String.class,owner,required(input,"projectId"),required(receipt,"sessionId")).isEmpty())
                throw new BusinessException(404,"会话不可用");
        }
        attachments.verify(owner,input,receipt);
        return receipt;
    }

    private ObjectNode decideTurn(String owner,ObjectNode input) {
        String content=input.path("content").asText("");
        if(content.isBlank()||content.length()>12000) throw new BusinessException(422,"请核对输入长度");
        var before=input.hasNonNull("projectId")?store.read(owner,required(input,"projectId"),false):
                obj().put("version",0).put("status","PROFILING").put("timezone","Asia/Shanghai");
        long version=before.path("version").asLong();
        boolean unbound=!input.hasNonNull("projectId");
        long chatRev=unbound?general.revision(owner,input.path("sessionId").asText(""),false):version;
        if("ARCHIVED".equals(before.path("status").asText())) throw conflict("ARCHIVED","归档项目只读，请先恢复项目");
        long requested=input.hasNonNull("expectedVersion")?input.path("expectedVersion").asLong(-1):chatRev;
        if(requested!=chatRev) {
            // START_UNIT may commit after the reader fetched the block but before its first question.
            // Keep the original version for a second, locked check when the answer is saved.
            if(unbound||!"ACTIVE".equals(before.path("status").asText())
                    ||!input.path("expectedVersion").isIntegralNumber()
                    ||input.at("/contextRef/unitRev").asLong(-1)!=before.path("planRev").asLong()
                    ||input.hasNonNull("attachmentId")||!input.path("attachmentIds").isEmpty()
                    ||!store.onlyStudySince(before,requested)) throw stale(before);
        }
        store.enabled(before,"conversationV2");

        guard.check(owner,input,input.at("/contextRef/unitId").asText(null));
        boolean selectionTurn=input.hasNonNull("contextRef");
        if(selectionTurn&&unbound) throw new BusinessException(422,"选区必须绑定学习项目");
        if(selectionTurn&&!input.hasNonNull("sessionId")) before.remove(List.of("sessionId","history"));
        if(!input.hasNonNull("sessionId")&&before.has("sessionId")&&store.db.queryForList("""
                select session_id from project_session where owner_id=? and project_id=? and session_id=? and deleted=false
                """,String.class,owner,required(before,"projectId"),required(before,"sessionId")).isEmpty()) {
            before.remove(List.of("sessionId","history"));
        }
        String session=input.path("sessionId").asText(before.path("sessionId").asText(""));
        ArrayNode earlier=null;
        if(!session.isEmpty()) {
            String pid=unbound?"":required(before,"projectId");
            var rows=store.db.queryForList("select coalesce(unit_id,'') from project_session where owner_id=? and project_id=? and session_id=? and deleted=false",
                    String.class,owner,pid,session);
            if(rows.isEmpty()) throw new BusinessException(404,"会话不可用");
            if(selectionTurn&&rows.get(0).isEmpty())
                throw conflict("SESSION_MISMATCH","请使用当前单元的答疑会话");
            if(!rows.get(0).isEmpty()) {
                String actual=rows.get(0);
                if(input.hasNonNull("contextRef")&&!actual.equals(input.at("/contextRef/unitId").asText()))
                    throw conflict("SESSION_MISMATCH","选区不属于当前单元会话");
                guard.check(owner,input,actual);
                before.set("sessionUnit",UnitAuthor.unit(before,actual));
            }
            earlier=TurnMemory.history(store,owner,session,before);
            before.put("sessionId",session);
        }
        var context=before.deepCopy().put("content",content).put("today",LocalDate.now(ZoneId.of(required(before,"timezone"))).toString());
        if(earlier!=null&&!earlier.isEmpty()) context.set("earlier",earlier);
        context.remove(List.of("displayTitle","lastAdjustment","turnOffsets","features","planningJob","profile"));
        for(String key:List.of("plan","path")) if(context.get(key) instanceof ObjectNode approved)
            approved.remove(List.of("draftId","contentHash","status","expectedVersion"));
        if(input.hasNonNull("contextRef")) {
            var selection=selections.resolve(owner,before,input.get("contextRef"));
            var day=StudyEvents.day(before,required(selection.get("unit"),"dayId"));
            if("IN_PROGRESS".equals(day.at("/assessment/status").asText())) throw new BusinessException(403,"请交卷后再进行相关答疑");
            context.set("selection",selection);
            if(selection.at("/block/body").hasNonNull("materialId")
                    ||content.matches("(?s).*(资料|课件|原文|原页|文档|上传的文件).*"))
                context.set("referencePages",selections.references(before,selection));
        }
        var preview=attachments.inspect(owner,input,false);
        var guarded=ChatAttachments.context(input,preview,context);
        if(preview!=null) guard.check(owner,guarded,null);
        var turns=before.path("history");
        boolean visible=before.has("pending")&&turns.path(turns.size()-1).path("pendingHash").equals(before.at("/pending/contentHash"));
        boolean explicit=before.has("pending")&&before.at("/pending/draftId").equals(input.get("pendingId"))
                &&before.at("/pending/contentHash").equals(input.get("contentHash"));
        for(var turn:context.path("history")) {
            ((ObjectNode)turn).remove("pendingHash");
            selections.redact(owner,before,(ObjectNode)turn);
            attachments.redact(owner,(ObjectNode)turn);
        }
        if(context.has("pending")) {
            var pending=(ObjectNode)context.get("pending");
            pending.remove("contentHash");
            pending.put("visible",visible||explicit);
            if(visible||explicit) pending.put("draftId","currentDraft");
            else pending.remove("draftId");
        }
        var decision=decisions.decide(context);
        if((visible||explicit)&&"confirm".equals(decision.path("action").asText())
                &&"currentDraft".equals(decision.path("draftId").asText()))
            decision.set("draftId",before.at("/pending/draftId"));
        guard.checkReply(owner,guarded,decision);
        if(preview!=null&&!"answer".equals(decision.path("action").asText()))
            throw new BusinessException(422,"请说明附件中的具体疑问，项目调整请单独确认");
        if(input.hasNonNull("contextRef")&&!"answer".equals(decision.path("action").asText()))
            throw new BusinessException(422,"请说明选区中的具体疑问");
        if(unbound&&"answer".equals(decision.path("action").asText()))
            return general.save(owner,session,chatRev,input,preview,requiredText(decision,"answer",24000));
        java.util.function.Consumer<ObjectNode> checkStudy=null;
        if(input.hasNonNull("contextRef")&&preview==null&&"ACTIVE".equals(before.path("status").asText())
                &&"answer".equals(decision.path("action").asText())&&!decision.has("proposedPatch")) {
            checkStudy=current->{
                if(!"ACTIVE".equals(current.path("status").asText())||!current.path("planRev").equals(before.path("planRev")))
                    throw stale(current);
                var selected=selections.resolve(owner,current,input.get("contextRef"));
                if(!selected.path("block").equals(context.at("/selection/block"))) throw stale(current);
                guard.check(owner,input,required(selected.get("unit"),"unitId"));
                var d=StudyEvents.day(current,required(selected.get("unit"),"dayId"));
                if("IN_PROGRESS".equals(d.at("/assessment/status").asText()))
                    throw new BusinessException(403,"请交卷后再进行相关答疑");
            };
        }
        return store.mutate(owner,"chat",input,unbound?version:requested,checkStudy,p->{
            // Keep project-level history independent of the reader's transient session.
            var projectSession=p.get("sessionId");
            var projectHistory=p.get("history");
            if(unbound&&!session.isEmpty()) general.bind(owner,session,chatRev,p);
            if(!session.isEmpty()) {
                p.put("sessionId",session);
                p.set("history",before.path("history").isArray()?before.get("history"):obj().putArray("history"));
            }
            if(session.isEmpty()) p.remove(List.of("sessionId","history"));
            if(!p.has("sessionId")) {
                p.put("sessionId",id());
                store.db.update("""
                    insert into project_session(session_id,project_id,owner_id,scope,unit_id,title,updated)
                    values(?,?,?,?,?,'学习对话',utc_timestamp(6))
                    """,required(p,"sessionId"),required(p,"projectId"),owner,selectionTurn?"unit":"project",
                        selectionTurn?required(input.get("contextRef"),"unitId"):null);
            }
            var result=apply(p,decision,input);
            if(context.has("referencePages")) {
                result.put("referenceDigest",hash(context.get("referencePages")));
                selections.verifyReferences(p,context.get("selection"),result);
            }
            var history=p.withArray("history");
            history.addObject().put("id",required(input,"requestId")).put("user",content).put("assistant",result.path("message").asText());
            String sid=required(p,"sessionId");
            if(store.db.update("update project_session set updated=utc_timestamp(6) where owner_id=? and session_id=? and deleted=false",owner,sid)!=1)
                throw new BusinessException(404,"会话不可用");
            var turn=(ObjectNode)history.get(history.size()-1);
            attachments.bind(owner,input,preview,turn,result);
            turn.put("action",result.path("action").asText());
            if(decision.hasNonNull("topicId")) turn.set("topicId",decision.get("topicId"));
            if(p.has("pending")&&!result.has("proposedPatch")) turn.set("pendingHash",p.at("/pending/contentHash"));
            if(result.has("referenceDigest")) turn.set("referenceDigest",result.get("referenceDigest"));
            if(input.has("contextRef")) turn.set("contextRef",input.get("contextRef"));
            store.db.update("insert into project_turn values(?,?,?,?,?,?)",owner,required(p,"projectId"),sid,
                    required(input,"requestId"),p.get("version").asLong()+p.path("turnOffsets").path(sid).asLong(),turn.toString());
            if(history.size()>6) history.remove(0);
            if(selectionTurn) {
                p.remove(List.of("sessionId","history"));
                if(projectSession!=null) p.set("sessionId",projectSession);
                if(projectHistory!=null) p.set("history",projectHistory);
            }
            return result.put("sessionId",sid);
        });
    }

    static int explicitUnitCount(String request) {
        var m=java.util.regex.Pattern.compile("(?:^|[，。；,;])(?:请|希望|今天|当天|课程|学习|计划|共|只|要|将课程|安排)*(?:分成|分为|分|安排|改为)([一二两12])个?(?:学习|教学)?单元(?![吗？?])")
                .matcher(request.replaceAll("\\s+",""));
        if(!m.find()) return 0;
        int n="一1".contains(m.group(1))?1:2;
        return m.find()?0:n;
    }

    private ObjectNode apply(ObjectNode p,ObjectNode d,ObjectNode input) {
        String action=required(d,"action");
        var draft=p.path("pending");
        var reply=obj().put("action",action);
        switch(action) {
            case "confirm" -> {
                if(!draft.isObject() || !draft.get("draftId").equals(d.get("draftId"))
                        || input.hasNonNull("pendingId")&&!draft.get("draftId").equals(input.get("pendingId")))
                    return reply.put("message","请指定要确认的草稿。");
                var history=p.path("history");
                var last=history.path(history.size()-1);
                boolean explicit=input.hasNonNull("pendingId")&&input.hasNonNull("contentHash");
                if(input.hasNonNull("contentHash")&&!input.get("contentHash").equals(draft.get("contentHash"))) throw stale(p);
                if(!explicit&&!last.path("pendingHash").equals(draft.get("contentHash")))
                    return reply.put("action","ask").put("message","请先核对当前版本的草稿，再确认是否继续。");
                return accept(p,draft);
            }
            case "save" -> {
                if(d.path("controlUnverified").asBoolean())
                    return reply.put("message","已保留当前进度。需要变更状态时，请明确要操作的项目或草稿。");
                String quote=d.path("prerequisiteQuote").asText("").strip();
                if("MATERIALS".equals(p.path("status").asText())&&!quote.isBlank()&&quote.length()<=200
                        &&input.path("content").asText().contains(quote)) {
                    for(var prior:p.path("facts"))
                        if(quote.equals(prior.path("typedValue").asText())) return reply.put("message","这条先修情况已记录，仍可继续选择资料。");
                    var fact=obj().put("factId",id()).put("label","先修知识补充").put("kind","stated")
                            .put("typedValue",quote).put("impact","设计路径时核对是否需要先修复习")
                            .put("sourceRef",required(input,"requestId"));
                    p.withArray("facts").add(fact);
                    store.db.update("insert into project_fact values(?,?,?,?)",required(p,"projectId"),
                            required(fact,"factId"),p.get("version").asLong(),fact.toString());
                    reply.set("addedFact",fact);
                    return reply.put("message","已补充先修情况："+quote+"。课程和已确认画像保持不变，可继续选择资料。");
                }
                if(d.hasNonNull("refusedTopic")) p.set("refusedTopic",d.get("refusedTopic"));
                if(draft.isObject()||p.get("version").asLong()>1) {
                    p.remove("previousQuestion");
                    return reply.put("message",draft.isObject()?"已保留待审草稿，尚未确认。":"已暂存当前进度。");
                }
            }
            case "pause" -> {
                if(!p.has("resumeStatus")) p.put("resumeStatus",required(p,"status")).put("status","PAUSED");
                return reply.put("message","已暂停，草稿和进度会保留。");
            }
            case "resume" -> {
                if(p.has("resumeStatus")) p.set("status",p.remove("resumeStatus"));
                return reply.put("message",p.path("previousQuestion").asText("继续当前学习项目。"));
            }
            case "answer" -> { return ProfileSuggestion.answer(p,d,input); }
            case "materials" -> {
                if(!"MATERIALS".equals(required(p,"status"))) throw stale(p);
                p.put("status","DESIGNING");
                reply.putArray("jobIds").add(store.enqueue(p,"path",obj(),10));
                return reply.put("message","正在设计路径，完成后请确认范围。");
            }
        }
        if(!Set.of("PROFILING","PROFILE_REVIEW").contains(required(p,"status")))
            return reply.put("message","请先查看当前阶段，已确认内容保持不变。");
        var facts=new LinkedHashMap<String,JsonNode>();
        p.path("facts").forEach(f->facts.put(required(f,"factId"),f));
        var original=new LinkedHashMap<>(facts);
        d.path("removeIds").forEach(f->facts.remove(f.asText()));
        for(var f:d.path("facts")) {
            var clean=obj().put("sourceRef",required(input,"requestId"));
            for(String key:List.of("factId","label","typedValue","kind","impact")) clean.set(key,f.get(key));
            String fid=required(f,"factId");
            var prior=original.get(fid);
            if(prior!=null&&prior.path("typedValue").equals(clean.path("typedValue"))
                    &&prior.path("kind").equals(clean.path("kind"))) facts.put(fid,prior);
            else facts.put(fid,clean);
        }
        int units=explicitUnitCount(input.path("content").asText());
        if(units>0&&d.path("calendar").path("days").asInt(p.at("/calendar/days").asInt())==1)
            facts.put("unitCount",obj().put("factId","unitCount").put("label","当天学习单元数")
                    .put("typedValue",String.valueOf(units)).put("kind","stated").put("impact","按指定数量安排当天教学单元")
                    .put("sourceRef",required(input,"requestId")));
        boolean progress=!original.equals(facts)||d.hasNonNull("calendar")&&!d.get("calendar").equals(p.get("calendar"))
                ||d.hasNonNull("title")&&!d.get("title").equals(p.get("title"));
        if(progress) p.remove("pending");
        p.putArray("facts").addAll(facts.values());
        for(String key:List.of("title","calendar","readiness","refusedTopic"))
            if(d.hasNonNull(key)) p.set(key,d.get(key));
        if(action.equals("draft") && p.has("calendar")&&!facts.isEmpty()) {
            profile(p);
            p.remove("previousQuestion");
            return reply.put("message","请核对全部画像。共 "+p.at("/calendar/days")+" 天，"+p.at("/calendar/minutes")+" 分钟。");
        }
        if(progress) p.put("status","PROFILING");
        int idle=progress?0:p.path("idle").asInt()+1;
        int count=p.path("questions").asInt();
        String topic=d.path("topicId").asText("unknown");
        var topics=p.withObject("/topics");
        p.put("idle",idle);
        boolean repeated=!progress&&d.hasNonNull("question")&&d.get("question").equals(p.get("previousQuestion"));
        if(!action.equals("ask")||repeated||idle>=2||count>=6||topics.path(topic).asInt()>=2||topic.equals(p.path("refusedTopic").asText())) {
            p.remove("previousQuestion");
            return reply.put("action","save").put("message","已暂存当前画像。可以继续补充、采用建议或稍后再来。");
        }
        topics.put(topic,topics.path(topic).asInt()+1);
        p.put("questions",count+1).put("previousQuestion",d.get("question").asText());
        return reply.put("message",p.get("previousQuestion").asText());
    }

}
