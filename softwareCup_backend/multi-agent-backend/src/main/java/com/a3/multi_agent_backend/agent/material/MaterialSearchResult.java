package com.a3.multi_agent_backend.agent.material;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 供 Codex 的 Agent 编排层消费的账号级私有资料检索结果。
 *
 * <p>语义分层（D2 定稿）：
 * <ul>
 *   <li>{@code status}：兼容 D1 的三态，已有调用方无需改动。</li>
 *   <li>{@code libraryState}：账号资料库本身的状态（空库 / 索引中 / 只有失败资料 / 有就绪资料）。</li>
 *   <li>{@code evidenceState}：本次问题是否能拿到证据（有证据 / 有资料但缺证 / 无可用证据）。</li>
 * </ul>
 */
public record MaterialSearchResult(String status, String libraryState, String evidenceState, String query,
                                   String courseName, int topK, int readyMaterials, int processingMaterials,
                                   int failedMaterials, int indexedSegments, List<Hit> hits) {
    public static final String OK = "OK";
    public static final String NO_MATCH = "NO_MATCH";
    public static final String NO_READY_MATERIAL = "NO_READY_MATERIAL";

    public static final String LIBRARY_EMPTY = "EMPTY";
    public static final String LIBRARY_INDEXING = "INDEXING";
    public static final String LIBRARY_FAILED = "FAILED";
    public static final String LIBRARY_READY = "READY";

    public static final String EVIDENCE_GROUNDED = "GROUNDED";
    public static final String EVIDENCE_NONE = "NO_EVIDENCE";
    public static final String EVIDENCE_UNAVAILABLE = "EVIDENCE_UNAVAILABLE";

    /** 命中片段。sourceId 由服务端生成，形如 material-segment:<materialId>:<segmentId>。 */
    public record Hit(String sourceId, String materialId, String materialTitle, int version, Long segmentId,
                      Integer pageNo, String heading, String locator, String text, String contentHash,
                      double score, String courseName) {
    }

    public Map<String, Object> asMap() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("status", status);
        payload.put("libraryState", libraryState);
        payload.put("evidenceState", evidenceState);
        payload.put("query", query);
        payload.put("courseName", courseName == null ? "" : courseName);
        payload.put("topK", topK);
        payload.put("readyMaterials", readyMaterials);
        payload.put("processingMaterials", processingMaterials);
        payload.put("failedMaterials", failedMaterials);
        payload.put("indexedSegments", indexedSegments);
        payload.put("readSegments", hits.size());
        payload.put("hits", hits);
        return payload;
    }
}
