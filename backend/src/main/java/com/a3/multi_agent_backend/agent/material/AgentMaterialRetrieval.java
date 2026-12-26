package com.a3.multi_agent_backend.agent.material;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
public class AgentMaterialRetrieval {
    static final String SOURCE_PREFIX = "material-segment:";
    private static final int MAX_TOP_K = 10;
    private static final String ACTIVE_INDEX = """
            x.material_id=m.id AND x.user_id=m.user_id AND x.version=m.version AND x.revision=?
            """;

    private final JdbcTemplate jdbc;
    private final AgentMaterialIndex index;

    public AgentMaterialRetrieval(JdbcTemplate jdbc, AgentMaterialIndex index) {
        this.jdbc = jdbc;
        this.index = index;
    }

    public MaterialSearchResult search(String owner, String question, String courseName, int topK) {
        return search(owner, question, courseName, topK, false);
    }

    /** Untagged documents from the same owner may serve as evidence for a selected course. */
    public MaterialSearchResult searchForAnswer(String owner, String question, String courseName, int topK) {
        return search(owner, question, courseName, topK, true);
    }

    public MaterialSearchResult searchSelected(String owner, String question, List<String> materialIds, int topK) {
        if (materialIds == null || materialIds.isEmpty() || materialIds.size() > com.a3.multi_agent_backend.agent.run.AgentRun.MAX_PROFILE_MATERIALS)
            throw new BusinessException(400, "请选择最多 " + com.a3.multi_agent_backend.agent.run.AgentRun.MAX_PROFILE_MATERIALS + " 份资料");
        return search(owner, question, null, topK, false, materialIds);
    }

    private MaterialSearchResult search(String owner, String question, String courseName, int topK, boolean includeUntagged) {
        return search(owner, question, courseName, topK, includeUntagged, List.of());
    }
    private MaterialSearchResult search(String owner, String question, String courseName, int topK, boolean includeUntagged,
                                         List<String> materialIds) {
        if (!StringUtils.hasText(owner)) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "请先登录");
        }
        if (!StringUtils.hasText(question)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "请提供检索问题");
        }
        int limit = topK <= 0 ? 5 : Math.min(topK, MAX_TOP_K);
        String course = StringUtils.hasText(courseName) ? courseName.strip() : null;
        var scope = new ArrayList<Object>();
        scope.add(index.revision());
        scope.add(owner);
        String courseFilter = "";
        if (course != null) {
            courseFilter = includeUntagged ? " AND (m.course_name=? OR m.course_name IS NULL OR m.course_name='')" : " AND m.course_name=?";
            scope.add(course);
        }
        if (!materialIds.isEmpty()) {
            courseFilter += " AND m.id IN (" + String.join(",", Collections.nCopies(materialIds.size(), "?")) + ")";
            scope.addAll(materialIds);
        }

        Counts counts = counts(scope, courseFilter);
        var terms = index.queryTerms(question);
        List<MaterialSearchResult.Hit> hits = counts.segments() == 0 || terms.isEmpty()
                ? List.of() : hits(scope, courseFilter, terms, counts, limit);
        String status = counts.ready() == 0 ? MaterialSearchResult.NO_READY_MATERIAL
                : hits.isEmpty() ? MaterialSearchResult.NO_MATCH : MaterialSearchResult.OK;
        String evidence = counts.ready() == 0 ? MaterialSearchResult.EVIDENCE_UNAVAILABLE
                : hits.isEmpty() ? MaterialSearchResult.EVIDENCE_NONE : MaterialSearchResult.EVIDENCE_GROUNDED;
        return new MaterialSearchResult(status, counts.libraryState(), evidence, question, course, limit,
                counts.ready(), counts.processing(), counts.failed(), counts.segments(), hits);
    }

    private Counts counts(List<Object> scope, String courseFilter) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(m.status='READY' AND x.material_id IS NOT NULL),0) ready,
                       COALESCE(SUM(m.status='PROCESSING' OR (m.status='READY' AND x.material_id IS NULL)),0) processing,
                       COALESCE(SUM(m.status='FAILED'),0) failed,
                       COALESCE(SUM(CASE WHEN m.status='READY' THEN x.segment_count ELSE 0 END),0) segments,
                       COALESCE(SUM(CASE WHEN m.status='READY' THEN x.token_count ELSE 0 END),0) tokens
                FROM agent_material m LEFT JOIN agent_material_search_state x ON
                """ + ACTIVE_INDEX + """
                WHERE m.user_id=? AND m.superseded_by IS NULL AND m.status IN ('READY','PROCESSING','FAILED')
                """ + courseFilter, (rs, row) -> new Counts(rs.getInt("ready"), rs.getInt("processing"),
                rs.getInt("failed"), rs.getInt("segments"), rs.getLong("tokens")), scope.toArray());
    }

    private List<MaterialSearchResult.Hit> hits(List<Object> scope, String courseFilter, List<byte[]> terms, Counts counts,
                                                int limit) {
        String placeholders = String.join(",", Collections.nCopies(terms.size(), "?"));
        var args = new ArrayList<>(scope);
        args.addAll(terms);
        args.add(counts.segments());
        args.add(Math.max(1.0, (double) counts.tokens() / counts.segments()));
        args.add(limit);
        // Match postings and rank segment IDs first. Original text is read only for the limited top results.
        String sql = """
                WITH matched AS (
                    SELECT t.term,t.segment_id,t.frequency,d.token_count
                    FROM agent_material_search_term t
                    JOIN agent_material_search_document d ON d.segment_id=t.segment_id
                    JOIN agent_material_segment s ON s.id=t.segment_id AND s.user_id=t.user_id
                    JOIN agent_material m ON m.id=s.material_id AND m.user_id=s.user_id AND m.version=s.version
                    JOIN agent_material_search_state x ON
                """ + ACTIVE_INDEX + """
                    WHERE t.user_id=? AND m.status='READY' AND m.superseded_by IS NULL
                """ + courseFilter + " AND t.term IN (" + placeholders + ")" + """
                ),
                frequencies AS (SELECT term,COUNT(*) df FROM matched GROUP BY term),
                best AS (
                    SELECT m.segment_id,
                           SUM(LOG(1.0 + (GREATEST(? - f.df,0) + 0.5)/(f.df + 0.5)) *
                               m.frequency * 2.2 / (m.frequency + 1.2 * (0.25 + 0.75 * m.token_count/?))) score
                    FROM matched m JOIN frequencies f ON m.term=f.term
                    GROUP BY m.segment_id ORDER BY score DESC,m.segment_id LIMIT ?
                )
                SELECT s.id, s.material_id, s.version, s.page_no, s.heading, s.locator, LEFT(s.text,1000) excerpt,
                       s.content_hash, m.title, m.course_name, best.score
                FROM best JOIN agent_material_segment s ON s.id=best.segment_id
                JOIN agent_material m ON m.id=s.material_id AND m.user_id=s.user_id AND m.version=s.version
                ORDER BY best.score DESC, s.id
                """;
        return jdbc.query(sql, (rs, row) -> {
            String materialId = rs.getString("material_id");
            long segmentId = rs.getLong("id");
            return new MaterialSearchResult.Hit(SOURCE_PREFIX + materialId + ":" + segmentId, materialId,
                    rs.getString("title"), rs.getInt("version"), segmentId, rs.getObject("page_no", Integer.class),
                    rs.getString("heading"), rs.getString("locator"), rs.getString("excerpt"),
                    rs.getString("content_hash"), Math.round(rs.getDouble("score") * 10_000d) / 10_000d,
                    rs.getString("course_name") == null ? "" : rs.getString("course_name"));
        }, args.toArray());
    }

    private record Counts(int ready, int processing, int failed, int segments, long tokens) {
        String libraryState() {
            if (ready > 0) return MaterialSearchResult.LIBRARY_READY;
            if (processing > 0) return MaterialSearchResult.LIBRARY_INDEXING;
            return failed > 0 ? MaterialSearchResult.LIBRARY_FAILED : MaterialSearchResult.LIBRARY_EMPTY;
        }
    }
}
