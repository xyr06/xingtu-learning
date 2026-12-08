package com.a3.multi_agent_backend.service;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

@Service
public class PersonalDocumentImportService {
    private static final Logger log = LoggerFactory.getLogger(PersonalDocumentImportService.class);
    private static final long MAX_BYTES = 10L * 1024 * 1024;
    private static final String FIELDS = "job_id jobId, file_name fileName, course_name courseName, title, status, message, imported_set_id importedSetId";
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final PersonalDocumentParser parser;
    private final QuestionPlatformService questions;
    private final Executor executor;
    private final TransactionTemplate transaction;
    private final Path root;
    private final Set<String> active = ConcurrentHashMap.newKeySet();

    public PersonalDocumentImportService(JdbcTemplate jdbc, ObjectMapper json, PersonalDocumentParser parser,
            QuestionPlatformService questions, @Qualifier("questionParseExecutor") Executor executor,
            PlatformTransactionManager transactions, @Value("${app.upload-dir:uploads}") String uploadDir) {
        this.jdbc = jdbc; this.json = json; this.parser = parser; this.questions = questions; this.executor = executor;
        this.transaction = new TransactionTemplate(transactions);
        this.root = Paths.get(uploadDir).toAbsolutePath().normalize().resolve("private-documents");
    }

    public Map<String, Object> capabilities() { return parser.capabilities(); }

    public List<Map<String, Object>> list(String owner) {
        return jdbc.queryForList("SELECT " + FIELDS + " FROM personal_document_import WHERE user_id = ? ORDER BY create_time DESC LIMIT 20", owner);
    }

    public Map<String, Object> upload(String owner, MultipartFile file, String course, String title) {
        if (!StringUtils.hasText(owner)) throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "请先登录");
        if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES) throw invalid("请选择不超过 10MB 的文件");
        String name = Optional.ofNullable(file.getOriginalFilename()).orElse("").replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (!Set.of("pdf", "doc", "docx").contains(ext)) throw invalid("只支持 PDF、DOC、DOCX 文件");
        parser.requireConfigured(ext);
        if (!StringUtils.hasText(course)) course = "计算机网络";
        if (!StringUtils.hasText(title)) title = name;
        if (name.length() > 255 || course.length() > 100 || title.length() > 255) throw invalid("文件名、课程名或标题过长");
        String id = "DOC" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.ROOT);
        Path path = sourcePath(id, ext);
        try {
            Files.createDirectories(root);
            try (var in = file.getInputStream(); var out = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW)) {
                byte[] bytes = in.readNBytes((int) MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) throw invalid("文件不能超过 10MB");
                out.write(bytes);
            }
            jdbc.update("""
                    INSERT INTO personal_document_import (job_id, user_id, file_name, file_ext, course_name, title, status, message)
                    VALUES (?, ?, ?, ?, ?, ?, 'queued', '文件已保存，等待后台识别')
                    """, id, owner, name, ext, course.trim(), title.trim());
        } catch (Exception e) {
            try { Files.deleteIfExists(path); } catch (Exception ignored) { }
            if (e instanceof BusinessException business) throw business;
            throw invalid("文件保存失败，请重试");
        }
        return retry(owner, id);
    }

    public Map<String, Object> get(String owner, String id) {
        Map<String, Object> result = owned(owner, id, false);
        Object raw = result.remove("resultJson");
        result.remove("fileExt");
        if (raw != null && Set.of("ready", "imported").contains(result.get("status"))) {
            try { result.put("preview", json.readValue(raw.toString(), new TypeReference<Map<String, Object>>() {})); }
            catch (Exception e) { throw invalid("识别结果读取失败，请重新识别"); }
        }
        return result;
    }

    public Map<String, Object> retry(String owner, String id) {
        Map<String, Object> job = owned(owner, id, false);
        if ("imported".equals(job.get("status"))) return get(owner, id);
        String ext = job.get("fileExt").toString();
        parser.requireConfigured(ext);
        if (!active.add(id)) return get(owner, id);
        jdbc.update("UPDATE personal_document_import SET status='parsing', message='正在识别，请稍候', result_json=NULL WHERE job_id=? AND user_id=?", id, owner);
        try {
            executor.execute(() -> {
                try {
                    Map<String, Object> preview = parser.parse(sourcePath(id, ext), ext, job.get("courseName").toString(), job.get("title").toString());
                    jdbc.update("UPDATE personal_document_import SET status='ready', message='识别完成，请核对并补全答案后导入', result_json=? WHERE job_id=? AND user_id=? AND status='parsing'",
                            json.writeValueAsString(preview), id, owner);
                } catch (Exception e) {
                    // Do not expose provider responses, request bodies, credentials or local paths to the client.
                    String message = e instanceof BusinessException && ((BusinessException) e).getCode() == 400
                            ? e.getMessage() : "识别失败，请检查模型服务配置、文件是否损坏，或稍后重试";
                    jdbc.update("UPDATE personal_document_import SET status='failed', message=? WHERE job_id=? AND user_id=? AND status='parsing'", message, id, owner);
                    log.warn("Private document parsing failed, job={}, type={}", id, e.getClass().getSimpleName());
                } finally { active.remove(id); }
            });
        } catch (RuntimeException e) {
            active.remove(id);
            jdbc.update("UPDATE personal_document_import SET status='failed', message='识别队列已满，请稍后重试' WHERE job_id=? AND user_id=?", id, owner);
        }
        return get(owner, id);
    }

    public Map<String, Object> confirm(String owner, String id, Map<String, Object> editedPreview) {
        return transaction.execute(status -> {
            Map<String, Object> job = owned(owner, id, true);
            if ("imported".equals(job.get("status"))) return questions.getQuestionSetDetail(job.get("importedSetId").toString(), owner);
            if (!"ready".equals(job.get("status"))) throw invalid("请等待识别完成后再确认导入");
            Map<String, Object> detail = questions.importPersonalSet(owner, editedPreview);
            jdbc.update("UPDATE personal_document_import SET status='imported', imported_set_id=?, result_json=?, message='已确认导入私人题库' WHERE job_id=? AND user_id=?",
                    detail.get("setId"), json.valueToTree(editedPreview).toString(), id, owner);
            return detail;
        });
    }

    public void delete(String owner, String id) {
        Map<String, Object> job = owned(owner, id, false);
        if (active.contains(id)) throw invalid("识别正在进行，请等待完成后删除");
        try { Files.deleteIfExists(sourcePath(id, job.get("fileExt").toString())); }
        catch (Exception e) { throw invalid("文件删除失败，请重试"); }
        jdbc.update("DELETE FROM personal_document_import WHERE job_id=? AND user_id=?", id, owner);
    }

    public org.springframework.core.io.Resource sourceFile(String owner, String id) {
        Map<String, Object> job = owned(owner, id, false);
        Path path = sourcePath(id, job.get("fileExt").toString());
        if (!Files.isRegularFile(path)) throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "原文件不存在或已删除");
        return new org.springframework.core.io.FileSystemResource(path);
    }

    private Map<String, Object> owned(String owner, String id, boolean lock) {
        if (!StringUtils.hasText(owner)) throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "请先登录");
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT " + FIELDS + ", file_ext fileExt, result_json resultJson FROM personal_document_import WHERE job_id=? AND user_id=?" + (lock ? " FOR UPDATE" : ""), id, owner);
        if (rows.isEmpty()) throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "识别任务不存在或不属于当前账号");
        return rows.get(0);
    }

    private Path sourcePath(String id, String ext) {
        if (!id.matches("DOC[A-Z0-9]{20}") || !Set.of("pdf", "doc", "docx").contains(ext)) throw invalid("文件标识不合法");
        return root.resolve(id + "." + ext);
    }

    private BusinessException invalid(String message) { return new BusinessException(ErrorCode.PARAMS_ERROR, message); }
}
