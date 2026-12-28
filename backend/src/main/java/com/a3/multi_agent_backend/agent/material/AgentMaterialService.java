package com.a3.multi_agent_backend.agent.material;

import com.a3.multi_agent_backend.agent.material.AgentMaterialExtractor.Extraction;
import com.a3.multi_agent_backend.agent.material.AgentMaterialExtractor.Segment;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * 账号级星图资料库：上传、列表、详情/处理状态、重试、删除。
 * 文件存放在私有目录，索引写入 agent_material_segment，所有读取路径都带 user_id。
 */
@Service
public class AgentMaterialService {
    private static final Logger log = LoggerFactory.getLogger(AgentMaterialService.class);
    public static final String STATUS_PROCESSING = "PROCESSING";
    public static final String STATUS_READY = "READY";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_SUPERSEDED = "SUPERSEDED";
    public static final String STATUS_DELETED = "DELETED";
    private static final Set<String> LIVE = Set.of(STATUS_PROCESSING, STATUS_READY);
    private static final String ID_PATTERN = "MAT[A-Z0-9]{20}";
    private static final String OWNER_PATTERN = "[A-Za-z0-9_-]{1,64}";
    private static final String COLUMNS = """
            id, user_id userId, file_name fileName, file_ext fileType, byte_size byteSize, checksum,
            title, course_name courseName, version, status, failure_code failureCode,
            failure_message failureMessage, summary, segment_count segmentCount, char_count charCount,
            page_count pageCount, replaces_id replacesId, superseded_by supersededBy,
            EXISTS (SELECT 1 FROM agent_material_search_state x WHERE x.material_id=agent_material.id
                    AND x.user_id=agent_material.user_id AND x.version=agent_material.version AND x.revision=?) searchReady,
            DATE_FORMAT(done_time, '%Y-%m-%dT%H:%i:%s') doneTime,
            DATE_FORMAT(create_time, '%Y-%m-%dT%H:%i:%s') createdTime,
            DATE_FORMAT(update_time, '%Y-%m-%dT%H:%i:%s') updatedTime
            """;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    @org.springframework.beans.factory.annotation.Autowired private MaterialPages pages;
    @org.springframework.beans.factory.annotation.Autowired private OfficePages office;
    @Value("${agent.v2.ocrV2:false}") private boolean ocrV2;
    private final AgentMaterialExtractor extractor;
    private final AgentMaterialIndex searchIndex;
    private final AgentMaterialKeywords keywords;
    private final Executor executor;
    private final Path root;
    private final long maxBytes;
    private final int maxMaterials;
    private final Set<String> active = ConcurrentHashMap.newKeySet();
    @org.springframework.beans.factory.annotation.Autowired(required=false) private MaterialParsingAgent parsingAgent;

    public AgentMaterialService(JdbcTemplate jdbc, PlatformTransactionManager transactions,
                                AgentMaterialExtractor extractor, AgentMaterialIndex searchIndex, AgentMaterialKeywords keywords,
                                @Qualifier("agentMaterialIndexExecutor") Executor executor,
                                @Value("${app.upload-dir:uploads}") String uploadDir,
                                @Value("${agent.material.max-bytes:26214400}") long maxBytes,
                                @Value("${agent.material.max-materials-per-user:20}") int maxMaterials) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactions);
        this.extractor = extractor;
        this.searchIndex = searchIndex;
        this.keywords = keywords;
        this.executor = executor;
        this.root = Paths.get(uploadDir).toAbsolutePath().normalize().resolve("star-materials");
        this.maxBytes = maxBytes;
        this.maxMaterials = maxMaterials;
    }

    public Map<String, Object> capabilities() {
        Map<String, Object> capabilities = new LinkedHashMap<>();
        capabilities.put("extensions", List.of("pdf", "pptx", "docx", "txt", "md", "markdown", "png", "jpg", "jpeg", "webp"));
        capabilities.put("maxBytes", maxBytes);
        capabilities.put("maxMaterialsPerUser", maxMaterials);
        capabilities.put("statuses", List.of(STATUS_PROCESSING, STATUS_READY, STATUS_FAILED, STATUS_SUPERSEDED));
        capabilities.put("ocrSupported", parsingAgent!=null && parsingAgent.supportsVision());
        if (parsingAgent!=null) capabilities.put("agent",parsingAgent.capability());
        capabilities.put("deterministicExtraction", parsingAgent==null || !parsingAgent.supportsVision());
        capabilities.put("extractionStrategy", "LOCAL_TEXT_FIRST_WITH_OPTIONAL_VISION");
        capabilities.put("retrievalIndexRevision", searchIndex.revision());
        if(ocrV2) {
            capabilities.put("extensions",List.of("pdf","ppt","pptx","doc","docx","xls","xlsx","txt","md","markdown","png","jpg","jpeg","webp"));
            capabilities.put("extractionStrategy","DOCUMENT_CLASSIFICATION_AND_PAGE_OCR");
            capabilities.put("deterministicExtraction",false);
            capabilities.put("officeRendererConfigured",office.configured());
        }
        return capabilities;
    }

    public Map<String, Object> upload(String owner, MultipartFile file, String courseName, String title,
                                      String replaceOf) {
        String userId = requireOwner(owner);
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, MaterialFailure.EMPTY_FILE.message());
        }
        if (file.getSize() > maxBytes) {
            throw new BusinessException(ErrorCode.MATERIAL_LIMIT, MaterialFailure.FILE_TOO_LARGE.message());
        }
        String fileName = safeFileName(file.getOriginalFilename());
        String extension = extensionOf(fileName);
        if (!AgentMaterialExtractor.isSupported(extension)&&!(ocrV2&&OfficePages.EXT.contains(extension))) {
            throw new BusinessException(ErrorCode.MATERIAL_UNSUPPORTED, MaterialFailure.UNSUPPORTED_TYPE.message());
        }
        String resolvedTitle = StringUtils.hasText(title) ? title.strip() : fileName;
        if (resolvedTitle.length() > 200) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "标题过长");
        }
        String resolvedCourse = StringUtils.hasText(courseName) ? courseName.strip() : null;
        if (resolvedCourse != null && resolvedCourse.length() > 100) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "课程名过长");
        }

        byte[] bytes;
        try (InputStream input = file.getInputStream()) {
            bytes = input.readNBytes((int) Math.min(maxBytes + 1, Integer.MAX_VALUE));
        } catch (IOException failure) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "读取上传文件失败，请重试");
        }
        if (bytes.length > maxBytes) {
            throw new BusinessException(ErrorCode.MATERIAL_LIMIT, MaterialFailure.FILE_TOO_LARGE.message());
        }
        String checksum = sha256(bytes);
        Optional<Map<String, Object>> duplicate = duplicateOf(userId, checksum);
        if (duplicate.isPresent()) {
            Map<String, Object> view = view(duplicate.get());
            view.put("duplicate", true);
            return view;
        }

        Map<String, Object> previous = null;
        if (StringUtils.hasText(replaceOf)) {
            previous = replaceableTarget(userId, replaceOf.strip());
        }
        requireQuota(userId, previous != null);

        String id = "MAT" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.ROOT);
        Path path = sourcePath(userId, id, extension);
        int version = previous == null ? 1 : nextVersion(userId, String.valueOf(previous.get("id")));
        try {
            Files.createDirectories(path.getParent());
            Files.write(path, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            String previousId = previous == null ? null : String.valueOf(previous.get("id"));
            transaction.execute(status -> {
                // 替换不立即切换旧版本：旧 READY 版本在新版本索引成功前保持可检索、可引用。
                jdbc.update("""
                        INSERT INTO agent_material (id, user_id, file_name, file_ext, byte_size, checksum, title,
                            course_name, version, status, replaces_id, failure_message)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, '文件已保存，正在抽取与建立索引')
                        """, id, userId, fileName, extension, bytes.length, checksum, resolvedTitle, resolvedCourse,
                        version, STATUS_PROCESSING, previousId);
                return null;
            });
        } catch (IOException | RuntimeException failure) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException ignored) {
                // The upload already failed; the orphan check reports the file separately.
            }
            jdbc.update("DELETE FROM agent_material WHERE id=? AND user_id=?", id, userId);
            if (failure instanceof BusinessException business) {
                throw business;
            }
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "文件保存失败，请重试");
        }
        if (!active.add(id)) {
            throw new BusinessException(ErrorCode.MATERIAL_CONFLICT, "资料正在处理，请等待完成");
        }
        scheduleOwned(userId, id, extension);
        return get(userId, id);
    }

    public Map<String, Object> list(String owner, int page, int size, String status) {
        String userId = requireOwner(owner);
        int safePage = Math.max(1, page);
        int safeSize = Math.min(50, Math.max(1, size));
        List<Object> arguments = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE user_id = ? AND status <> 'DELETED'");
        arguments.add(userId);
        if (StringUtils.hasText(status)) {
            String normalized = status.strip().toUpperCase(Locale.ROOT);
            if (!Set.of(STATUS_PROCESSING, STATUS_READY, STATUS_FAILED, STATUS_SUPERSEDED).contains(normalized)) {
                throw new BusinessException(ErrorCode.PARAMS_ERROR, "状态筛选值不合法");
            }
            where.append(" AND status = ?");
            arguments.add(normalized);
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM agent_material" + where, Long.class, arguments.toArray());
        List<Object> pageArguments = new ArrayList<>(arguments);
        pageArguments.add(0, searchIndex.revision());
        pageArguments.add(safeSize);
        pageArguments.add((safePage - 1) * safeSize);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT " + COLUMNS + " FROM agent_material" + where + " ORDER BY create_time DESC, id DESC LIMIT ? OFFSET ?",
                pageArguments.toArray());
        List<Map<String, Object>> records = rows.stream().map(AgentMaterialService::view).toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", records);
        result.put("total", total == null ? 0 : total);
        result.put("page", safePage);
        result.put("size", safeSize);
        result.put("pages", total == null || total == 0 ? 0 : (int) ((total + safeSize - 1) / safeSize));
        return result;
    }

    public com.fasterxml.jackson.databind.node.ObjectNode confirmPage(String owner,String id,int page,
            com.fasterxml.jackson.databind.JsonNode input) {
        return pages.confirm(requireOwner(owner),id,page,input);
    }

    public com.fasterxml.jackson.databind.node.ObjectNode page(String owner,String id,int page) {
        var result=pages.page(owner,id,page);
        var row=owned(owner,id);
        if(!result.path("fileRev").asText().equals(row.get("checksum")))
            throw new BusinessException(409,"资料已更新，请刷新原页");
        result.put("fileName",row.get("fileName").toString()).put("materialVersion",((Number)row.get("version")).intValue());
        String ext=row.get("fileType").toString();
        var file=sourcePath(owner,id,ext);
        try {
            byte[] png=pages.preview(file,ext,page,String.valueOf(row.get("checksum")));
            return result.put("preview","data:image/png;base64,"+java.util.Base64.getEncoder().encodeToString(png));
        } catch(IOException e) {throw new BusinessException(404,"原页不可用");}
    }

    public Map<String, Object> get(String owner, String id) {
        String userId = requireOwner(owner);
        Map<String, Object> row = owned(userId, id);
        if (STATUS_DELETED.equals(row.get("status"))) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "资料不存在或已删除");
        }
        Map<String, Object> view = view(row);
        view.put("replacement", replacementOf(userId, id));
        if(ocrV2) {
            String rev=String.valueOf(row.get("checksum"));
            view.put("fileRev",rev);
            view.put("pageProgress",pages.progress(id,rev));
        }
        return view;
    }

    /** 当前资料的在途/已完成替换版本，供页面提示「新版本处理中，旧版本仍可用」。 */
    private Map<String, Object> replacementOf(String userId, String id) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, status, version, failure_code failureCode,
                       DATE_FORMAT(create_time, '%Y-%m-%dT%H:%i:%s') createdTime
                FROM agent_material WHERE user_id=? AND replaces_id=? AND status <> 'DELETED'
                ORDER BY create_time DESC LIMIT 1
                """, userId, id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * 修复 D1 遗留的替换状态：旧版本已被置为 SUPERSEDED，但替代版本失败或缺失。
     * 有片段且无其他在用子版本的旧资料恢复为 READY；无片段的标记为可重试失败。
     */
    public Map<String, Object> repairLegacyReplacements() {
        List<Map<String, Object>> candidates = jdbc.queryForList("""
                SELECT old.id oldId, old.user_id userId, child.id childId, child.status childStatus
                FROM agent_material old
                LEFT JOIN agent_material child ON child.id = old.superseded_by AND child.user_id = old.user_id
                WHERE old.status = 'SUPERSEDED' AND (child.id IS NULL OR child.status = 'FAILED')
                """);
        int restored = 0;
        int markedFailed = 0;
        int skipped = 0;
        for (Map<String, Object> candidate : candidates) {
            String userId = String.valueOf(candidate.get("userId"));
            String oldId = String.valueOf(candidate.get("oldId"));
            List<String> live = jdbc.queryForList("""
                    SELECT id FROM agent_material WHERE user_id=? AND replaces_id=?
                        AND status IN ('PROCESSING','READY')
                    """, String.class, userId, oldId);
            if (!live.isEmpty()) {
                skipped++;
                continue;
            }
            Long segments = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM agent_material_segment WHERE user_id=? AND material_id=?",
                    Long.class, userId, oldId);
            if (segments != null && segments > 0) {
                int updated = jdbc.update("""
                        UPDATE agent_material SET status=?, superseded_by=NULL, failure_code=NULL,
                            failure_message=NULL, segment_count=? WHERE id=? AND user_id=? AND status=?
                        """, STATUS_READY, segments, oldId, userId, STATUS_SUPERSEDED);
                restored += updated;
            } else {
                int updated = jdbc.update("""
                        UPDATE agent_material SET status=?, superseded_by=NULL, failure_code=?,
                            failure_message=?, segment_count=0, char_count=0 WHERE id=? AND user_id=? AND status=?
                        """, STATUS_FAILED, MaterialFailure.INTERRUPTED.code(),
                        "旧版本已无可复用片段，请重新上传", oldId, userId, STATUS_SUPERSEDED);
                markedFailed += updated;
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("checked", candidates.size());
        result.put("restored", restored);
        result.put("markedFailed", markedFailed);
        result.put("skipped", skipped);
        if (candidates.size() > 0) {
            log.warn("Repaired legacy material replacements, checked={}, restored={}, markedFailed={}, skipped={}",
                    candidates.size(), restored, markedFailed, skipped);
        }
        return result;
    }

    public Map<String, Object> segments(String owner, String id, int page, int size) {
        String userId = requireOwner(owner);
        Map<String, Object> row = owned(userId, id);
        if (!STATUS_READY.equals(row.get("status"))) {
            throw new BusinessException(ErrorCode.MATERIAL_CONFLICT, "资料尚未就绪，暂无可读片段");
        }
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT s.id, s.version, s.seq, s.page_no pageNo, s.heading, s.locator, s.text,
                       s.char_count charCount, s.content_hash contentHash
                FROM agent_material_segment s JOIN agent_material m
                  ON m.id=s.material_id AND m.user_id=s.user_id AND m.version=s.version
                WHERE s.user_id=? AND s.material_id=? AND m.status='READY' AND m.superseded_by IS NULL
                ORDER BY s.seq LIMIT ? OFFSET ?
                """, userId, id, safeSize, (safePage - 1) * safeSize);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("materialId", id);
        result.put("page", safePage);
        result.put("size", safeSize);
        result.put("total", intValue(row.get("segmentCount"), 0));
        result.put("segments", rows);
        return result;
    }

    public Map<String, Object> retry(String owner, String id) {
        String userId = requireOwner(owner);
        Map<String, Object> row = owned(userId, id);
        Object status = row.get("status");
        if (STATUS_PROCESSING.equals(status)) {
            throw new BusinessException(ErrorCode.MATERIAL_CONFLICT, "资料正在处理，请等待完成");
        }
        if (STATUS_READY.equals(status)) {
            if (!indexReady(row)) {
                executor.execute(() -> tryBackfill(userId, id));
                return get(userId, id);
            }
            throw new BusinessException(ErrorCode.MATERIAL_CONFLICT, "资料已就绪，无需重试");
        }
        if (STATUS_DELETED.equals(status)) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "资料不存在或已删除");
        }
        if (!STATUS_FAILED.equals(status)) {
            throw new BusinessException(ErrorCode.MATERIAL_CONFLICT, "只有处理失败的当前版本可以重试");
        }
        String extension = String.valueOf(row.get("fileType"));
        Path path = sourcePath(userId, id, extension);
        if (!Files.isRegularFile(path)) {
            throw new BusinessException(ErrorCode.MATERIAL_CONFLICT, "原文件已丢失，请重新上传");
        }
        if (!active.add(id)) {
            throw new BusinessException(ErrorCode.MATERIAL_CONFLICT, "资料正在处理，请等待完成");
        }
        try {
            transaction.executeWithoutResult(attempt -> {
                int changed = jdbc.update("""
                        UPDATE agent_material SET status=?, failure_code=NULL, failure_message='正在重新抽取与建立索引',
                            segment_count=0 WHERE id=? AND user_id=? AND status=? AND superseded_by IS NULL
                        """, STATUS_PROCESSING, id, userId, STATUS_FAILED);
                if (changed != 1) {
                    throw new BusinessException(ErrorCode.MATERIAL_CONFLICT, "资料状态已变化，请刷新后重试");
                }
                jdbc.update("DELETE FROM agent_material_segment WHERE user_id=? AND material_id=?", userId, id);
                // A retry keeps completed pages for the same checksum.
                searchIndex.removeState(userId, id);
            });
        } catch (RuntimeException failure) {
            active.remove(id);
            throw failure;
        }
        scheduleOwned(userId, id, extension);
        return get(userId, id);
    }

    public void delete(String owner, String id) {
        String userId = requireOwner(owner);
        Map<String, Object> row = owned(userId, id);
        if (STATUS_DELETED.equals(row.get("status"))) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "资料不存在或已删除");
        }
        if (STATUS_PROCESSING.equals(row.get("status")) || active.contains(id)) {
            throw new BusinessException(ErrorCode.MATERIAL_CONFLICT, "资料正在处理，请等待完成后再删除");
        }
        Path path = sourcePath(userId, id, String.valueOf(row.get("fileType")));
        try {
            transaction.execute(status -> {
                // 与索引/版本切换保持同一加锁顺序：先锁资料行，再动片段，避免与在途替换互相死锁。
                var locked = jdbc.queryForList("SELECT status FROM agent_material WHERE id=? AND user_id=? FOR UPDATE",
                        String.class, id, userId);
                if (locked.isEmpty() || STATUS_DELETED.equals(locked.get(0))) {
                    throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "资料不存在或已删除");
                }
                if (STATUS_PROCESSING.equals(locked.get(0))) {
                    throw new BusinessException(ErrorCode.MATERIAL_CONFLICT, "资料正在处理，请等待完成后再删除");
                }
                jdbc.update("DELETE FROM agent_material_segment WHERE user_id=? AND material_id=?", userId, id);
                jdbc.update("delete from material_page where material_id=?",id);
                searchIndex.removeState(userId, id);
                jdbc.update("""
                        UPDATE agent_material SET status=?, segment_count=0, summary=NULL,
                            failure_message='资料已删除，历史引用不再有效' WHERE id=? AND user_id=?
                        """, STATUS_DELETED, id, userId);
                return null;
            });
        } catch (DataAccessException conflict) {
            // 与在途索引/替换的短暂锁冲突按可重试冲突处理，不暴露 5xx。
            log.warn("Material delete conflicted with an in-flight update, id={}, type={}", id,
                    conflict.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.MATERIAL_CONFLICT, "资料正在更新，请稍后重试删除");
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException failure) {
            // The row is already tombstoned, so the material is no longer citable; report for cleanup only.
            log.warn("Deleted material file could not be removed, id={}, type={}", id, failure.getClass().getSimpleName());
        }
    }

    /** 服务重启后把残留的处理中状态收敛为可重试的失败，避免资料永久卡在 PROCESSING。 */
    public int recoverInterrupted() {
        int recovered = jdbc.update("""
                UPDATE agent_material SET status=?, failure_code=?, failure_message=?
                WHERE status=?
                """, STATUS_FAILED, MaterialFailure.INTERRUPTED.code(), MaterialFailure.INTERRUPTED.message(),
                STATUS_PROCESSING);
        if (recovered > 0) {
            jdbc.update("DELETE s FROM agent_material_segment s JOIN agent_material m ON m.id = s.material_id "
                    + "WHERE m.status <> 'READY'");
            log.warn("Recovered interrupted star material jobs, count={}", recovered);
        }
        return recovered;
    }

    void scheduleIndexBackfill() {
        executor.execute(() -> {
            String after = "";
            int indexed = 0;
            int skippedOrFailed = 0;
            List<Map<String, Object>> pending;
            do {
                pending = jdbc.queryForList("""
                        SELECT m.id, m.user_id owner FROM agent_material m
                        LEFT JOIN agent_material_search_state x
                          ON x.material_id=m.id AND x.user_id=m.user_id AND x.version=m.version AND x.revision=?
                        WHERE m.status='READY' AND m.superseded_by IS NULL AND m.id>? AND x.material_id IS NULL
                        ORDER BY m.id LIMIT 32
                        """, searchIndex.revision(), after);
                for (var row : pending) {
                    after = row.get("id").toString();
                    if (tryBackfill(row.get("owner").toString(), after)) indexed++;
                    else skippedOrFailed++;
                }
            } while (pending.size() == 32);
            log.info("Star material search backfill, indexed={}, skippedOrFailed={}", indexed, skippedOrFailed);
        });
    }

    private boolean tryBackfill(String owner, String id) {
        try {
            return backfillMaterial(owner, id);
        } catch (RuntimeException failure) {
            log.warn("Star material search backfill failed, id={}, type={}", id, failure.getClass().getSimpleName());
            return false;
        }
    }

    private boolean backfillMaterial(String owner, String id) {
        return Boolean.TRUE.equals(transaction.execute(transactionStatus -> {
            var row = lockIndexSource(owner, id, STATUS_READY);
            if (row.isEmpty()) return false;
            var source = row.get(0);
            int version = intValue(source.get("version"), 1);
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM agent_material_search_state
                        WHERE material_id=? AND user_id=? AND version=? AND revision=?)
                    """, Boolean.class, id, owner, version, searchIndex.revision()))) return false;
            searchIndex.write(owner, id, version, source.get("title").toString(), Set.of());
            return true;
        }));
    }

    private List<Map<String, Object>> lockIndexSource(String owner, String id, String status) {
        return jdbc.queryForList("""
                SELECT version,title FROM agent_material
                WHERE id=? AND user_id=? AND status=? AND superseded_by IS NULL FOR UPDATE
                """, id, owner, status);
    }

    /** 调用方必须已经占用 active 标记；任务结束（含失败）时释放。 */
    private void scheduleOwned(String userId, String id, String extension) {
        try {
            executor.execute(() -> {
                try {
                    index(userId, id, extension);
                } finally {
                    active.remove(id);
                }
            });
        } catch (RuntimeException rejected) {
            active.remove(id);
            fail(userId, id, MaterialFailure.INTERNAL_ERROR, "索引队列已满，请稍后重试");
        }
    }

    private void index(String userId, String id, String extension) {
        try {
            Path file=sourcePath(userId,id,extension);
            Extraction extraction=ocrV2
                    ? pages.scan(id,String.valueOf(owned(userId,id).get("checksum")),file,extension).segment(extractor,extension.startsWith("ppt"))
                    : extractor.extract(file,extension);
            var optionalTerms = extraction.segments().isEmpty()?Set.<String>of():keywords.extract(extraction);
            transaction.execute(status -> {
                var source = lockIndexSource(userId, id, STATUS_PROCESSING);
                if (source.isEmpty()) return null;
                jdbc.update("DELETE FROM agent_material_segment WHERE user_id=? AND material_id=?", userId, id);
                for (Segment segment : extraction.segments()) {
                    jdbc.update("""
                            INSERT INTO agent_material_segment (material_id, user_id, version, seq, page_no, heading,
                                locator, text, char_count, content_hash)
                            SELECT ?, ?, version, ?, ?, ?, ?, ?, ?, ? FROM agent_material WHERE id=? AND user_id=?
                            """, id, userId, segment.seq(), segment.pageNo(), segment.heading(), segment.locator(),
                            segment.text(), segment.text().length(), sha256(segment.text()), id, userId);
                }
                searchIndex.write(userId, id, intValue(source.get(0).get("version"), 1),
                        source.get(0).get("title").toString(), optionalTerms);
                int ready = jdbc.update("""
                        UPDATE agent_material SET status=?, failure_code=NULL, failure_message=NULL, summary=?,
                            segment_count=?, char_count=?, page_count=?, done_time=NOW()
                        WHERE id=? AND user_id=? AND status=?
                        """, STATUS_READY, summary(extraction), extraction.segments().size(), extraction.charCount(),
                        extraction.pageCount(), id, userId, STATUS_PROCESSING);
                if (ready > 0) {
                    retireReplacedVersion(userId, id);
                }
                return null;
            });
        } catch (MaterialException failure) {
            fail(userId, id, failure.failure());
        } catch (Exception failure) {
            // 不记录文件内容、局部路径或任何凭据，只记录稳定类别。
            log.warn("Star material indexing failed, id={}, type={}", id, failure.getClass().getSimpleName());
            fail(userId, id, MaterialFailure.INTERNAL_ERROR);
        }
    }

    /**
     * 新版本索引成功后在同一事务里切换版本：旧 READY 版本转 SUPERSEDED，并清掉旧片段，避免孤儿片段。
     * 新版本 PROCESSING/FAILED 时旧版本不受影响，仍可检索与引用。
     */
    private void retireReplacedVersion(String userId, String newId) {
        List<String> previous = jdbc.queryForList(
                "SELECT replaces_id FROM agent_material WHERE id=? AND user_id=? AND replaces_id IS NOT NULL",
                String.class, newId, userId);
        if (previous.isEmpty() || previous.get(0) == null) {
            return;
        }
        String previousId = previous.get(0);
        int retired = jdbc.update("""
                UPDATE agent_material SET status=?, superseded_by=?, segment_count=0, char_count=0, page_count=0,
                    failure_code=NULL, failure_message='已被新版本替换，历史引用请重新检索'
                WHERE id=? AND user_id=? AND status=?
                """, STATUS_SUPERSEDED, newId, previousId, userId, STATUS_READY);
        if (retired > 0) {
            jdbc.update("DELETE FROM agent_material_segment WHERE user_id=? AND material_id=?", userId, previousId);
            searchIndex.removeState(userId, previousId);
        }
    }

    private void fail(String userId, String id, MaterialFailure failure) {
        fail(userId, id, failure, failure.message());
    }

    private void fail(String userId, String id, MaterialFailure failure, String message) {
        transaction.executeWithoutResult(status -> {
            int changed = jdbc.update("""
                    UPDATE agent_material SET status=?, failure_code=?, failure_message=?, segment_count=0, char_count=0
                    WHERE id=? AND user_id=? AND status=?
                    """, STATUS_FAILED, failure.code(), message, id, userId, STATUS_PROCESSING);
            if (changed > 0) {
                jdbc.update("DELETE FROM agent_material_segment WHERE user_id=? AND material_id=?", userId, id);
                searchIndex.removeState(userId, id);
            }
        });
    }

    private static String summary(Extraction extraction) {
        StringBuilder summary = new StringBuilder();
        if (extraction.pageCount() > 0) {
            summary.append("共 ").append(extraction.pageCount()).append(" 页，");
        }
        if(extraction.segments().isEmpty()) return summary.append("仅作业提醒，无教学片段").toString();
        summary.append("已切分 ").append(extraction.segments().size()).append(" 个片段，")
                .append(extraction.charCount()).append(" 字");
        return summary.length() > 500 ? summary.substring(0, 500) : summary.toString();
    }

    /** 版本号在整条链上单调递增：即使中间版本失败，下一次替换也不会复用同一版本号。 */
    private int nextVersion(String userId, String targetId) {
        Integer max = jdbc.queryForObject("""
                WITH RECURSIVE chain AS (
                    SELECT id FROM agent_material WHERE user_id = ? AND id = ?
                    UNION ALL
                    SELECT m.id FROM agent_material m JOIN chain c ON m.replaces_id = c.id WHERE m.user_id = ?
                )
                SELECT MAX(m.version) FROM agent_material m JOIN chain c ON m.id = c.id WHERE m.user_id = ?
                """, Integer.class, userId, targetId, userId, userId);
        return (max == null ? 1 : max) + 1;
    }

    private Optional<Map<String, Object>> duplicateOf(String userId, String checksum) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT " + COLUMNS + " FROM agent_material WHERE user_id=? AND checksum=? AND status IN ('PROCESSING','READY')"
                        + " AND superseded_by IS NULL ORDER BY create_time DESC LIMIT 1", searchIndex.revision(), userId, checksum);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** 可替换的目标：必须就绪、未被替换，且同一时刻只允许一个在途替换。 */
    private Map<String, Object> replaceableTarget(String userId, String replaceOf) {
        Map<String, Object> target = owned(userId, replaceOf);
        Object status = target.get("status");
        if (STATUS_DELETED.equals(status)) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "资料不存在或已删除");
        }
        if (STATUS_PROCESSING.equals(status)) {
            throw new BusinessException(ErrorCode.MATERIAL_CONFLICT, "所选资料尚未就绪，请等待完成后再替换");
        }
        if (STATUS_SUPERSEDED.equals(status) || target.get("supersededBy") != null) {
            throw new BusinessException(ErrorCode.MATERIAL_CONFLICT, "该资料已有新版本，请对最新版本替换");
        }
        if (!STATUS_READY.equals(status)) {
            throw new BusinessException(ErrorCode.MATERIAL_CONFLICT, "只有就绪资料可以替换，失败资料请先重试");
        }
        List<String> children = jdbc.queryForList("""
                SELECT id FROM agent_material WHERE user_id=? AND replaces_id=? AND status IN ('PROCESSING','READY')
                """, String.class, userId, replaceOf);
        if (!children.isEmpty()) {
            throw new BusinessException(ErrorCode.MATERIAL_CONFLICT, "该资料已有在途替换版本，请等待其处理完成");
        }
        return target;
    }

    /**
     * 配额按「活跃资料」计算（PROCESSING/READY/FAILED），已替换的旧版本不再占额度。
     * 原位替换时旧版本会在新版本就绪后退役，因此允许在满额时替换。
     */
    private void requireQuota(String userId, boolean replacing) {
        Long active = jdbc.queryForObject("""
                SELECT COUNT(*) FROM agent_material WHERE user_id=? AND status IN ('PROCESSING','READY','FAILED')
                """, Long.class, userId);
        long count = active == null ? 0 : active;
        boolean exceeded = replacing ? count > maxMaterials : count >= maxMaterials;
        if (exceeded) {
            throw new BusinessException(ErrorCode.MATERIAL_LIMIT, MaterialFailure.QUOTA_EXCEEDED.message());
        }
    }

    private Map<String, Object> owned(String userId, String id) {
        if (id == null || !id.matches(ID_PATTERN)) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "资料不存在或已删除");
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT " + COLUMNS + " FROM agent_material WHERE id=?", searchIndex.revision(), id);
        if (rows.isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "资料不存在或已删除");
        }
        Map<String, Object> row = rows.get(0);
        if (!userId.equals(String.valueOf(row.get("userId")))) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "资料不属于当前账号");
        }
        return row;
    }

    static Map<String, Object> view(Map<String, Object> row) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", row.get("id"));
        view.put("fileName", row.get("fileName"));
        view.put("fileType", row.get("fileType"));
        view.put("byteSize", row.get("byteSize"));
        view.put("title", row.get("title"));
        view.put("courseName", row.get("courseName"));
        view.put("version", row.get("version"));
        view.put("status", row.get("status"));
        view.put("failureCode", row.get("failureCode"));
        view.put("failureMessage", row.get("failureMessage"));
        view.put("summary", row.get("summary"));
        view.put("segmentCount", row.get("segmentCount"));
        view.put("charCount", row.get("charCount"));
        view.put("pageCount", row.get("pageCount"));
        view.put("replacesId", row.get("replacesId"));
        view.put("supersededBy", row.get("supersededBy"));
        view.put("indexReady", indexReady(row));
        view.put("quotable", indexReady(row) && intValue(row.get("segmentCount"), 0) > 0);
        view.put("createdTime", row.get("createdTime"));
        view.put("updatedTime", row.get("updatedTime"));
        return view;
    }

    private static boolean indexReady(Map<String, Object> row) {
        Object ready = row.get("searchReady");
        return STATUS_READY.equals(row.get("status")) && row.get("supersededBy") == null
                && (Boolean.TRUE.equals(ready) || (ready instanceof Number number && number.intValue() == 1));
    }
    private String requireOwner(String owner) {
        if (!StringUtils.hasText(owner)) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "请先登录");
        }
        String userId = owner.strip();
        if (!userId.matches(OWNER_PATTERN)) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "登录状态异常，请重新登录");
        }
        return userId;
    }

    private static String safeFileName(String original) {
        String name = Optional.ofNullable(original).orElse("").replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        return name.isBlank() ? "未命名资料" : name;
    }

    private static String extensionOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private Path sourcePath(String userId, String id, String extension) {
        if (!id.matches(ID_PATTERN) || (!AgentMaterialExtractor.isSupported(extension)&&!OfficePages.EXT.contains(extension))) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "文件标识不合法");
        }
        return root.resolve(userId).resolve(id + "." + extension);
    }

    static int intValue(Object value, int fallback) {
        return value instanceof Number number ? number.intValue() : fallback;
    }

    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public static String sha256(String text) {
        return sha256(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
