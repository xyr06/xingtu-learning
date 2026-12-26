package com.a3.multi_agent_backend.agent.material;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 引用有效性检查：读取时重新核对账号归属、资料状态、版本与片段内容哈希。
 * 历史消息只要有一条引用失效，调用方就沿用撤回策略，不再展示该答复。
 */
@Service
public class AgentMaterialCitationAccess {
    public static final String VALID = "VALID";
    public static final String WITHDRAWN = "WITHDRAWN";
    public static final String MATERIAL_NOT_FOUND = "MATERIAL_NOT_FOUND";
    public static final String NOT_OWNED = "NOT_OWNED";
    public static final String NOT_READY = "NOT_READY";
    public static final String VERSION_SUPERSEDED = "VERSION_SUPERSEDED";
    public static final String SEGMENT_GONE = "SEGMENT_GONE";
    public static final String CONTENT_CHANGED = "CONTENT_CHANGED";
    public static final String INVALID_REQUEST = "INVALID_REQUEST";
    public static final String WITHHELD_MESSAGE = "原答复引用的资料已删除、替换或无法核对。请重新提问。";
    private static final int MAX_CITATIONS = 20;
    private static final Pattern CONTENT_HASH = Pattern.compile("[a-f0-9]{64}");
    private static final Pattern MATERIAL_ID = Pattern.compile("MAT[A-Z0-9]{20}");

    private final JdbcTemplate jdbc;

    public AgentMaterialCitationAccess(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 单条引用核对。返回状态与是否仍可作为证据展示。 */
    public Check check(String owner, String materialId, Long segmentId, String contentHash, Integer version) {
        if (owner == null || owner.isBlank()) {
            return new Check(false, NOT_OWNED, "未登录或账号无效", materialId, segmentId);
        }
        if (materialId == null || !MATERIAL_ID.matcher(materialId).matches() || segmentId == null
                || contentHash == null || !CONTENT_HASH.matcher(contentHash).matches()) {
            return new Check(false, INVALID_REQUEST, "引用缺少必要元数据或格式不合法", materialId, segmentId);
        }
        List<Map<String, Object>> materials = jdbc.queryForList(
                "SELECT id, user_id userId, status, version, superseded_by supersededBy FROM agent_material WHERE id=?",
                materialId);
        if (materials.isEmpty()) {
            return new Check(false, MATERIAL_NOT_FOUND, "资料不存在", materialId, segmentId);
        }
        Map<String, Object> material = materials.get(0);
        if (!owner.equals(String.valueOf(material.get("userId")))) {
            return new Check(false, NOT_OWNED, "引用资料不属于当前账号", materialId, segmentId);
        }
        String status = String.valueOf(material.get("status"));
        if (AgentMaterialService.STATUS_DELETED.equals(status)) {
            return new Check(false, WITHDRAWN, WITHHELD_MESSAGE, materialId, segmentId);
        }
        if (AgentMaterialService.STATUS_SUPERSEDED.equals(status) || material.get("supersededBy") != null) {
            return new Check(false, VERSION_SUPERSEDED, "引用资料已有新版本，请重新检索", materialId, segmentId);
        }
        if (!AgentMaterialService.STATUS_READY.equals(status)) {
            return new Check(false, NOT_READY, "引用资料尚未就绪", materialId, segmentId);
        }
        int currentVersion = material.get("version") instanceof Number number ? number.intValue() : 1;
        if (version != null && version != currentVersion) {
            return new Check(false, VERSION_SUPERSEDED, "引用版本与当前资料版本不一致", materialId, segmentId);
        }
        List<Map<String, Object>> segments = jdbc.queryForList("""
                SELECT s.id, s.content_hash contentHash FROM agent_material_segment s JOIN agent_material m
                  ON m.id=s.material_id AND m.user_id=s.user_id AND m.version=s.version
                WHERE s.user_id=? AND s.material_id=? AND s.id=? AND s.version=?
                  AND m.status='READY' AND m.superseded_by IS NULL
                """, owner, materialId, segmentId, currentVersion);
        if (segments.isEmpty()) {
            return new Check(false, SEGMENT_GONE, "引用片段已不存在", materialId, segmentId);
        }
        if (!contentHash.equals(String.valueOf(segments.get(0).get("contentHash")))) {
            return new Check(false, CONTENT_CHANGED, "引用片段内容已变化", materialId, segmentId);
        }
        return new Check(true, VALID, null, materialId, segmentId);
    }

    public static String identity(JsonNode citation) {
        return citation.path("materialId").asText() + ":" + citation.path("version").asInt() + ":"
                + citation.path("segmentId").asLong() + ":" + citation.path("contentHash").asText();
    }

    /** Resolve only the exact still-authorized segment; never follow a replacement. */
    public Map<String, Object> source(String owner, JsonNode citation) {
        Integer version = integral(citation, "version");
        if (version == null) return Map.of("status", INVALID_REQUEST, "message", "旧引用缺少版本定位，请重新提问。");
        var check = check(owner, text(citation, "materialId"), integralLong(citation, "segmentId"),
                text(citation, "contentHash"), version);
        if (!check.valid()) return Map.of("status", check.status(), "message", check.reason());
        var rows = jdbc.queryForList("""
                SELECT m.id materialId, m.title, m.file_name fileName, s.id segmentId, s.version,
                       s.page_no pageNo, s.locator, s.text, s.content_hash contentHash
                FROM agent_material_segment s JOIN agent_material m ON m.id=s.material_id
                  AND m.user_id=s.user_id AND m.version=s.version
                WHERE m.user_id=? AND m.id=? AND s.id=? AND s.version=? AND s.content_hash=?
                  AND m.status='READY' AND m.superseded_by IS NULL
                """, owner, check.materialId(), check.segmentId(), version, text(citation, "contentHash"));
        return rows.size() == 1 ? Map.of("status", VALID, "source", rows.get(0))
                : Map.of("status", SEGMENT_GONE, "message", "引用片段已变化，请重新提问。");
    }

    /** 批量核对；最多 20 条，保持请求顺序。 */
    public Batch batch(String owner, JsonNode citations) {
        List<Check> checks = new ArrayList<>();
        if (citations != null && citations.isArray()) {
            int index = 0;
            for (JsonNode node : citations) {
                if (index++ >= MAX_CITATIONS) {
                    checks.add(new Check(false, INVALID_REQUEST, "引用数量超过上限", null, null));
                    break;
                }
                checks.add(check(owner, text(node, "materialId"),
                        integralLong(node, "segmentId"), text(node, "contentHash"), integral(node, "version")));
            }
        }
        boolean allValid = !checks.isEmpty() && checks.stream().allMatch(Check::valid);
        return new Batch(allValid, checks.size(), checks);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isTextual() ? value.textValue() : null;
    }

    private static Integer integral(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isIntegralNumber() && value.canConvertToInt() ? value.intValue() : null;
    }

    private static Long integralLong(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isIntegralNumber() && value.canConvertToLong() ? value.longValue() : null;
    }

    public record Check(boolean valid, String status, String reason, String materialId, Long segmentId) {
    }

    public record Batch(boolean allValid, String status, int total, List<Check> results, String message) {
        public Batch(boolean allValid, int total, List<Check> results) {
            this(allValid, allValid ? VALID : results.stream()
                            .filter(check -> !check.valid())
                            .map(check -> check.status().toLowerCase(Locale.ROOT))
                            .findFirst().orElse(INVALID_REQUEST),
                    total, results,
                    allValid ? null : WITHHELD_MESSAGE);
        }
    }
}
