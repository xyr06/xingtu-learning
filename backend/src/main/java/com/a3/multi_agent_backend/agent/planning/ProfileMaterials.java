package com.a3.multi_agent_backend.agent.planning;

import com.a3.multi_agent_backend.agent.material.AgentMaterialRetrieval;
import com.a3.multi_agent_backend.agent.run.AgentRun.MaterialLink;
import static com.a3.multi_agent_backend.agent.run.AgentRun.MAX_PROFILE_MATERIALS;
import com.a3.multi_agent_backend.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.*;

/** Read tools for profile discovery and planning. Every lookup is scoped to the authenticated owner. */
@Service
public class ProfileMaterials {
    private final JdbcTemplate jdbc;
    private final AgentMaterialRetrieval retrieval;

    public ProfileMaterials(JdbcTemplate jdbc, AgentMaterialRetrieval retrieval) {
        this.jdbc = jdbc;
        this.retrieval = retrieval;
    }

    public List<Map<String, Object>> available(String owner, String course) {
        return jdbc.query("""
            SELECT id, title, course_name, version, summary FROM agent_material
            WHERE user_id=? AND status='READY' AND superseded_by IS NULL
              AND (? IS NULL OR course_name=? OR course_name IS NULL OR course_name='')
            ORDER BY update_time DESC,id LIMIT 20
            """, (rs, row) -> {
            var value = new LinkedHashMap<String, Object>();
            value.put("materialId", rs.getString("id"));
            value.put("title", rs.getString("title"));
            value.put("courseName", rs.getString("course_name"));
            value.put("version", rs.getInt("version"));
            value.put("summary", rs.getString("summary"));
            return value;
        }, owner, course, course);
    }

    public List<MaterialLink> select(String owner, List<String> ids) {
        if (owner == null || owner.isBlank()) throw new BusinessException(401, "请先登录");
        if (ids == null || ids.size() > MAX_PROFILE_MATERIALS || ids.stream().anyMatch(id -> id == null || id.isBlank() || id.length() > 40))
            throw new BusinessException(400, "请选择最多 " + MAX_PROFILE_MATERIALS + " 份有效资料");
        var result = new ArrayList<MaterialLink>();
        for (String id : new LinkedHashSet<>(ids)) {
            var rows = jdbc.query("""
                SELECT id,version,title,checksum FROM agent_material
                WHERE user_id=? AND id=? AND status='READY' AND superseded_by IS NULL
                """, (rs, row) -> new MaterialLink(rs.getString("id"), rs.getInt("version"),
                        rs.getString("title"), rs.getString("checksum")), owner, id);
            if (rows.size() != 1) throw new BusinessException(404, "资料不可用，请重新选择已处理完成的资料");
            result.add(rows.get(0));
        }
        return List.copyOf(result);
    }

    public List<MaterialLink> validate(String owner, List<MaterialLink> selected) {
        if (selected == null || selected.isEmpty()) return List.of();
        var current = select(owner, selected.stream().map(MaterialLink::materialId).toList());
        for (MaterialLink saved : selected) {
            if (current.stream().noneMatch(now -> now.materialId().equals(saved.materialId())
                    && now.version() == saved.version() && Objects.equals(now.checksum(), saved.checksum())))
                throw new BusinessException(409, "关联资料已更新，请重新选择资料后生成方案");
        }
        return current;
    }

    /** Resolve replacements only when preparing a new path. Existing artifacts keep their exact version binding. */
    public List<MaterialLink> latestReady(String owner, List<MaterialLink> selected) {
        var links = new LinkedHashMap<String, MaterialLink>();
        for (var saved : selected) {
            String id = saved.materialId();
            String predecessor = null;
            int version = saved.version() - 1;
            for (int hop = 0; hop < 32; hop++) {
                var rows = jdbc.query("""
                        SELECT id, version, title, checksum, status, replaces_id, superseded_by
                        FROM agent_material WHERE user_id=? AND id=?
                        """, (rs, row) -> new Version(new MaterialLink(rs.getString("id"), rs.getInt("version"),
                        rs.getString("title"), rs.getString("checksum")), rs.getString("status"),
                        rs.getString("replaces_id"), rs.getString("superseded_by")), owner, id);
                if (rows.isEmpty()) throw replacementUnavailable();
                var current = rows.get(0);
                var link = current.link();
                if (link.version() != version + 1
                        || predecessor != null && !predecessor.equals(current.replaces())
                        || predecessor == null && !saved.checksum().equals(link.checksum())) throw replacementUnavailable();
                if (current.next() == null && "READY".equals(current.status())) {
                    links.put(id, link);
                    break;
                }
                if (current.next() == null || hop == 31) throw replacementUnavailable();
                predecessor = id;
                version = link.version();
                id = current.next();
            }
        }
        return List.copyOf(links.values());
    }

    private record Version(MaterialLink link, String status, String replaces, String next) {}

    private static BusinessException replacementUnavailable() {
        return new BusinessException(409, "关联课件已更换或不可用，请确认最新版本已就绪后再生成路径");
    }

    /** Used inside confirmation's transaction so a concurrent replacement cannot race the commit. */
    @org.springframework.transaction.annotation.Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void validateForCommit(String owner,List<MaterialLink> selected) {
        selected.stream().map(MaterialLink::materialId).distinct().sorted().forEach(id->jdbc.queryForList(
                "SELECT id FROM agent_material WHERE user_id=? AND id=? FOR UPDATE",owner,id));
        validate(owner,selected);
    }

    public List<Map<String, Object>> read(String owner, List<MaterialLink> selected, String query) {
        var links = validate(owner, selected);
        if (links.isEmpty()) return List.of();
        var found = retrieval.searchSelected(owner, query == null || query.isBlank() ? "课程学习重点" : query,
                links.stream().map(MaterialLink::materialId).toList(), 6);
        var result = new ArrayList<Map<String, Object>>();
        for(var hit:found.hits())if(result.stream().noneMatch(source->hit.materialId().equals(source.get("materialId"))))
            result.add(evidence(hit.materialId(),hit.materialTitle(),hit.version(),hit.segmentId(),hit.locator(),hit.pageNo(),hit.text(),hit.contentHash()));
        // Also read the introduction of documents not covered by the query, without pretending it was a ranked hit.
        for (MaterialLink link : links) {
            if (result.stream().noneMatch(e -> link.materialId().equals(e.get("materialId")))) result.addAll(firstEvidence(owner, link));
        }
        for(var hit:found.hits())if(result.size()<Math.max(8, links.size() + 2) && result.stream().noneMatch(source->hit.segmentId().equals(source.get("segmentId"))))
            result.add(evidence(hit.materialId(),hit.materialTitle(),hit.version(),hit.segmentId(),hit.locator(),hit.pageNo(),hit.text(),hit.contentHash()));
        if (result.isEmpty()) throw new BusinessException(409, "资料暂时没有可读内容，请重新处理后再试");
        return List.copyOf(result);
    }

    public List<Map<String, Object>> related(String owner, List<MaterialLink> selected, String topic) {
        if (selected == null || selected.isEmpty()) return List.of();
        return retrieval.searchSelected(owner, topic, selected.stream().map(MaterialLink::materialId).toList(), 2)
                .hits().stream().map(hit -> evidence(hit.materialId(), hit.materialTitle(), hit.version(), hit.segmentId(),
                        hit.locator(), hit.pageNo(), hit.text(), hit.contentHash())).toList();
    }

    List<Map<String, Object>> firstEvidence(String owner, MaterialLink link) {
        return jdbc.query("""
            SELECT s.id,s.locator,s.page_no,s.text,s.content_hash FROM agent_material_segment s
            JOIN agent_material m ON m.id=s.material_id AND m.user_id=s.user_id AND m.version=s.version
            WHERE s.user_id=? AND s.material_id=? AND s.version=? AND m.status='READY' AND m.superseded_by IS NULL
            ORDER BY s.seq LIMIT 1
            """, (rs, row) -> evidence(link.materialId(), link.title(), link.version(), rs.getLong("id"),
                rs.getString("locator"), (Integer) rs.getObject("page_no"), rs.getString("text"),
                rs.getString("content_hash")), owner, link.materialId(), link.version());
    }

    List<Map<String, Object>> coverage(String owner, List<MaterialLink> links) {
        var result = new ArrayList<Map<String, Object>>();
        for (var link : links) {
            result.addAll(jdbc.queryForList("""
                SELECT m.id materialId,m.title,m.version,m.status,m.file_ext fileType,m.page_count pageCount,
                       COUNT(s.id) segmentCount,COUNT(DISTINCT s.page_no) readablePages
                FROM agent_material m LEFT JOIN agent_material_segment s
                  ON s.material_id=m.id AND s.version=m.version AND s.user_id=m.user_id
                WHERE m.user_id=? AND m.id=? AND m.version=? AND m.status='READY' AND m.superseded_by IS NULL
                GROUP BY m.id,m.title,m.version,m.status,m.file_ext,m.page_count
                """, owner, link.materialId(), link.version()));
        }
        return result;
    }

    private static final java.util.regex.Pattern CHAPTER_FILE = java.util.regex.Pattern.compile(
            "(?i)^ch(\\d{1,3})[ _.-]+(.+?)\\.(?:pdf|pptx|docx)$");

    public static Map<String, MaterialLink> numberedChapters(List<MaterialLink> selected) {
        var chapters = new TreeMap<Integer, Map.Entry<String, MaterialLink>>();
        for (var link : selected) {
            var chapter = CHAPTER_FILE.matcher(link.title());
            if (!chapter.matches()) return Map.of();
            int order = Integer.parseInt(chapter.group(1));
            String title = "第 " + order + " 章 · " + shortTitle(chapter.group(2));
            if (chapters.put(order, Map.entry(title, link)) != null) return Map.of();
        }
        var result = new LinkedHashMap<String, MaterialLink>();
        chapters.values().forEach(chapter -> result.put(chapter.getKey(), chapter.getValue()));
        return result;
    }

    private static String shortTitle(String title) {
        String clean = title.strip();
        return clean.substring(0, Math.min(35, clean.length()));
    }

    private Map<String, Object> evidence(String id, String title, int version, Long segment, String locator,
                                         Integer page, String text, String hash) {
        var value = new LinkedHashMap<String, Object>();
        value.put("sourceId", "material-segment:" + id + ":" + segment);
        value.put("sourceType", "material_segment");
        value.put("materialId", id);
        value.put("title", title);
        value.put("version", version);
        value.put("segmentId", segment);
        value.put("locator", locator);
        if (page != null) value.put("pageNo", page);
        value.put("excerpt", text.substring(0, Math.min(800, text.length())));
        value.put("contentHash", hash);
        return value;
    }
}
