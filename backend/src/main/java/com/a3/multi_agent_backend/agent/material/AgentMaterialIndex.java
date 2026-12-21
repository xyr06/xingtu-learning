package com.a3.multi_agent_backend.agent.material;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Component
class AgentMaterialIndex {
    private static final Pattern WORD = Pattern.compile("\\p{IsHan}+|[\\p{L}\\p{N}&&[^\\p{IsHan}]]+");
    private static final Set<String> QUESTION_WORDS = Set.of("什么", "如何", "怎么", "请问", "请解", "一下", "为什",
            "是否", "哪些", "多少", "为什么");
    private static final int QUERY_TERM_LIMIT = 64;
    private final JdbcTemplate jdbc;
    private final int hanNgram;

    AgentMaterialIndex(JdbcTemplate jdbc, @Value("${agent.material.han-ngram:2}") int hanNgram) {
        if (hanNgram < 1 || hanNgram > 2) {
            throw new IllegalArgumentException("agent.material.han-ngram must be 1 or 2");
        }
        this.jdbc = jdbc;
        this.hanNgram = hanNgram;
    }

    int revision() {
        return 100 + hanNgram;
    }

    /** The caller holds the material row lock and commits publication with this index. */
    void write(String owner, String materialId, int version, String title, Set<String> keywords) {
        jdbc.update("""
                DELETE d FROM agent_material_search_document d
                JOIN agent_material_segment s ON s.id=d.segment_id
                WHERE s.user_id=? AND s.material_id=?
                """, owner, materialId);
        var segments = jdbc.query("""
                SELECT id, heading, text FROM agent_material_segment
                WHERE user_id=? AND material_id=? AND version=? ORDER BY seq
                """, (rs, index) -> new IndexedSegment(rs.getLong("id"), rs.getString("heading"), rs.getString("text")),
                owner, materialId, version);
        List<Object[]> documents = new ArrayList<>();
        List<Object[]> postings = new ArrayList<>();
        long lengthSum = 0L;
        for (var segment : segments) {
            var terms = frequencies(title + "\n" + (segment.heading() == null ? "" : segment.heading()) + "\n" + segment.text());
            int length = terms.values().stream().mapToInt(Integer::intValue).sum();
            lengthSum += length;
            documents.add(new Object[]{segment.id(), length});
            terms.forEach((term, frequency) -> postings.add(new Object[]{owner, digest(term), segment.id(),
                    frequency + (keywords.contains(term) ? 1 : 0)}));
        }
        jdbc.batchUpdate("INSERT INTO agent_material_search_document (segment_id, token_count) VALUES (?, ?)", documents);
        jdbc.batchUpdate("INSERT INTO agent_material_search_term (user_id, term, segment_id, frequency) VALUES (?, ?, ?, ?)", postings);
        jdbc.update("""
                INSERT INTO agent_material_search_state (material_id, user_id, version, revision, segment_count, token_count)
                VALUES (?, ?, ?, ?, ?, ?) AS incoming
                ON DUPLICATE KEY UPDATE user_id=incoming.user_id, version=incoming.version, revision=incoming.revision,
                    segment_count=incoming.segment_count, token_count=incoming.token_count
                """, materialId, owner, version, revision(), segments.size(), lengthSum);
    }

    void removeState(String owner, String materialId) {
        jdbc.update("DELETE FROM agent_material_search_state WHERE material_id=? AND user_id=?", materialId, owner);
    }

    List<byte[]> queryTerms(String question) {
        return frequencies(question).keySet().stream().limit(QUERY_TERM_LIMIT).map(AgentMaterialIndex::digest).toList();
    }

    Map<String, Integer> frequencies(String input) {
        Map<String, Integer> result = new LinkedHashMap<>();
        var matcher = WORD.matcher(Normalizer.normalize(input, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            String token = matcher.group();
            if (Character.UnicodeScript.of(token.codePointAt(0)) != Character.UnicodeScript.HAN) {
                add(result, token);
                continue;
            }
            int[] points = token.codePoints().toArray();
            int size = Math.min(hanNgram, points.length);
            for (int start = 0; start <= points.length - size; start++) {
                add(result, new String(points, start, size));
            }
        }
        return result;
    }

    private static void add(Map<String, Integer> terms, String term) {
        if (!QUESTION_WORDS.contains(term)) terms.merge(term, 1, Integer::sum);
    }

    private static byte[] digest(String term) {
        return HexFormat.of().parseHex(AgentMaterialService.sha256(term));
    }

    private record IndexedSegment(long id, String heading, String text) {}
}
