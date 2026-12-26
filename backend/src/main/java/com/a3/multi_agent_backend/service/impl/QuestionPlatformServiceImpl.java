package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.service.ModelRouterService;
import com.a3.multi_agent_backend.service.OssStorageService;
import com.a3.multi_agent_backend.service.QuestionPlatformService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.IIOImage;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@Service
public class QuestionPlatformServiceImpl implements QuestionPlatformService {

    private static final Logger log = LoggerFactory.getLogger(QuestionPlatformServiceImpl.class);
    private static final int DEFAULT_MAX_VISION_PAGES = 80;
    private static final int DEFAULT_VISION_PAGE_BATCH_SIZE = 3;
    private static final int DEFAULT_VISION_RENDER_DPI = 96;
    private static final int DEFAULT_IMAGE_CROP_DPI = 180;
    private static final int MAX_IMAGES_PER_QUESTION = 4;
    private static final double IMAGE_CROP_PADDING_RATIO = 0.012;
    private static final float VISION_JPEG_QUALITY = 0.72f;
    private static final int DEFAULT_AUTO_GENERATION_DAYS = 5;
    private static final int MAX_AUTO_GENERATION_DAYS = 30;
    private static final int MIN_AUTO_QUESTION_COUNT = 5;
    private static final int MAX_AUTO_QUESTION_COUNT = 20;
    private static final List<String> AUTO_QUESTION_TYPES = List.of(
            "single", "multiple", "judge", "fill", "subjective"
    );
    /** 定向组卷（D4 契约 v1）参数边界与幂等占位参数。 */
    private static final int TARGETED_API_VERSION = 1;
    private static final int DEFAULT_TARGETED_QUESTION_COUNT = 5;
    private static final int MAX_TARGETED_QUESTION_COUNT = 20;
    private static final int MAX_TARGETED_KNOWLEDGE_POINTS = 8;
    private static final List<String> TARGETED_SOURCE_MODES = List.of("auto", "bank", "generated");
    private static final List<String> TARGETED_QUESTION_TYPE_ALIASES = List.of(
            "single", "single_choice", "choice",
            "multiple", "multiple_choice",
            "judge", "true_false", "boolean",
            "fill", "fill_blank", "blank",
            "subjective", "essay", "short_answer"
    );
    private static final Pattern TARGETED_IDEMPOTENCY_KEY = Pattern.compile("^[A-Za-z0-9_:.\\-]{8,80}$");
    private static final String REQUEST_STATUS_PENDING = "pending";
    private static final String REQUEST_STATUS_SUCCEEDED = "succeeded";
    /** 占位超时：进程异常退出后，后续相同幂等键可以接管，避免永久卡死。 */
    private static final int REQUEST_PENDING_TIMEOUT_SECONDS = 120;
    private static final int REQUEST_REUSE_POLL_ATTEMPTS = 40;
    private static final long REQUEST_REUSE_POLL_MILLIS = 150L;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.a3.multi_agent_backend.service.LearningPathService studyPaths;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.a3.multi_agent_backend.agent.material.AgentMaterialCitationAccess studyCitations;
    private final ModelRouterService modelRouterService;
    private final OssStorageService ossStorageService;
    private final Executor questionParseExecutor;
    private final Path materialRoot;
    private final Set<String> parsingSetIds = ConcurrentHashMap.newKeySet();
    private static final int MAX_SET_FILES = 5;
    private static final String PRACTICE_STATUS_IN_PROGRESS = "in_progress";
    private static final String PRACTICE_STATUS_JUDGING = "judging";
    private static final String PRACTICE_STATUS_SUBMITTED = "submitted";
    /** 判分占位超时时间：超过后允许后续请求接管，避免异常退出把测验永久卡在 judging。 */
    private static final int PRACTICE_JUDGING_TIMEOUT_SECONDS = 120;
    /**
     * 并发/重复提交等待在途判分的窗口（约 6 秒）。
     * 主观题判分通常需要数秒：窗口太短会让双击的第二个请求直接收到“判分中”提示，
     * 而不是复用同一份成绩（D4 实测 4 秒判分下 1.4 秒窗口必然超时）。
     */
    private static final int PRACTICE_SUBMISSION_POLL_ATTEMPTS = 40;
    private static final long PRACTICE_SUBMISSION_POLL_MILLIS = 150L;
    private TransactionTemplate submissionTransactions;

    @Value("${app.question-parse.max-vision-pages:80}")
    private int maxVisionPages = DEFAULT_MAX_VISION_PAGES;

    @Value("${app.question-parse.vision-page-batch-size:3}")
    private int visionPageBatchSize = DEFAULT_VISION_PAGE_BATCH_SIZE;

    @Value("${app.question-parse.vision-render-dpi:96}")
    private int visionRenderDpi = DEFAULT_VISION_RENDER_DPI;

    @Value("${app.question-parse.image-crop-dpi:180}")
    private int imageCropDpi = DEFAULT_IMAGE_CROP_DPI;

    public QuestionPlatformServiceImpl(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper,
            ModelRouterService modelRouterService,
            OssStorageService ossStorageService,
            @Qualifier("questionParseExecutor") Executor questionParseExecutor,
            @Value("${app.upload-dir:uploads}") String uploadDir
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.modelRouterService = modelRouterService;
        this.ossStorageService = ossStorageService;
        this.questionParseExecutor = questionParseExecutor;
        this.materialRoot = Paths.get(uploadDir).toAbsolutePath().normalize().resolve("materials");
    }

    /**
     * 提交练习需要在模型调用之外用短事务落库，因此单独持有一个 TransactionTemplate。
     * 单元测试不注入事务管理器时退化为直接写入。
     */
    @Autowired(required = false)
    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        this.submissionTransactions = transactionManager == null ? null : new TransactionTemplate(transactionManager);
    }

    @Override
    @Transactional
    public Map<String, Object> uploadMaterial(MultipartFile file, Map<String, String> form) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请选择资料文件");
        }
        String courseName = form.getOrDefault("courseName", "计算机网络").trim();
        String title = StringUtils.hasText(form.get("title")) ? form.get("title").trim() : file.getOriginalFilename();
        String category = form.getOrDefault("category", "exam").trim();
        String sourceType = form.getOrDefault("sourceType", "admin_upload").trim();
        String promptContext = form.getOrDefault("promptContext", "");
        String extension = getExtension(file.getOriginalFilename());
        String materialId = generateId("MAT");
        String storedName = materialId + (StringUtils.hasText(extension) ? "." + extension : "");
        Path target = materialRoot.resolve(storedName).normalize();
        if (!target.startsWith(materialRoot)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "文件名不合法");
        }
        try {
            Files.createDirectories(materialRoot);
            Files.copy(file.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "资料保存失败");
        }

        String fileHash = sha256File(target);
        String fileUrl = uploadToOssOrLocalUrl(target, materialId, extension, file.getContentType(), false);
        jdbcTemplate.update("""
                INSERT INTO resource_material
                    (material_id, course_name, title, material_type, source_type, category, file_name, file_path, file_hash, file_url, prompt_context)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                materialId,
                courseName,
                title,
                extension,
                sourceType,
                category,
                file.getOriginalFilename(),
                target.toString(),
                fileHash,
                fileUrl,
                promptContext
        );
        return getMaterial(materialId);
    }

    @Override
    @Transactional
    public Map<String, Object> uploadQuestionSet(MultipartFile[] files, Map<String, String> form) {
        if (files == null || files.length == 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请至少选择一个题集文件");
        }
        if (files.length > MAX_SET_FILES) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "每套题集最多上传 " + MAX_SET_FILES + " 个文件");
        }
        String uploadMode = defaultString(form.get("uploadMode"), "auto").trim().toLowerCase();
        int questionFileCount = parseInt(form.get("questionFileCount"), 0);
        if ("combined".equals(uploadMode) && files.length != 1) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "单文件模式必须且只能上传 1 个同时包含题目和答案的文件");
        }
        if ("separate".equals(uploadMode) && (files.length != 2 || questionFileCount != 1)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "双文件模式必须分别上传 1 个题目文件和 1 个答案文件");
        }
        String courseName = defaultString(form.get("courseName"), "\u8ba1\u7b97\u673a\u7f51\u7edc").trim();
        String title = defaultString(form.get("setName"), defaultString(form.get("title"), "未命名题集")).trim();
        String requestedCategory = defaultString(
                form.get("category"),
                defaultString(form.get("categoryPrimary"), defaultString(form.get("categorySecondary"), "综合练习"))
        ).trim();
        String category = normalizeQuestionSetCategory(requestedCategory, form.get("categorySecondary"), "");
        String setType = mapSetType(category);
        String setId = generateId("SET");
        String setNo = "QS" + LocalDate.now().toString().replace("-", "") + "-" + setId.substring(setId.length() - 6);
        String promptContext = defaultString(form.get("promptContext"), "");

        jdbcTemplate.update("""
                INSERT INTO question_set
                    (set_id, set_no, course_name, title, set_type, category_primary, category_secondary, scope,
                     difficulty, question_count, knowledge_points, summary, source_name, parse_status, parse_message)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'public', ?, 0, ?, ?, ?, 'uploaded', ?)
                """,
                setId,
                setNo,
                courseName,
                title,
                setType,
                category,
                "",
                "pending",
                toJson(List.of()),
                "管理员上传，等待模型解析",
                "管理员上传",
                "上传成功，等待模型解析"
        );

        int saved = 0;
        List<String> duplicateFileHints = new ArrayList<>();
        for (int i = 0; i < files.length; i++) {
            MultipartFile file = files[i];
            if (file == null || file.isEmpty()) {
                continue;
            }
            String extension = getExtension(file.getOriginalFilename());
            String materialId = generateId("MAT");
            String storedName = materialId + (StringUtils.hasText(extension) ? "." + extension : "");
            Path target = materialRoot.resolve(storedName).normalize();
            if (!target.startsWith(materialRoot)) {
                throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "文件名不合法");
            }
            try {
                Files.createDirectories(materialRoot);
                Files.copy(file.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "题集文件保存失败");
            }
            String fileRole = switch (uploadMode) {
                case "combined" -> "combined";
                case "separate" -> i < questionFileCount ? "question" : "answer";
                default -> inferFileRole(file.getOriginalFilename(), i);
            };
            String fileHash = sha256File(target);
            Integer duplicateFiles = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM resource_material WHERE file_hash = ?",
                    Integer.class,
                    fileHash
            );
            if (duplicateFiles != null && duplicateFiles > 0) {
                duplicateFileHints.add(file.getOriginalFilename());
            }
            String fileUrl = localMaterialUrl(materialId, false);
            jdbcTemplate.update("""
                    INSERT INTO resource_material
                        (material_id, set_id, course_name, title, material_type, source_type, category,
                         file_name, file_path, file_hash, file_url, file_role, display_order, parse_status, parse_message, prompt_context)
                    VALUES (?, ?, ?, ?, ?, 'admin_upload', ?, ?, ?, ?, ?, ?, ?, 'uploaded', ?, ?)
                    """,
                    materialId,
                    setId,
                    courseName,
                    title,
                    extension,
                    setType,
                    file.getOriginalFilename(),
                    target.toString(),
                    fileHash,
                    fileUrl,
                    fileRole,
                    i + 1,
                    "上传成功，等待题集统一解析",
                    promptContext
            );
            saved++;
        }
        if (saved == 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "没有可用的题集文件");
        }
        if (!duplicateFileHints.isEmpty()) {
            jdbcTemplate.update("""
                    UPDATE question_set
                    SET parse_message = ?
                    WHERE set_id = ?
                    """,
                    "上传成功，但检测到重复文件：" + String.join("、", duplicateFileHints) + "。仍可继续解析，题目会按内容去重。",
                    setId);
        }
        return getAdminQuestionSetDetail(setId);
    }

    @Override
    @Transactional
    public Map<String, Object> startParseQuestionSet(String setId) {
        Map<String, Object> set = getSetBase(setId);
        if ("parsing".equals(stringValue(set.get("parseStatus"))) || !parsingSetIds.add(setId)) {
            return getAdminQuestionSetDetail(setId);
        }
        if ("parsed".equals(stringValue(set.get("parseStatus")))) {
            try {
                deleteQuestionsForReparse(setId);
                jdbcTemplate.update("""
                        UPDATE question_set
                        SET question_count = 0, knowledge_points = ?, model_trace = NULL
                        WHERE set_id = ?
                        """, toJson(List.of()), setId);
            } catch (RuntimeException e) {
                parsingSetIds.remove(setId);
                throw e;
            }
        }
        updateSetParseStatus(setId, "parsing", "解析任务已提交，后台处理中");
        jdbcTemplate.update("""
                UPDATE resource_material
                SET parse_status = 'parsing', parse_message = ?
                WHERE set_id = ?
                """, "题集解析任务已提交，等待后台处理", setId);
        CompletableFuture.runAsync(() -> {
            try {
                parseQuestionSet(setId);
            } catch (Exception e) {
                markSetParseFailedIfPresent(setId, "解析失败：" + e.getMessage());
            } finally {
                parsingSetIds.remove(setId);
            }
        }, questionParseExecutor);
        return getAdminQuestionSetDetail(setId);
    }

    @Override
    public Map<String, Object> parseQuestionSet(String setId) {
        Map<String, Object> set = getSetBase(setId);
        List<Map<String, Object>> materials = listMaterialsBySet(setId);
        if (materials.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "题集下没有文件，无法解析");
        }
        repairLegacyMaterialRoles(materials);
        String courseName = stringValue(set.get("courseName"));
        String title = stringValue(set.get("title"));
        updateSetParseStatus(setId, "parsing", "模型正在解析题集、拆分题目并匹配知识点");
        jdbcTemplate.update("""
                UPDATE resource_material
                SET parse_status = 'parsing', parse_message = ?
                WHERE set_id = ?
                """, "随题集统一解析中", setId);

        StringBuilder rawTextBuilder = new StringBuilder();
        StringBuilder promptBuilder = new StringBuilder();
        List<Map<String, Object>> pdfMaterials = new ArrayList<>();
        List<Map<String, Object>> visionMaterials = new ArrayList<>();
        for (Map<String, Object> material : materials) {
            if (isPdfMaterial(material)) {
                String rawText = extractTextPlaceholder(material);
                pdfMaterials.add(material);
                visionMaterials.add(material);
                rawTextBuilder
                        .append("\n\n[FILE ")
                        .append(material.get("displayOrder"))
                        .append(" | role=")
                        .append(material.get("fileRole"))
                        .append(" | name=")
                        .append(material.get("fileName"))
                        .append("]\n")
                        .append(rawText);
                jdbcTemplate.update("""
                        UPDATE resource_material
                        SET raw_text = ?
                        WHERE material_id = ?
                        """, rawText, material.get("materialId"));
                continue;
            }
            String rawText = extractTextPlaceholder(material);
            rawTextBuilder
                    .append("\n\n[FILE ")
                    .append(material.get("displayOrder"))
                    .append(" | role=")
                    .append(material.get("fileRole"))
                    .append(" | name=")
                    .append(material.get("fileName"))
                    .append("]\n")
                    .append(rawText);
            String prompt = getMaterialPromptContext(stringValue(material.get("materialId")));
            if (StringUtils.hasText(prompt)) {
                promptBuilder.append('\n').append(prompt);
            }
            jdbcTemplate.update("""
                    UPDATE resource_material
                    SET raw_text = ?
                    WHERE material_id = ?
                    """, rawText, material.get("materialId"));
        }

        String promptContext = """
                管理员上传的是一套题集，可能包含题目文件、答案文件和解析文件。
                请把多个文件视为同一套题集，按题号或题干把原题、答案、解析合并到同一题。
                题目知识点必须优先匹配数据库给出的知识点目录，matchedKnowledgePoints 中返回 pointId/name/chapterNo/chapterTitle/confidence。
                分类字段请结合题集标题与内容判断，不要凭空增加不存在的课程。
                """;
        if (StringUtils.hasText(promptBuilder.toString())) {
            promptContext = promptContext + "\n管理员补充要求：\n" + promptBuilder;
        }

        List<Map<String, Object>> knowledgeCatalog = loadKnowledgeCatalog(courseName);
        Map<String, Object> modelResult;
        try {
            if (!visionMaterials.isEmpty()) {
                jdbcTemplate.update("""
                        UPDATE question_set
                        SET parse_message = ?
                        WHERE set_id = ?
                        """, "PDF 文件直接使用视觉模型逐页解析", setId);
                modelResult = parsePdfMaterialsWithVision(
                        setId, courseName, title, visionMaterials, promptContext, knowledgeCatalog
                );
            } else {
                modelResult = parseMaterialPossiblyChunked(
                        courseName,
                        title,
                        rawTextBuilder.toString(),
                        promptContext,
                        knowledgeCatalog
                );
            }
        } catch (BusinessException e) {
            updateSetParseStatus(setId, "failed", e.getMessage());
            jdbcTemplate.update("""
                    UPDATE resource_material
                    SET parse_status = 'failed', parse_message = ?
                    WHERE set_id = ?
                    """, e.getMessage(), setId);
            throw e;
        }

        List<Map<String, Object>> questions = castList(modelResult.get("questions"));
        if (questions.isEmpty() && !pdfMaterials.isEmpty() && !"material_parse_vision".equals(stringValue(modelResult.get("mode")))) {
            jdbcTemplate.update("""
                    UPDATE question_set
                    SET parse_message = ?
                    WHERE set_id = ?
                    """, "文本解析未识别到题目，正在自动切换视觉模型重新解析 PDF", setId);
            try {
                modelResult = parsePdfMaterialsWithVision(setId, courseName, title, pdfMaterials, promptContext, knowledgeCatalog);
                questions = castList(modelResult.get("questions"));
            } catch (BusinessException e) {
                updateSetParseStatus(setId, "failed", e.getMessage());
                jdbcTemplate.update("""
                        UPDATE resource_material
                        SET parse_status = 'failed', parse_message = ?
                        WHERE set_id = ?
                        """, e.getMessage(), setId);
                throw e;
            }
        }
        if (questions.isEmpty()) {
            String message = "解析失败：未识别到可入库题目。可能原因：文件文本提取结果为空、扫描或图片质量低、视觉模型未返回题目、或题目/答案排版无法匹配。";
            updateSetParseStatus(setId, "failed", message);
            jdbcTemplate.update("""
                    UPDATE resource_material
                    SET parse_status = 'failed', parse_message = ?
                    WHERE set_id = ?
                    """, message, setId);
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), message);
        }
        List<String> modelSetPoints = castObjectList(modelResult.get("knowledgePoints")).stream()
                .map(this::stringValue)
                .filter(StringUtils::hasText)
                .toList();
        ensureQuestionSetStillExists(setId);
        jdbcTemplate.update("DELETE FROM question_item WHERE set_id = ?", setId);
        String firstMaterialId = stringValue(materials.get(0).get("materialId"));
        for (int i = 0; i < questions.size(); i++) {
            insertQuestionFromModel(setId, firstMaterialId, null, courseName, "public", questions.get(i), i + 1);
        }
        jdbcTemplate.update("""
                UPDATE question_set
                SET set_type = ?, difficulty = ?, question_count = ?, knowledge_points = ?,
                    summary = ?, model_trace = ?, parse_status = 'parsed', parse_message = ?,
                    parse_completed_time = CURRENT_TIMESTAMP
                WHERE set_id = ?
                """,
                mapSetType(normalizeQuestionSetCategory(
                        set.get("categoryPrimary"), set.get("categorySecondary"), set.get("setType")
                )),
                defaultString(modelResult.get("difficulty"), "auto"),
                questions.size(),
                toJson(modelSetPoints.isEmpty() ? collectKnowledgePoints(questions) : modelSetPoints),
                defaultString(modelResult.get("summary"), "模型解析生成的公共题集"),
                toJson(modelResult),
                "解析完成，已生成 " + questions.size() + " 道题",
                setId
        );
        jdbcTemplate.update("""
                UPDATE resource_material
                SET parse_status = 'parsed', parse_message = ?, model_output = ?
                WHERE set_id = ?
                """, "题集解析完成", toJson(modelResult), setId);
        return getAdminQuestionSetDetail(setId);
    }

    @Override
    public List<Map<String, Object>> listUploadProgress(String courseName, String keyword) {
        List<Object> params = new ArrayList<>();
        StringBuilder sql = new StringBuilder("""
                SELECT set_id setId, set_no setNo, course_name courseName,
                       COALESCE(NULLIF((SELECT rm.title FROM resource_material rm
                                       WHERE rm.set_id = question_set.set_id
                                       ORDER BY rm.display_order ASC, rm.create_time ASC LIMIT 1), ''), title) title,
                       set_type setType, category_primary categoryPrimary, category_secondary categorySecondary,
                       scope,
                       parse_status parseStatus, parse_message parseMessage, question_count questionCount,
                       parse_completed_time parseCompletedTime, create_time createTime, update_time updateTime
                 FROM question_set
                 WHERE scope = 'public'
                   AND user_id IS NULL
                   AND set_type <> 'generated'
                 """);
        if (StringUtils.hasText(courseName)) {
            sql.append(" AND course_name = ?");
            params.add(courseName.trim());
        }
        if (StringUtils.hasText(keyword)) {
            sql.append(" AND (title LIKE ? OR set_no LIKE ? OR parse_message LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            params.add(like);
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY update_time DESC LIMIT 50");
        return jdbcTemplate.queryForList(sql.toString(), params.toArray()).stream()
                .map(this::normalizeSetCategoryFields)
                .toList();
    }

    @Override
    public Map<String, Object> getAdminQuestionSetDetail(String setId) {
        Map<String, Object> detail = getQuestionSetDetail(setId, null);
        detail.put("files", listMaterialsBySet(setId));
        return detail;
    }

    private Map<String, Object> parsePdfMaterialsWithVision(
            String setId,
            String courseName,
            String title,
            List<Map<String, Object>> materials,
            String promptContext,
            List<Map<String, Object>> knowledgeCatalog
    ) {
        List<Map<String, Object>> parsedResults = new ArrayList<>();
        boolean hasAnswerMaterial = materials.stream()
                .anyMatch(item -> "answer".equalsIgnoreCase(stringValue(item.get("fileRole"))));
        for (Map<String, Object> material : materials) {
            Path path = Paths.get(stringValue(material.get("filePath")));
            String fileName = stringValue(material.get("fileName"));
            updateSetParseStatus(setId, "parsing", "正在渲染 PDF 页面：" + fileName);
            jdbcTemplate.update("""
                    UPDATE resource_material
                    SET parse_status = 'parsing', parse_message = ?
                    WHERE material_id = ?
                    """, "正在渲染 PDF 页面，准备提交视觉模型", material.get("materialId"));
            long renderStart = System.currentTimeMillis();
            List<String> pageImages = renderPdfPagesAsDataUrls(path, Math.max(1, maxVisionPages));
            long renderMs = System.currentTimeMillis() - renderStart;
            log.info("Question set {} rendered PDF file={} pages={} dpi={} elapsedMs={}",
                    setId, fileName, pageImages.size(), Math.max(72, visionRenderDpi), renderMs);
            if (pageImages.isEmpty()) {
                continue;
            }
            updateSetParseStatus(setId, "parsing", "PDF 已渲染 " + pageImages.size() + " 页，开始视觉解析：" + fileName);
            boolean answerMaterial = "answer".equalsIgnoreCase(stringValue(material.get("fileRole")));
            int batchSize = answerMaterial ? 1 : Math.max(1, visionPageBatchSize);
            int batchStep = batchSize > 1 ? batchSize - 1 : 1;
            List<Integer> batchStarts = new ArrayList<>();
            for (int batchStart = 0; batchStart < pageImages.size(); batchStart += batchStep) {
                batchStarts.add(batchStart);
                if (batchStart + batchSize >= pageImages.size()) {
                    break;
                }
            }
            for (int batchIndex = 0; batchIndex < batchStarts.size(); batchIndex++) {
                int start = batchStarts.get(batchIndex);
                int end = Math.min(pageImages.size(), start + batchSize);
                List<String> batch = pageImages.subList(start, end);
                int batchNo = batchIndex + 1;
                int batchCount = batchStarts.size();
                String progressMessage = "视觉模型解析中：" + fileName + " 第 " + (start + 1) + "-" + end
                        + " 页（" + batchNo + "/" + batchCount + "）";
                updateSetParseStatus(setId, "parsing", progressMessage);
                jdbcTemplate.update("""
                        UPDATE resource_material
                        SET parse_status = 'parsing', parse_message = ?
                        WHERE material_id = ?
                        """, progressMessage, material.get("materialId"));
                String batchPrompt = promptContext + """

                        视觉解析上下文：
                        - 当前文件：%s
                        - 文件角色：%s
                        - 当前页范围：第 %d-%d 页。
                        - 请只做 OCR 式忠实抽取，禁止解题、推导、批改、纠错或补全。
                        - 必须保留页面印刷的原题号 questionNo、所属大题 sectionTitle 和 PDF 绝对页码 sourcePage，禁止重新编号。
                        """.formatted(
                        stringValue(material.get("fileName")),
                        stringValue(material.get("fileRole")),
                        start + 1,
                        end
                );
                if ("combined".equalsIgnoreCase(stringValue(material.get("fileRole")))) {
                    batchPrompt += "\n当前文件是题目与答案合并文件：逐题同时抽取 questionNo、sectionTitle、stem、type、options、文件中明确给出的 answer、analysis 和 imageRegions，并把同一题的字段放在同一个 question 对象中。原答案标记 answerSource=extracted；禁止修改原答案。";
                } else if (answerMaterial) {
                    batchPrompt += "\n当前文件是答案/解析文件：只逐字抽取原题号 questionNo、原答案 answer 和原解析 analysis，answerSource 必须为 extracted；禁止验证、修改、推导或补全答案。没有完整题干时 stem 必须留空，后端会按 questionNo 与题目文件合并。";
                } else if ("question".equalsIgnoreCase(stringValue(material.get("fileRole")))) {
                    batchPrompt += hasAnswerMaterial
                            ? "\n当前文件是题目文件，且本题集另有答案文件：只忠实抽取原题号 questionNo、所属大题 sectionTitle、题干 stem、题型 type、选项 options 和图片区域 imageRegions。answer、analysis 必须留空且 answerSource=missing，禁止推导答案，避免占用输出导致漏题。"
                            : "\n当前文件是题目文件：先忠实抽取原题号 questionNo、题干 stem、题型 type 和选项 options。若页面存在原答案则原样抽取并标记 answerSource=extracted；仅在页面确实没有答案且没有单独答案文件时才允许推导，并标记 answerSource=inferred；无法可靠推导则留空并标记 missing。";
                } else {
                    batchPrompt += "\n当前文件角色未明确：只抽取页面实际存在的字段；页面没有答案就将 answer、analysis 留空，绝不推导。";
                }
                long modelStart = System.currentTimeMillis();
                List<Map<String, Object>> batchResults = parseVisionBatchWithAdaptiveRetry(
                        courseName,
                        title + " - " + material.get("fileName") + " P" + (start + 1) + "-" + end,
                        batch,
                        batchPrompt,
                        knowledgeCatalog,
                        setId,
                        fileName,
                        start + 1,
                        end
                );
                annotateVisionQuestionOrder(
                        batchResults,
                        stringValue(material.get("materialId")),
                        start + 1,
                        parsedResults.size()
                );
                long modelMs = System.currentTimeMillis() - modelStart;
                parsedResults.addAll(batchResults);
                int parsedQuestions = parsedResults.stream()
                        .mapToInt(item -> castList(item.get("questions")).size())
                        .sum();
                int batchQuestions = batchResults.stream()
                        .mapToInt(item -> castList(item.get("questions")).size())
                        .sum();
                log.info("Question set {} vision batch parsed file={} pages={}-{} batch={}/{} elapsedMs={} questionsInBatch={} totalQuestions={}",
                        setId, fileName, start + 1, end, batchNo, batchCount, modelMs,
                        batchQuestions, parsedQuestions);
                updateSetParseStatus(setId, "parsing", progressMessage + "，当前累计识别 " + parsedQuestions + " 道题");
            }
            jdbcTemplate.update("""
                    UPDATE resource_material
                    SET raw_text = ?, parse_message = ?
                    WHERE material_id = ?
                    """,
                    "PDF 已按视觉模型解析，渲染页数：" + pageImages.size(),
                    "视觉模型解析完成",
                    material.get("materialId"));
        }
        Map<String, Object> merged = mergeParsedResults(title, "qwen-vl-pdf", parsedResults);
        extractQuestionImages(setId, materials, castList(merged.get("questions")));
        return merged;
    }

    private List<Map<String, Object>> parseVisionBatchWithAdaptiveRetry(
            String courseName,
            String title,
            List<String> batch,
            String batchPrompt,
            List<Map<String, Object>> knowledgeCatalog,
            String setId,
            String fileName,
            int pageStart,
            int pageEnd
    ) {
        try {
            return List.of(modelRouterService.parseMaterialImages(
                    courseName,
                    title,
                    batch,
                    batchPrompt,
                    knowledgeCatalog
            ));
        } catch (BusinessException e) {
            if (!isVisionTransportError(e) || batch.size() <= 1) {
                throw e;
            }
            int split = batch.size() / 2;
            int leftEndPage = pageStart + split - 1;
            log.warn("Question set {} vision batch failed, splitting file={} pages={}-{} reason={}",
                    setId, fileName, pageStart, pageEnd, e.getMessage());
            List<Map<String, Object>> results = new ArrayList<>();
            results.addAll(parseVisionBatchWithAdaptiveRetry(
                    courseName,
                    title + " split " + pageStart + "-" + leftEndPage,
                    batch.subList(0, split),
                    batchPrompt + "\n本次已自动缩小批次；请只解析当前收到的图片。",
                    knowledgeCatalog,
                    setId,
                    fileName,
                    pageStart,
                    leftEndPage
            ));
            results.addAll(parseVisionBatchWithAdaptiveRetry(
                    courseName,
                    title + " split " + (leftEndPage + 1) + "-" + pageEnd,
                    batch.subList(split, batch.size()),
                    batchPrompt + "\n本次已自动缩小批次；请只解析当前收到的图片。",
                    knowledgeCatalog,
                    setId,
                    fileName,
                    leftEndPage + 1,
                    pageEnd
            ));
            return results;
        }
    }

    private List<String> renderPdfPagesAsDataUrls(Path path, int maxPages) {
        List<String> images = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(path.toFile())) {
            PDFRenderer renderer = new PDFRenderer(document);
            int pages = Math.min(document.getNumberOfPages(), maxPages);
            for (int i = 0; i < pages; i++) {
                BufferedImage image = renderer.renderImageWithDPI(i, Math.max(72, visionRenderDpi), ImageType.RGB);
                try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    writeJpeg(image, output);
                    String base64 = Base64.getEncoder().encodeToString(output.toByteArray());
                    images.add("data:image/jpeg;base64," + base64);
                }
            }
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "PDF 页面渲染失败：" + e.getMessage());
        }
        return images;
    }

    private void writeJpeg(BufferedImage image, ByteArrayOutputStream output) throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) {
            ImageIO.write(image, "jpg", output);
            return;
        }
        ImageWriter writer = writers.next();
        try (ImageOutputStream imageOutput = ImageIO.createImageOutputStream(output)) {
            writer.setOutput(imageOutput);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(VISION_JPEG_QUALITY);
            }
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
    }

    private boolean isVisionTransportError(Exception error) {
        String message = error == null ? "" : stringValue(error.getMessage()).toLowerCase();
        return message.contains("unexpected end of file")
                || message.contains("i/o error")
                || message.contains("connection reset")
                || message.contains("premature eof")
                || message.contains("read timed out")
                || message.contains("sockettimeout")
                || message.contains("timeout")
                || message.contains("broken pipe");
    }

    private Map<String, Object> mergeParsedResults(String title, String provider, List<Map<String, Object>> results) {
        Map<String, Map<String, Object>> mergedByKey = new LinkedHashMap<>();
        List<String> mergedKnowledgePoints = new ArrayList<>();
        String setTitle = title;
        String setType = "paper";
        String difficulty = "综合";
        String summary = "";
        for (Map<String, Object> result : results) {
            if (StringUtils.hasText(stringValue(result.get("setTitle")))) {
                setTitle = stringValue(result.get("setTitle"));
            }
            if (StringUtils.hasText(stringValue(result.get("setType")))) {
                setType = stringValue(result.get("setType"));
            }
            if (StringUtils.hasText(stringValue(result.get("difficulty")))) {
                difficulty = stringValue(result.get("difficulty"));
            }
            if (StringUtils.hasText(stringValue(result.get("summary")))) {
                summary = stringValue(result.get("summary"));
            }
            for (Object point : castObjectList(result.get("knowledgePoints"))) {
                String pointName = stringValue(point);
                if (StringUtils.hasText(pointName) && !mergedKnowledgePoints.contains(pointName)) {
                    mergedKnowledgePoints.add(pointName);
                }
            }
            for (Map<String, Object> question : castList(result.get("questions"))) {
                String key = questionMergeKey(question);
                if (!StringUtils.hasText(key)) {
                    continue;
                }
                Map<String, Object> existing = mergedByKey.get(key);
                if (existing == null) {
                    existing = findCompatibleQuestionForMerge(mergedByKey, question);
                }
                if (existing == null) {
                    mergedByKey.put(key, new LinkedHashMap<>(question));
                } else {
                    mergeQuestionFields(existing, question);
                }
            }
        }
        List<Map<String, Object>> mergedQuestions = mergedByKey.values().stream()
                .filter(this::hasUsableQuestionStem)
                .toList();
        Map<String, Object> merged = new LinkedHashMap<>();
        merged.put("provider", provider);
        merged.put("mode", "material_parse_vision");
        merged.put("setTitle", setTitle);
        merged.put("setType", setType);
        merged.put("difficulty", difficulty);
        merged.put("summary", StringUtils.hasText(summary) ? summary + "（视觉模型解析）" : "PDF 由视觉模型逐页解析。");
        merged.put("knowledgePoints", mergedKnowledgePoints.isEmpty() ? collectKnowledgePoints(mergedQuestions) : mergedKnowledgePoints);
        merged.put("questions", mergedQuestions);
        merged.put("chunks", results);
        return merged;
    }

    private String questionMergeKey(Map<String, Object> question) {
        String questionNo = stringValue(question.get("questionNo")).trim();
        if (StringUtils.hasText(questionNo)) {
            String section = canonicalSectionKey(
                    stringValue(question.get("sectionTitle")),
                    stringValue(question.get("type"))
            );
            String type = normalizeQuestionText(stringValue(question.get("type")));
            String page = stringValue(question.get("sourcePage")).replaceAll("\\D+", "");
            String normalizedNo = questionNo.replaceAll("\\s+", "").toLowerCase();
            if (StringUtils.hasText(section)) {
                return "no:" + section + "|" + type + "|" + normalizedNo;
            }
            if (hasUsableQuestionStem(question) && StringUtils.hasText(page)) {
                return "no:" + type + "|" + normalizedNo + "|page:" + page;
            }
            return "no:" + type + "|" + normalizedNo;
        }
        String stemKey = questionDedupeKey(question);
        return StringUtils.hasText(stemKey) ? "stem:" + stemKey : "";
    }

    private Map<String, Object> findCompatibleQuestionForMerge(
            Map<String, Map<String, Object>> mergedByKey,
            Map<String, Object> incoming
    ) {
        String incomingNo = stringValue(incoming.get("questionNo")).replaceAll("\\s+", "").toLowerCase();
        String incomingType = normalizeQuestionText(stringValue(incoming.get("type")));
        String incomingSection = canonicalSectionKey(
                stringValue(incoming.get("sectionTitle")),
                stringValue(incoming.get("type"))
        );
        if (!StringUtils.hasText(incomingNo)) {
            return null;
        }
        List<Map<String, Object>> candidates = mergedByKey.values().stream()
                .filter(candidate -> incomingNo.equals(stringValue(candidate.get("questionNo")).replaceAll("\\s+", "").toLowerCase()))
                .filter(candidate -> {
                    String section = canonicalSectionKey(
                            stringValue(candidate.get("sectionTitle")),
                            stringValue(candidate.get("type"))
                    );
                    boolean sameSection = StringUtils.hasText(incomingSection) && incomingSection.equals(section);
                    boolean sameType = incomingType.equals(normalizeQuestionText(stringValue(candidate.get("type"))));
                    return (sameSection || sameType)
                            && (!StringUtils.hasText(incomingSection) || !StringUtils.hasText(section) || sameSection);
                })
                .filter(candidate -> !hasUsableQuestionStem(incoming) || !hasUsableQuestionStem(candidate))
                .toList();
        return candidates.size() == 1 ? candidates.get(0) : null;
    }

    private String canonicalSectionKey(String sectionTitle, String questionType) {
        String section = normalizeQuestionText(sectionTitle);
        if (section.contains("选择")) {
            return "choice";
        }
        if (section.contains("判断")) {
            return "judge";
        }
        if (section.contains("填空")) {
            return "fill";
        }
        if (section.contains("简答")) {
            return "short-answer";
        }
        if (section.contains("问答") || section.contains("综合题") || section.contains("计算题")) {
            return "long-answer";
        }
        if (StringUtils.hasText(section)) {
            return section.replaceAll("共\\d+分|每小题\\d+分|\\d+题", "");
        }
        String type = normalizeQuestionText(questionType);
        return switch (type) {
            case "single", "multiple" -> "choice";
            case "judge" -> "judge";
            case "fill" -> "fill";
            default -> "";
        };
    }

    private void annotateVisionQuestionOrder(
            List<Map<String, Object>> results,
            String materialId,
            int fallbackPage,
            int batchOrder
    ) {
        int sequence = 0;
        for (Map<String, Object> result : results) {
            for (Map<String, Object> question : castList(result.get("questions"))) {
                if (!StringUtils.hasText(stringValue(question.get("sourcePage")))) {
                    question.put("sourcePage", fallbackPage);
                }
                question.put("sourceMaterialId", materialId);
                question.put("sourceOrder", batchOrder * 1000 + sequence++);
            }
        }
    }

    private void extractQuestionImages(
            String setId,
            List<Map<String, Object>> materials,
            List<Map<String, Object>> questions
    ) {
        cleanupStoredQuestionImages(materials);
        if (questions.isEmpty()) {
            return;
        }
        Map<String, Map<String, Object>> materialsById = new LinkedHashMap<>();
        for (Map<String, Object> material : materials) {
            materialsById.put(stringValue(material.get("materialId")), material);
        }
        Map<String, BufferedImage> renderedPages = new LinkedHashMap<>();
        Path imageRoot = materialRoot.resolve("question-images").normalize();
        if (!imageRoot.startsWith(materialRoot)) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "题目图片目录不合法");
        }
        try {
            Files.createDirectories(imageRoot);
        } catch (IOException e) {
            log.warn("Question set {} could not create question image directory: {}", setId, e.getMessage());
            return;
        }

        int extracted = 0;
        for (Map<String, Object> question : questions) {
            List<Map<String, Object>> regions = castList(question.get("imageRegions"));
            if (regions.isEmpty()) {
                question.put("imageUrls", List.of());
                continue;
            }
            String materialId = stringValue(question.get("sourceMaterialId"));
            Map<String, Object> material = materialsById.get(materialId);
            if (material == null || "answer".equalsIgnoreCase(stringValue(material.get("fileRole")))) {
                question.put("imageUrls", List.of());
                continue;
            }
            Path pdfPath = Paths.get(stringValue(material.get("filePath")));
            if (!Files.isRegularFile(pdfPath)) {
                question.put("imageUrls", List.of());
                continue;
            }

            List<String> imageUrls = new ArrayList<>();
            List<Map<String, Object>> imageRecords = new ArrayList<>();
            int regionLimit = Math.min(MAX_IMAGES_PER_QUESTION, regions.size());
            for (int i = 0; i < regionLimit; i++) {
                Map<String, Object> region = regions.get(i);
                int pageNo = parseInt(region.get("sourcePage"), parseInt(question.get("sourcePage"), 0));
                if (pageNo <= 0) {
                    continue;
                }
                try {
                    String pageKey = materialId + ":" + pageNo;
                    BufferedImage page = renderedPages.get(pageKey);
                    if (page == null) {
                        page = renderPdfPage(pdfPath, pageNo, Math.max(144, imageCropDpi));
                        renderedPages.put(pageKey, page);
                    }
                    ImageRegionBox box = normalizeImageRegion(region, page.getWidth(), page.getHeight());
                    if (box == null) {
                        continue;
                    }
                    BufferedImage crop = page.getSubimage(box.x(), box.y(), box.width(), box.height());
                    String imageId = generateId("IMG");
                    Path target = imageRoot.resolve(imageId + ".png").normalize();
                    if (!target.startsWith(imageRoot) || !ImageIO.write(crop, "png", target.toFile())) {
                        continue;
                    }
                    String imageUrl;
                    if (ossStorageService.enabled()) {
                        String objectKey = "question-platform/images/"
                                + LocalDate.now().toString().replace("-", "")
                                + "/" + imageId + ".png";
                        try {
                            imageUrl = ossStorageService.upload(target, objectKey, "image/png");
                        } catch (Exception uploadError) {
                            log.warn("Question image {} OSS upload failed, using local URL: {}", imageId, uploadError.getMessage());
                            imageUrl = "/question-platform/question-images/" + imageId;
                        }
                    } else {
                        imageUrl = "/question-platform/question-images/" + imageId;
                    }
                    imageUrls.add(imageUrl);
                    imageRecords.add(new LinkedHashMap<>(Map.of(
                            "imageId", imageId,
                            "materialId", materialId,
                            "imageUrl", imageUrl,
                            "caption", defaultString(region.get("caption"), "题目配图"),
                            "ocrText", defaultString(region.get("ocrText"), "")
                    )));
                    extracted++;
                } catch (Exception e) {
                    log.warn("Question set {} image crop skipped material={} page={} questionNo={} reason={}",
                            setId, materialId, pageNo, question.get("questionNo"), e.getMessage());
                }
            }
            question.put("imageUrls", imageUrls);
            question.put("imageRecords", imageRecords);
        }
        log.info("Question set {} extracted {} question images", setId, extracted);
    }

    private BufferedImage renderPdfPage(Path path, int pageNo, int dpi) throws IOException {
        try (PDDocument document = Loader.loadPDF(path.toFile())) {
            if (pageNo < 1 || pageNo > document.getNumberOfPages()) {
                throw new IOException("PDF 页码越界：" + pageNo);
            }
            return new PDFRenderer(document).renderImageWithDPI(pageNo - 1, dpi, ImageType.RGB);
        }
    }

    private ImageRegionBox normalizeImageRegion(Map<String, Object> region, int pageWidth, int pageHeight) {
        double x;
        double y;
        double width;
        double height;
        List<Object> bbox = castObjectList(region.get("bbox"));
        if (bbox.size() >= 4) {
            double x1 = parseDouble(bbox.get(0), -1);
            double y1 = parseDouble(bbox.get(1), -1);
            double x2 = parseDouble(bbox.get(2), -1);
            double y2 = parseDouble(bbox.get(3), -1);
            double scale = imageCoordinateScale(Math.max(Math.max(x1, y1), Math.max(x2, y2)));
            x = x1 / scale;
            y = y1 / scale;
            width = (x2 - x1) / scale;
            height = (y2 - y1) / scale;
        } else {
            x = parseDouble(region.get("x"), -1);
            y = parseDouble(region.get("y"), -1);
            width = parseDouble(region.get("width"), -1);
            height = parseDouble(region.get("height"), -1);
            double scale = imageCoordinateScale(Math.max(Math.max(x, y), Math.max(width, height)));
            x /= scale;
            y /= scale;
            width /= scale;
            height /= scale;
        }
        if (x < 0 || y < 0 || width <= 0 || height <= 0 || width > 1.05 || height > 1.05) {
            return null;
        }
        double paddedX1 = Math.max(0, x - IMAGE_CROP_PADDING_RATIO);
        double paddedY1 = Math.max(0, y - IMAGE_CROP_PADDING_RATIO);
        double paddedX2 = Math.min(1, x + width + IMAGE_CROP_PADDING_RATIO);
        double paddedY2 = Math.min(1, y + height + IMAGE_CROP_PADDING_RATIO);
        int left = Math.max(0, (int) Math.floor(paddedX1 * pageWidth));
        int top = Math.max(0, (int) Math.floor(paddedY1 * pageHeight));
        int right = Math.min(pageWidth, (int) Math.ceil(paddedX2 * pageWidth));
        int bottom = Math.min(pageHeight, (int) Math.ceil(paddedY2 * pageHeight));
        int cropWidth = right - left;
        int cropHeight = bottom - top;
        if (cropWidth < 48 || cropHeight < 48
                || cropWidth < pageWidth * 0.02 || cropHeight < pageHeight * 0.02) {
            return null;
        }
        return new ImageRegionBox(left, top, cropWidth, cropHeight);
    }

    private double imageCoordinateScale(double maxCoordinate) {
        if (maxCoordinate <= 1.05) {
            return 1;
        }
        if (maxCoordinate <= 100.5) {
            return 100;
        }
        return 1000;
    }

    private void cleanupStoredQuestionImages(List<Map<String, Object>> materials) {
        Path imageRoot = materialRoot.resolve("question-images").normalize();
        for (Map<String, Object> material : materials) {
            String materialId = stringValue(material.get("materialId"));
            if (!StringUtils.hasText(materialId)) {
                continue;
            }
            List<String> imageIds = jdbcTemplate.queryForList(
                    "SELECT image_id FROM question_image WHERE material_id = ?",
                    String.class,
                    materialId
            );
            for (String imageId : imageIds) {
                try {
                    Path imagePath = imageRoot.resolve(imageId + ".png").normalize();
                    if (imagePath.startsWith(imageRoot)) {
                        Files.deleteIfExists(imagePath);
                    }
                } catch (IOException e) {
                    log.warn("Could not delete local question image {}: {}", imageId, e.getMessage());
                }
            }
            jdbcTemplate.update("DELETE FROM question_image WHERE material_id = ?", materialId);
        }
    }

    private record ImageRegionBox(int x, int y, int width, int height) {
    }

    private boolean hasUsableQuestionStem(Map<String, Object> question) {
        return StringUtils.hasText(stringValue(question.get("stem")));
    }

    private void mergeQuestionFields(Map<String, Object> target, Map<String, Object> source) {
        String targetAnswerSource = stringValue(target.get("answerSource"));
        String sourceAnswerSource = stringValue(source.get("answerSource"));
        if ("extracted".equalsIgnoreCase(sourceAnswerSource)
                && !"extracted".equalsIgnoreCase(targetAnswerSource)
                && StringUtils.hasText(stringValue(source.get("answer")))) {
            target.put("answer", source.get("answer"));
            target.put("analysis", source.get("analysis"));
            target.put("answerSource", "extracted");
        }
        mergeTextFragments(target, source, "stem");
        if ("extracted".equalsIgnoreCase(sourceAnswerSource)
                && "extracted".equalsIgnoreCase(stringValue(target.get("answerSource")))) {
            mergeTextFragments(target, source, "analysis");
        } else if (!StringUtils.hasText(stringValue(target.get("analysis")))
                && StringUtils.hasText(stringValue(source.get("analysis")))) {
            target.put("analysis", source.get("analysis"));
        }
        for (String field : List.of("questionNo", "sectionTitle", "sourcePage", "sourceOrder", "sourceMaterialId", "type", "chapterTitle", "difficulty", "answer", "answerSource", "unmatchedKnowledgePointReason")) {
            if (!StringUtils.hasText(stringValue(target.get(field))) && StringUtils.hasText(stringValue(source.get(field)))) {
                target.put(field, source.get(field));
            }
        }
        if (castObjectList(target.get("options")).isEmpty() && !castObjectList(source.get("options")).isEmpty()) {
            target.put("options", source.get("options"));
        }
        mergeListField(target, source, "knowledgePoints");
        mergeListField(target, source, "matchedKnowledgePoints");
        mergeListField(target, source, "imageRefs");
        mergeListField(target, source, "imageUrls");
        mergeListField(target, source, "imageRegions");
    }

    private void mergeTextFragments(Map<String, Object> target, Map<String, Object> source, String field) {
        String current = stringValue(target.get(field)).trim();
        String incoming = stringValue(source.get(field)).trim();
        if (!StringUtils.hasText(incoming)) {
            return;
        }
        if (!StringUtils.hasText(current)) {
            target.put(field, incoming);
            return;
        }
        String currentKey = normalizeQuestionText(current);
        String incomingKey = normalizeQuestionText(incoming);
        if (currentKey.contains(incomingKey)) {
            return;
        }
        if (incomingKey.contains(currentKey)) {
            target.put(field, incoming);
            return;
        }
        target.put(field, current + "\n" + incoming);
    }

    private void mergeListField(Map<String, Object> target, Map<String, Object> source, String field) {
        List<Object> merged = new ArrayList<>(castObjectList(target.get(field)));
        for (Object item : castObjectList(source.get(field))) {
            if (!merged.contains(item)) {
                merged.add(item);
            }
        }
        if (!merged.isEmpty()) {
            target.put(field, merged);
        }
    }

    private boolean isPdfMaterial(Map<String, Object> material) {
        String type = stringValue(material.get("materialType")).toLowerCase();
        String fileName = stringValue(material.get("fileName")).toLowerCase();
        return "pdf".equals(type) || fileName.endsWith(".pdf");
    }

    private String pdfVisionOnlyRawText(Map<String, Object> material) {
        return "PDF 文件已跳过本地文本抽取，将直接渲染页面并交给视觉模型解析。文件：" + material.get("fileName");
    }

    private boolean shouldUseVisionForPdf(String text) {
        return !hasUsablePdfText(text);
    }

    private boolean hasUsablePdfText(String text) {
        if (!StringUtils.hasText(text)) {
            return false;
        }
        if (text.contains("PDF 未抽取到可用文本")
                || text.contains("需要 OCR")
                || text.contains("视觉模型解析")
                || text.contains("资料文件不存在")) {
            return false;
        }
        String cleaned = text.replaceAll("\\s+", "");
        int cjk = 0;
        int lettersOrDigits = 0;
        for (int i = 0; i < cleaned.length(); i++) {
            char c = cleaned.charAt(i);
            if (Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN) {
                cjk++;
            }
            if (Character.isLetterOrDigit(c)) {
                lettersOrDigits++;
            }
        }
        return cleaned.length() >= 300 && (cjk >= 80 || lettersOrDigits >= 500);
    }

    private Map<String, Object> parseMaterialPossiblyChunked(
            String courseName,
            String title,
            String text,
            String promptContext,
            List<Map<String, Object>> knowledgeCatalog
    ) {
        if (!StringUtils.hasText(text) || text.length() <= 45_000) {
            return modelRouterService.parseMaterial(courseName, title, text, promptContext, knowledgeCatalog);
        }

        List<String> chunks = splitTextForModel(text, 16_000, 800);
        List<Map<String, Object>> mergedQuestions = new ArrayList<>();
        List<String> mergedKnowledgePoints = new ArrayList<>();
        List<String> questionKeys = new ArrayList<>();
        List<Map<String, Object>> chunkTraces = new ArrayList<>();
        String setTitle = title;
        String setType = "";
        String difficulty = "";
        String summary = "";

        for (int i = 0; i < chunks.size(); i++) {
            String chunkPrompt = promptContext + """

                    分片解析要求：
                    - 当前是第 %d/%d 个片段。
                    - 只解析当前片段中真实出现的题目。
                    - 必须尽量抽取当前片段内所有题目，不要只返回前 10 题。
                    - 如果片段开头或结尾出现半道题，只在能看清题干时返回；重复题目后端会去重。
                    """.formatted(i + 1, chunks.size());
            Map<String, Object> chunkResult = modelRouterService.parseMaterial(
                    courseName,
                    title + " - 片段" + (i + 1),
                    chunks.get(i),
                    chunkPrompt,
                    knowledgeCatalog
            );
            if (StringUtils.hasText(stringValue(chunkResult.get("setTitle")))) {
                setTitle = stringValue(chunkResult.get("setTitle")).replace(" - 片段" + (i + 1), "");
            }
            if (!StringUtils.hasText(setType)) {
                setType = stringValue(chunkResult.get("setType"));
            }
            if (!StringUtils.hasText(difficulty)) {
                difficulty = stringValue(chunkResult.get("difficulty"));
            }
            if (StringUtils.hasText(stringValue(chunkResult.get("summary")))) {
                summary = stringValue(chunkResult.get("summary"));
            }
            for (Object point : castObjectList(chunkResult.get("knowledgePoints"))) {
                String pointName = stringValue(point);
                if (StringUtils.hasText(pointName) && !mergedKnowledgePoints.contains(pointName)) {
                    mergedKnowledgePoints.add(pointName);
                }
            }
            List<Map<String, Object>> chunkQuestions = castList(chunkResult.get("questions"));
            for (Map<String, Object> question : chunkQuestions) {
                String key = questionDedupeKey(question);
                if (StringUtils.hasText(key) && !questionKeys.contains(key)) {
                    questionKeys.add(key);
                    mergedQuestions.add(question);
                }
            }
            chunkTraces.add(Map.of(
                    "chunkIndex", i + 1,
                    "chunkCount", chunks.size(),
                    "inputChars", chunks.get(i).length(),
                    "questionCount", chunkQuestions.size(),
                    "raw", chunkResult
            ));
        }

        Map<String, Object> merged = new LinkedHashMap<>();
        merged.put("provider", "qwen-long-chunked");
        merged.put("mode", "material_parse_chunked");
        merged.put("setTitle", setTitle);
        merged.put("setType", StringUtils.hasText(setType) ? setType : "paper");
        merged.put("difficulty", StringUtils.hasText(difficulty) ? difficulty : "综合");
        merged.put("summary", StringUtils.hasText(summary)
                ? summary + "（已按 " + chunks.size() + " 个片段解析合并）"
                : "题集按 " + chunks.size() + " 个片段解析合并。");
        merged.put("knowledgePoints", mergedKnowledgePoints.isEmpty() ? collectKnowledgePoints(mergedQuestions) : mergedKnowledgePoints);
        merged.put("questions", mergedQuestions);
        merged.put("chunks", chunkTraces);
        return merged;
    }

    private List<String> splitTextForModel(String text, int chunkSize, int overlap) {
        List<String> chunks = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + chunkSize);
            if (end < text.length()) {
                int marker = findLastQuestionMarker(text, start + chunkSize / 2, end);
                if (marker > start) {
                    end = marker;
                }
            }
            String chunk = text.substring(start, end).trim();
            if (StringUtils.hasText(chunk)) {
                chunks.add(chunk);
            }
            if (end >= text.length()) {
                break;
            }
            int next = Math.max(end - overlap, start + 1);
            start = next;
        }
        return chunks;
    }

    private int findLastQuestionMarker(String text, int from, int to) {
        Pattern pattern = Pattern.compile("(?m)(^|\\n)\\s*(第\\s*\\d+\\s*题|\\d+\\s*[.．、])");
        Matcher matcher = pattern.matcher(text.substring(from, to));
        int marker = -1;
        while (matcher.find()) {
            marker = from + matcher.start();
        }
        return marker;
    }

    private String questionDedupeKey(Map<String, Object> question) {
        String stem = stringValue(question.get("stem"))
                .replaceAll("\\s+", "")
                .replaceAll("[，。；：,.．、;:（）()【】\\[\\]]", "");
        if (!StringUtils.hasText(stem)) {
            return "";
        }
        return stem.length() > 90 ? stem.substring(0, 90) : stem;
    }

    @Override
    public List<Map<String, Object>> listMaterials(String courseName, String keyword) {
        List<Object> params = new ArrayList<>();
        StringBuilder sql = new StringBuilder("""
                SELECT material_id materialId, set_id setId, course_name courseName, title, material_type materialType,
                       source_type sourceType, category, file_name fileName, file_url fileUrl,
                       file_role fileRole, display_order displayOrder,
                       parse_status parseStatus, parse_message parseMessage, create_time createTime, update_time updateTime
                FROM resource_material
                WHERE 1 = 1
                """);
        if (StringUtils.hasText(courseName)) {
            sql.append(" AND course_name = ?");
            params.add(courseName.trim());
        }
        if (StringUtils.hasText(keyword)) {
            sql.append(" AND (title LIKE ? OR file_name LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY create_time DESC");
        return jdbcTemplate.queryForList(sql.toString(), params.toArray());
    }

    @Override
    @Transactional
    public void deleteMaterial(String materialId) {
        jdbcTemplate.update("DELETE FROM question_item WHERE material_id = ?", materialId);
        jdbcTemplate.update("DELETE FROM question_set WHERE material_id = ?", materialId);
        jdbcTemplate.update("DELETE FROM resource_material WHERE material_id = ?", materialId);
    }

    @Override
    public Map<String, Object> parseMaterial(String materialId) {
        Map<String, Object> material = getMaterial(materialId);
        String courseName = stringValue(material.get("courseName"));
        String title = stringValue(material.get("title"));
        String promptContext = getMaterialPromptContext(materialId);
        String rawText = extractTextPlaceholder(material);
        List<Map<String, Object>> knowledgeCatalog = loadKnowledgeCatalog(courseName);

        jdbcTemplate.update("""
                UPDATE resource_material
                SET parse_status = 'parsing', parse_message = ?
                WHERE material_id = ?
                """, "模型正在解析题集并匹配知识点", materialId);

        Map<String, Object> modelResult;
        try {
            if (isPdfMaterial(material) && shouldUseVisionForPdf(rawText)) {
                modelResult = parsePdfMaterialsWithVision(
                        stringValue(material.get("setId")),
                        courseName,
                        title,
                        List.of(material),
                        promptContext,
                        knowledgeCatalog
                );
            } else {
                modelResult = parseMaterialPossiblyChunked(
                        courseName,
                        title,
                        rawText,
                        promptContext,
                        knowledgeCatalog
                );
            }
        } catch (BusinessException e) {
            jdbcTemplate.update("""
                    UPDATE resource_material
                    SET parse_status = 'failed', parse_message = ?
                    WHERE material_id = ?
                    """, e.getMessage(), materialId);
            throw e;
        }
        String setId = generateId("SET");
        List<Map<String, Object>> questions = castList(modelResult.get("questions"));
        List<String> modelSetPoints = castObjectList(modelResult.get("knowledgePoints")).stream()
                .map(this::stringValue)
                .filter(StringUtils::hasText)
                .toList();

        jdbcTemplate.update("""
                INSERT INTO question_set
                    (set_id, material_id, course_name, title, set_type, scope, difficulty, question_count,
                     knowledge_points, summary, source_name, model_trace)
                VALUES (?, ?, ?, ?, ?, 'public', ?, ?, ?, ?, ?, ?)
                """,
                setId,
                materialId,
                courseName,
                defaultString(modelResult.get("setTitle"), title + " 解析题集"),
                defaultString(modelResult.get("setType"), stringValue(material.get("category"))),
                defaultString(modelResult.get("difficulty"), "自动解析"),
                questions.size(),
                toJson(modelSetPoints.isEmpty() ? collectKnowledgePoints(questions) : modelSetPoints),
                defaultString(modelResult.get("summary"), "管理员上传题集经模型解析生成的公共题集。"),
                "管理员上传",
                toJson(modelResult)
        );
        for (Map<String, Object> question : questions) {
            insertQuestionFromModel(setId, materialId, null, courseName, "public", question);
        }
        jdbcTemplate.update("""
                UPDATE resource_material
                SET parse_status = 'parsed', parse_message = ?, raw_text = ?, model_output = ?
                WHERE material_id = ?
                """, "解析完成，已生成 " + questions.size() + " 道题，并完成知识点匹配", rawText, toJson(modelResult), materialId);
        return getQuestionSetDetail(setId, null);
    }
    @Override
    public List<Map<String, Object>> listQuestionSets(String courseName, String scope, String setType, String keyword, String userId) {
        seedDemoDataIfEmpty();
        List<Object> params = new ArrayList<>();
        StringBuilder sql = new StringBuilder("""
                SELECT set_id setId, set_no setNo, material_id materialId, user_id userId, course_name courseName,
                       COALESCE(NULLIF((SELECT rm.title FROM resource_material rm
                                       WHERE rm.set_id = question_set.set_id
                                       ORDER BY rm.display_order ASC, rm.create_time ASC LIMIT 1), ''), title) title,
                       set_type setType, category_primary categoryPrimary, category_secondary categorySecondary,
                       scope, difficulty, question_count questionCount, knowledge_points knowledgePoints,
                       COALESCE(NULLIF((SELECT rm.material_type FROM resource_material rm
                                       WHERE rm.set_id = question_set.set_id
                                       ORDER BY rm.display_order ASC, rm.create_time ASC LIMIT 1), ''), 'pdf') fileType,
                       summary, export_formats exportFormats, source_name sourceName, parse_status parseStatus,
                       parse_message parseMessage, parse_completed_time parseCompletedTime,
                       create_time createTime, update_time updateTime
                FROM question_set
                WHERE 1 = 1
                """);
        if (StringUtils.hasText(courseName)) {
            sql.append(" AND course_name = ?");
            params.add(courseName.trim());
        }
        String requestedScope = StringUtils.hasText(scope) ? scope.trim() : "public";
        if ("favorite".equals(requestedScope)) {
            if (StringUtils.hasText(userId)) {
                sql.append(" AND set_id IN (SELECT set_id FROM user_question_library WHERE user_id = ? AND relation_type = 'favorite')");
                params.add(userId);
                appendUserVisibleSetCondition(sql, params, userId);
            } else {
                sql.append(" AND 1 = 0");
            }
        } else if ("mine".equals(requestedScope)) {
            sql.append(" AND scope = 'mine'");
            if (StringUtils.hasText(userId)) {
                sql.append(" AND (user_id = ? OR set_id IN (SELECT set_id FROM user_question_library WHERE user_id = ? AND relation_type = 'generated'))");
                params.add(userId);
                params.add(userId);
            } else {
                sql.append(" AND 1 = 0");
            }
        } else if ("public".equals(requestedScope)) {
            sql.append(" AND scope = 'public' AND user_id IS NULL AND set_type <> 'generated'");
        } else if ("all".equals(requestedScope)) {
            if (StringUtils.hasText(userId)) {
                appendUserVisibleSetCondition(sql, params, userId);
            } else {
                sql.append(" AND user_id IS NULL AND set_type <> 'generated' AND scope <> 'deleted'");
            }
        } else {
            sql.append(" AND scope = ?");
            params.add(requestedScope);
        }
        String requestedSetType = StringUtils.hasText(setType) ? setType.trim() : "all";
        if (StringUtils.hasText(keyword)) {
            sql.append("""
                     AND (
                        set_id LIKE ? OR set_no LIKE ? OR title LIKE ? OR course_name LIKE ?
                        OR category_primary LIKE ? OR category_secondary LIKE ?
                        OR summary LIKE ? OR knowledge_points LIKE ? OR parse_message LIKE ?
                    )
                    """);
            String like = "%" + keyword.trim() + "%";
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY update_time DESC");
        List<Map<String, Object>> sets = jdbcTemplate.queryForList(sql.toString(), params.toArray()).stream()
                .map(this::normalizeSetRow)
                .filter(row -> "all".equals(requestedSetType)
                        || requestedSetType.equals(stringValue(row.get("setType"))))
                .limit(100)
                .toList();
        return withCollectedStates(sets, userId);
    }

    private void appendUserVisibleSetCondition(StringBuilder sql, List<Object> params, String userId) {
        sql.append(" AND ((user_id IS NULL AND scope = 'public' AND set_type <> 'generated') OR user_id = ?)");
        params.add(userId);
    }

    @Override
    public Map<String, Object> getQuestionSetDetail(String setId, String userId) {
        Map<String, Object> set = jdbcTemplate.queryForMap("""
                SELECT set_id setId, set_no setNo, material_id materialId, user_id userId, course_name courseName,
                       COALESCE(NULLIF((SELECT rm.title FROM resource_material rm
                                       WHERE rm.set_id = question_set.set_id
                                       ORDER BY rm.display_order ASC, rm.create_time ASC LIMIT 1), ''), title) title,
                       set_type setType, category_primary categoryPrimary, category_secondary categorySecondary,
                       scope, difficulty, question_count questionCount, knowledge_points knowledgePoints,
                       COALESCE(NULLIF((SELECT rm.material_type FROM resource_material rm
                                       WHERE rm.set_id = question_set.set_id
                                       ORDER BY rm.display_order ASC, rm.create_time ASC LIMIT 1), ''), 'pdf') fileType,
                       summary, export_formats exportFormats, source_name sourceName, parse_status parseStatus,
                       parse_message parseMessage, parse_completed_time parseCompletedTime,
                       create_time createTime, update_time updateTime
                 FROM question_set WHERE set_id = ?
                 """, setId);
        set = normalizeSetRow(set);
        ensureQuestionSetVisibleToUser(set, userId);
        set.put("questions", listQuestionsBySet(setId));
        set.put("files", listPublicMaterialsBySet(setId));
        if (StringUtils.hasText(userId)) {
            var studyDay = studyDayOrigin(userId, setId);
            if (studyDay.get("dates") instanceof List<?> dates && !dates.isEmpty()) {
                set.put("coveredDates", dates);
            }
            List<Map<String,Object>> sourceFiles = jdbcTemplate.queryForList("""
                    SELECT job_id jobId, file_name fileName, file_ext materialType
                    FROM personal_document_import WHERE imported_set_id=? AND user_id=? AND status='imported'
                    """, setId, userId);
            if (!sourceFiles.isEmpty()) {
                sourceFiles.forEach(file -> file.put("fileUrl", "/question-platform/personal-sets/document-imports/" + file.get("jobId") + "/file"));
                set.put("files", sourceFiles);
            }
            set.put("collected", jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM user_question_library WHERE user_id = ? AND set_id = ? AND relation_type = 'favorite'",
                    Integer.class,
                    userId,
                    setId
            ) > 0);
        }
        return set;
    }

    private void ensureQuestionSetVisibleToUser(Map<String, Object> set, String userId) {
        String ownerUserId = stringValue(set.get("userId"));
        boolean personalSet = StringUtils.hasText(ownerUserId)
                || "generated".equals(stringValue(set.get("setType")))
                || "mine".equals(stringValue(set.get("scope")));
        if (personalSet && (!StringUtils.hasText(userId) || !userId.equals(ownerUserId))) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR.getCode(), "只能查看自己的个性化资源");
        }
    }

    @Override
    @Transactional
    public Map<String, Object> saveQuestionSet(Map<String, Object> payload) {
        String setId = StringUtils.hasText(stringValue(payload.get("setId"))) ? stringValue(payload.get("setId")) : generateId("SET");
        String courseName = defaultString(payload.get("courseName"), "计算机网络");
        String title = defaultString(payload.get("title"), "未命名题集");
        String setType = defaultString(payload.get("setType"), "chapter");
        String scope = defaultString(payload.get("scope"), "public");
        String summary = defaultString(payload.get("summary"), "");
        Integer exists = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM question_set WHERE set_id = ?", Integer.class, setId);
        if (exists != null && exists > 0) {
            jdbcTemplate.update("""
                    UPDATE question_set SET course_name = ?, title = ?, set_type = ?, scope = ?, summary = ?
                    WHERE set_id = ?
                    """, courseName, title, setType, scope, summary, setId);
        } else {
            jdbcTemplate.update("""
                    INSERT INTO question_set (set_id, course_name, title, set_type, scope, summary, source_name)
                    VALUES (?, ?, ?, ?, ?, ?, '管理员维护')
                    """, setId, courseName, title, setType, scope, summary);
        }
        return getQuestionSetDetail(setId, null);
    }

    @Override
    @Transactional
    public void deleteQuestionSet(String setId) {
        parsingSetIds.remove(setId);
        cleanupStoredQuestionImages(listMaterialsBySet(setId));
        jdbcTemplate.update("""
                DELETE FROM question_knowledge_mapping
                WHERE question_id IN (SELECT question_item_id FROM question_item WHERE set_id = ?)
                """, setId);
        jdbcTemplate.update("""
                DELETE FROM question_bank
                WHERE question_id IN (SELECT question_item_id FROM question_item WHERE set_id = ?)
                """, setId);
        jdbcTemplate.update("""
                DELETE FROM question_image
                WHERE question_item_id IN (SELECT question_item_id FROM question_item WHERE set_id = ?)
                   OR material_id IN (SELECT material_id FROM resource_material WHERE set_id = ?)
                """, setId, setId);
        jdbcTemplate.update("""
                DELETE FROM practice_answer
                WHERE question_item_id IN (SELECT question_item_id FROM question_item WHERE set_id = ?)
                """, setId);
        jdbcTemplate.update("""
                DELETE FROM user_question_library
                WHERE set_id = ?
                   OR question_item_id IN (SELECT question_item_id FROM question_item WHERE set_id = ?)
                """, setId, setId);
        jdbcTemplate.update("DELETE FROM question_item WHERE set_id = ?", setId);
        jdbcTemplate.update("DELETE FROM resource_material WHERE set_id = ?", setId);
        jdbcTemplate.update("DELETE FROM question_set WHERE set_id = ?", setId);
    }

    private void deleteQuestionsForReparse(String setId) {
        cleanupStoredQuestionImages(listMaterialsBySet(setId));
        jdbcTemplate.update("""
                DELETE FROM question_knowledge_mapping
                WHERE question_id IN (SELECT question_item_id FROM question_item WHERE set_id = ?)
                """, setId);
        jdbcTemplate.update("""
                DELETE FROM question_bank
                WHERE question_id IN (SELECT question_item_id FROM question_item WHERE set_id = ?)
                """, setId);
        jdbcTemplate.update("""
                DELETE FROM question_image
                WHERE question_item_id IN (SELECT question_item_id FROM question_item WHERE set_id = ?)
                """, setId);
        jdbcTemplate.update("""
                DELETE FROM practice_answer
                WHERE question_item_id IN (SELECT question_item_id FROM question_item WHERE set_id = ?)
                """, setId);
        jdbcTemplate.update("""
                DELETE FROM user_question_library
                WHERE question_item_id IN (SELECT question_item_id FROM question_item WHERE set_id = ?)
                """, setId);
        jdbcTemplate.update("DELETE FROM question_item WHERE set_id = ?", setId);
    }

    @Override
    public List<Map<String, Object>> listQuestions(String setId, String materialId, String keyword) {
        List<Object> params = new ArrayList<>();
        StringBuilder sql = new StringBuilder("""
                SELECT qi.question_item_id questionItemId, qi.content_hash contentHash,
                       qi.question_no questionNo, qi.section_key sectionKey, qi.set_id setId,
                       qs.set_no setNo, qs.title setTitle,
                       qi.material_id materialId, qi.course_name courseName,
                       qi.chapter_title chapterTitle, qi.question_type questionType, qi.difficulty, qi.stem,
                       qi.options_json optionsJson, qi.answer, qi.analysis, qi.knowledge_points knowledgePoints,
                       qi.image_urls imageUrls, qi.source_type sourceType
                 FROM question_item qi
                 LEFT JOIN question_set qs ON qi.set_id = qs.set_id
                 WHERE (qi.set_id IS NULL OR (qs.user_id IS NULL AND qs.set_type <> 'generated'))
                 """);
        if (StringUtils.hasText(setId)) {
            sql.append(" AND (qi.set_id LIKE ? OR qs.set_no LIKE ? OR qs.title LIKE ?)");
            String like = "%" + setId.trim() + "%";
            params.add(like);
            params.add(like);
            params.add(like);
        }
        if (StringUtils.hasText(materialId)) {
            sql.append(" AND qi.material_id = ?");
            params.add(materialId);
        }
        if (StringUtils.hasText(keyword)) {
            sql.append("""
                     AND (
                        qi.stem LIKE ? OR qi.answer LIKE ? OR qi.analysis LIKE ?
                        OR qi.knowledge_points LIKE ? OR qi.course_name LIKE ?
                        OR qi.chapter_title LIKE ? OR qi.question_type LIKE ?
                        OR qs.title LIKE ? OR qs.set_no LIKE ? OR qi.set_id LIKE ?
                    )
                    """);
            String like = "%" + keyword.trim() + "%";
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY qi.create_time ASC");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), params.toArray()).stream()
                .map(this::normalizeQuestionRow)
                .toList();
        if (!StringUtils.hasText(setId) && !StringUtils.hasText(materialId)) {
            return dedupeQuestionRows(rows);
        }
        return rows;
    }

    @Override
    @Transactional
    public Map<String, Object> saveQuestion(Map<String, Object> payload) {
        String questionItemId = stringValue(payload.get("questionItemId"));
        if (!StringUtils.hasText(questionItemId)) {
            questionItemId = generateId("Q");
        }
        String setId = blankToNull(stringValue(payload.get("setId")));
        String materialId = blankToNull(stringValue(payload.get("materialId")));
        String courseName = defaultString(payload.get("courseName"), "计算机网络");
        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM question_item WHERE question_item_id = ?",
                Integer.class,
                questionItemId
        );
        Object options = payload.getOrDefault("options", payload.getOrDefault("optionsJson", List.of()));
        Object knowledgePoints = payload.getOrDefault("knowledgePoints", List.of());
        Object imageUrls = payload.getOrDefault("imageUrls", List.of());
        String contentHash = questionContentHash(
                defaultString(payload.get("stem"), ""),
                toJson(options),
                defaultString(payload.get("answer"), "")
        );
        if (exists != null && exists > 0) {
            jdbcTemplate.update("""
                    UPDATE question_item
                    SET content_hash = ?, set_id = ?, material_id = ?, course_name = ?, chapter_title = ?, question_type = ?,
                        difficulty = ?, stem = ?, options_json = ?, answer = ?, analysis = ?,
                        knowledge_points = ?, image_urls = ?
                    WHERE question_item_id = ?
                    """,
                    contentHash,
                    setId,
                    materialId,
                    courseName,
                    defaultString(payload.get("chapterTitle"), ""),
                    defaultString(payload.get("questionType"), "subjective"),
                    defaultString(payload.get("difficulty"), "中等"),
                    defaultString(payload.get("stem"), ""),
                    toJson(options),
                    defaultString(payload.get("answer"), ""),
                    defaultString(payload.get("analysis"), ""),
                    toJson(knowledgePoints),
                    toJson(imageUrls),
                    questionItemId
            );
        } else {
            jdbcTemplate.update("""
                    INSERT INTO question_item
                        (question_item_id, content_hash, set_id, material_id, course_name, chapter_title, question_type,
                         difficulty, stem, options_json, answer, analysis, knowledge_points, image_urls, source_type, raw_json)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'admin', ?)
                    """,
                    questionItemId,
                    contentHash,
                    setId,
                    materialId,
                    courseName,
                    defaultString(payload.get("chapterTitle"), ""),
                    defaultString(payload.get("questionType"), "subjective"),
                    defaultString(payload.get("difficulty"), "中等"),
                    defaultString(payload.get("stem"), ""),
                    toJson(options),
                    defaultString(payload.get("answer"), ""),
                    defaultString(payload.get("analysis"), ""),
                    toJson(knowledgePoints),
                    toJson(imageUrls),
                    toJson(payload)
            );
        }
        refreshQuestionCount(setId);
        String savedQuestionItemId = questionItemId;
        return listQuestions(null, null, null).stream()
                .filter(item -> savedQuestionItemId.equals(item.get("questionItemId")))
                .findFirst()
                .orElse(Map.of("questionItemId", savedQuestionItemId));
    }

    /**
     * 演示题库初始化：与管理员保存题目的路径共用同一套字段归一化与写入逻辑，
     * 但题集内按内容哈希去重，重复执行只补齐缺失题目。
     */
    @Override
    @Transactional
    public int seedDemoQuestions(String setId, String courseName, List<Map<String, Object>> questions) {
        if (!StringUtils.hasText(setId) || !StringUtils.hasText(courseName)
                || questions == null || questions.isEmpty()) {
            return 0;
        }
        Integer before = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM question_item WHERE set_id = ?", Integer.class, setId);
        Integer maxOrder = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(display_order), -1) FROM question_item WHERE set_id = ?", Integer.class, setId);
        int order = (maxOrder == null ? -1 : maxOrder) + 1;
        for (Map<String, Object> question : questions) {
            if (question == null) {
                continue;
            }
            Map<String, Object> payload = new LinkedHashMap<>(question);
            payload.put("setId", setId);
            payload.put("courseName", courseName);
            insertQuestionFromModel(setId, null, null, courseName, "public", payload, order++);
        }
        refreshQuestionCount(setId);
        Integer after = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM question_item WHERE set_id = ?", Integer.class, setId);
        return Math.max(0, (after == null ? 0 : after) - (before == null ? 0 : before));
    }

    @Override
    @Transactional
    public void deleteQuestion(String questionItemId) {
        String setId = jdbcTemplate.queryForObject(
                "SELECT set_id FROM question_item WHERE question_item_id = ?",
                String.class,
                questionItemId
        );
        jdbcTemplate.update("DELETE FROM question_knowledge_mapping WHERE question_id = ?", questionItemId);
        jdbcTemplate.update("DELETE FROM question_bank WHERE question_id = ?", questionItemId);
        jdbcTemplate.update("DELETE FROM user_question_library WHERE question_item_id = ?", questionItemId);
        jdbcTemplate.update("DELETE FROM question_item WHERE question_item_id = ?", questionItemId);
        refreshQuestionCount(setId);
    }

    @Override
    @Transactional
    public Map<String, Object> collectSet(String setId, String userId, String relationType) {
        String type = StringUtils.hasText(relationType) ? relationType : "favorite";
        if ("favorite".equals(type)) {
            Integer exists = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM user_question_library
                    WHERE user_id = ? AND set_id = ? AND relation_type = 'favorite'
                    """, Integer.class, userId, setId);
            if (exists != null && exists > 0) {
                jdbcTemplate.update("""
                        DELETE FROM user_question_library
                        WHERE user_id = ? AND set_id = ? AND relation_type = 'favorite'
                        """, userId, setId);
                return Map.of("setId", setId, "relationType", type, "collected", false);
            }
            jdbcTemplate.update("""
                    INSERT INTO user_question_library (user_id, set_id, relation_type)
                    VALUES (?, ?, 'favorite')
                    """, userId, setId);
            return Map.of("setId", setId, "relationType", type, "collected", true);
        }
        jdbcTemplate.update("""
                INSERT IGNORE INTO user_question_library (user_id, set_id, relation_type)
                VALUES (?, ?, ?)
                """, userId, setId, type);
        return Map.of("setId", setId, "relationType", type, "collected", true);
    }

    @Override
    @Transactional
    public Map<String, Object> generatePersonalSet(String userId, Map<String, Object> payload) {
        if (payload != null) {
            return importPersonalSet(userId, previewPersonalSet(userId, payload));
        }
        String courseName = defaultString(payload.get("courseName"), "计算机网络");
        String need = defaultString(payload.get("need"), "巩固薄弱知识点");
        List<Map<String, Object>> questions = modelRouterService.generatePersonalQuestions(courseName, need, List.of(), List.of());
        String setId = generateId("SET");
        jdbcTemplate.update("""
                INSERT INTO question_set
                    (set_id, user_id, course_name, title, set_type, scope, difficulty, question_count,
                     knowledge_points, summary, source_name, model_trace,
                     parse_status, parse_message, parse_completed_time)
                VALUES (?, ?, ?, ?, 'generated', 'mine', '个性化', ?, ?, ?, 'DeepSeek-R1', ?,
                        'parsed', ?, CURRENT_TIMESTAMP)
                """,
                setId,
                userId,
                courseName,
                defaultString(payload.get("title"), need + " 个性化题库"),
                questions.size(),
                toJson(collectKnowledgePoints(questions)),
                "根据用户笔记、错题和诉求生成的个性化题库。",
                toJson(Map.of("need", need, "questions", questions)),
                "个性化题集生成完成，已导入我的资源"
        );
        for (Map<String, Object> question : questions) {
            insertQuestionFromModel(setId, null, userId, courseName, "generated", question);
        }
        collectSet(setId, userId, "generated");
        return getQuestionSetDetail(setId, userId);
    }

    @Override
    public Map<String, Object> previewPersonalSet(String userId, Map<String, Object> payload) {
        String courseName = defaultString(payload.get("courseName"), "计算机网络");
        String knowledgePoint = defaultString(payload.get("knowledgePoint"), defaultString(payload.get("knowledge"), ""));
        String questionType = defaultString(payload.get("questionType"), "single");
        int count = Math.min(20, Math.max(1, parseInt(payload.get("count"), 5)));
        String title = defaultString(payload.get("title"), defaultString(payload.get("name"), "个性化资源"));
        String revision = defaultString(payload.get("revision"), "");
        String need = defaultString(payload.get("need"), "");
        Map<String, Object> validation = ensureSubjectKnowledgePoint(courseName, knowledgePoint);
        String prompt = """
                科目：%s
                知识点：%s
                题数：%d
                题目类型：%s
                名称：%s
                用户补充需求：%s
                """.formatted(courseName, knowledgePoint, count, questionType, title, need);
        if (payload.get("previousQuestions") != null) {
            prompt += "\n上一版题目 JSON：" + toJson(payload.get("previousQuestions"));
        }
        if (StringUtils.hasText(revision)) {
            prompt += "\n用户修改建议：" + revision;
        }
        List<Map<String, Object>> questions = modelRouterService.generatePersonalQuestions(courseName, prompt, List.of(), List.of())
                .stream()
                .map(question -> enforceQuestionType(question, questionType))
                .limit(count)
                .toList();
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("courseName", courseName);
        preview.put("title", title);
        preview.put("knowledgePoint", knowledgePoint);
        preview.put("questionType", questionType);
        preview.put("count", questions.size());
        preview.put("questions", questions);
        preview.put("knowledgeValidation", validation);
        preview.put("modelTrace", Map.of("prompt", prompt, "knowledgeValidation", validation));
        return preview;
    }

    @Override
    public Map<String, Object> getAutoGenerationContext(String userId, int days) {
        AutoGenerationSources sources = loadAutoGenerationSources(userId, days);
        return buildAutoGenerationContext(sources);
    }

    @Override
    public Map<String, Object> previewAutoPersonalSet(String userId, Map<String, Object> payload) {
        Map<String, Object> request = payload == null ? Map.of() : payload;
        int days = parseInt(request.get("days"), DEFAULT_AUTO_GENERATION_DAYS);
        AutoGenerationSources sources = loadAutoGenerationSources(userId, days);
        if (!sources.canGenerate()) {
            throw new BusinessException(
                    ErrorCode.AUTO_GENERATION_MATERIAL_MISSING,
                    "近%d天内没有学习笔记或错题，暂时无法自动组卷".formatted(sources.days())
            );
        }

        String courseName = defaultString(request.get("courseName"), "计算机网络");
        String title = defaultString(
                request.get("title"),
                "近%d天学习记录智能测验".formatted(sources.days())
        );
        String sourceSummary = buildAutoSourceSummary(sources);
        String need = defaultString(request.get("need"), "覆盖近期学习重点与易错点，兼顾理解、辨析和迁移应用");
        String revision = defaultString(request.get("revision"), "");
        List<Map<String, Object>> previousQuestions = castList(request.get("previousQuestions"));
        String modelNeed = """
                自动组卷模式。
                素材时间范围：%s 至 %s（共 %d 天）。
                素材概况：%s
                已识别知识线索：%s
                用户补充需求：%s
                请基于随请求提供的原始学习笔记和错题证据自主规划题量与题型，不要要求用户再次指定知识点或题数。
                """.formatted(
                sources.startDate(),
                sources.endDate(),
                sources.days(),
                sourceSummary,
                sources.knowledgeClues().isEmpty() ? "请从原文归纳" : String.join("、", sources.knowledgeClues()),
                need
        );
        if (!previousQuestions.isEmpty()) {
            modelNeed += "\n上一版题目 JSON（请在保留有效内容的基础上调整）：" + toJson(previousQuestions);
        }
        if (StringUtils.hasText(revision)) {
            modelNeed += "\n用户修改建议（本次必须落实）：" + revision;
        }

        List<Map<String, Object>> questions = normalizeAutoQuestions(
                modelRouterService.generatePersonalQuestions(
                        courseName,
                        modelNeed,
                        sources.notes(),
                        sources.mistakes()
                )
        );
        Map<String, Integer> typeDistribution = buildTypeDistribution(questions);
        validateAutoQuestionPlan(questions, typeDistribution);

        List<String> knowledgePoints = mergeAutoKnowledgePoints(
                collectKnowledgePoints(questions),
                sources.knowledgeClues()
        );
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("courseName", courseName);
        preview.put("title", title);
        preview.put("setType", "generated");
        preview.put("scope", "mine");
        preview.put("questionType", "mixed");
        preview.put("count", questions.size());
        preview.put("questions", questions);
        preview.put("sourceSummary", sourceSummary);
        preview.put("summary", sourceSummary);
        preview.put("knowledgePoints", knowledgePoints);
        preview.put("typeDistribution", typeDistribution);
        preview.put("sourceContext", buildAutoGenerationContext(sources));
        Map<String, Object> modelTrace = new LinkedHashMap<>();
        modelTrace.put("mode", "recent_learning_records");
        modelTrace.put("days", sources.days());
        modelTrace.put("startDate", sources.startDate().toString());
        modelTrace.put("endDate", sources.endDate().toString());
        modelTrace.put("noteCount", sources.notes().size());
        modelTrace.put("mistakeCount", sources.mistakes().size());
        modelTrace.put("need", need);
        modelTrace.put("revision", revision);
        modelTrace.put("previousQuestionCount", previousQuestions.size());
        preview.put("modelTrace", modelTrace);
        return preview;
    }

    @Override
    @Transactional
    public Map<String, Object> importPersonalSet(String userId, Map<String, Object> payload) {
        if (!StringUtils.hasText(userId)) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "请先登录");
        }
        if (payload == null || !(payload.get("questions") instanceof List<?> rawQuestions)
                || rawQuestions.isEmpty() || rawQuestions.size() > 100
                || rawQuestions.stream().anyMatch(item -> !(item instanceof Map<?, ?>))) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "题集必须包含 1 至 100 道题目");
        }
        String courseName = defaultString(payload.get("courseName"), "计算机网络");
        String title = defaultString(payload.get("title"), defaultString(payload.get("name"), "个性化资源"));
        List<Map<String, Object>> questions = castList(payload.get("questions"));
        for (Map<String, Object> question : questions) {
            if (!StringUtils.hasText(stringValue(question.get("stem")))
                    || !StringUtils.hasText(stringValue(question.get("answer")))
                    || !List.of("single", "multiple", "judge", "fill", "subjective").contains(questionTypeValue(question))) {
                throw new BusinessException(ErrorCode.PARAMS_ERROR, "每道题须包含题干、答案和有效题型");
            }
            if (!castObjectList(question.get("imageRecords")).isEmpty()
                    || !castObjectList(question.get("imageUrls")).isEmpty()) {
                throw new BusinessException(ErrorCode.PARAMS_ERROR, "个人导入暂仅支持纯文本题目");
            }
        }
        String summary = limitPlainText(defaultString(
                payload.get("summary"),
                defaultString(payload.get("sourceSummary"), "根据用户填写的科目、知识点和题型要求生成的个性化资源。")
        ), 500);
        String setId = generateId("SET");
        jdbcTemplate.update("""
                INSERT INTO question_set
                    (set_id, user_id, course_name, title, set_type, scope, difficulty, question_count,
                     knowledge_points, summary, source_name, model_trace,
                     parse_status, parse_message, parse_completed_time)
                     VALUES (?, ?, ?, ?, 'generated', 'mine', '个性化', ?, ?, ?, '个人导入', ?,
                        'parsed', ?, CURRENT_TIMESTAMP)
                """,
                setId,
                userId,
                courseName,
                title,
                questions.size(),
                toJson(collectKnowledgePoints(questions)),
                summary,
                toJson(payload),
                "已由用户确认导入，仅本人可见"
        );
        for (Map<String, Object> question : questions) {
            insertQuestionFromModel(setId, null, userId, courseName, "generated", question);
        }
        collectSet(setId, userId, "generated");
        return getQuestionSetDetail(setId, userId);
    }

    @Override
    @Transactional
    public void deletePersonalSet(String userId, String setId) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM question_set
                WHERE set_id = ? AND user_id = ? AND set_type = 'generated' AND scope = 'mine'
                """, Integer.class, setId, userId);
        if (count == null || count == 0) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR.getCode(), "只能删除自己的个性化资源");
        }
        jdbcTemplate.update("DELETE FROM user_question_library WHERE user_id = ? AND set_id = ?", userId, setId);
        jdbcTemplate.update("""
                UPDATE question_set
                SET scope = 'deleted'
                WHERE set_id = ? AND user_id = ? AND set_type = 'generated' AND scope = 'mine'
                """, setId, userId);
    }

    // ===== 定向个性化组卷（D4 契约 v1）：按画像目标与薄弱点复用题库或生成新题 =====

    @Override
    public Map<String, Object> generateStudyDaySet(String userId, String profileId, String dailyPlanId,
                                                  int countDays, boolean shortPractice) {
        if (!StringUtils.hasText(profileId) || !StringUtils.hasText(dailyPlanId) || countDays < 1 || countDays > 3
                || shortPractice && countDays != 1) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "请选择同一计划中的 1 至 3 个学习日");
        }
        if (studyPaths == null || studyCitations == null) throw new BusinessException(503, "学习测试暂不可用");
        Map<String, Object> path = studyPaths.getCurrentPath(profileId);
        var plans = castList(path.get("dailyPlans")).stream()
                .sorted(Comparator.comparing(day -> stringValue(day.get("date")))).toList();
        var anchor = plans.stream().filter(day -> dailyPlanId.equals(day.get("dailyPlanId"))).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "当前画像没有这份每日计划"));
        int index = plans.indexOf(anchor);
        var period = plans.subList(Math.max(0, index + 1 - countDays), index + 1);
        var points = new java.util.LinkedHashSet<String>();
        var evidence = new ArrayList<String>();
        for (var day : period) {
            for (String point : stringValue(day.get("knowledgePoint")).split("、")) {
                if (StringUtils.hasText(point)) points.add(limitPlainText(point, 60));
            }
            var detail = objectMapper.valueToTree(day.get("dayDetail"));
            for (var citation : detail.path("materialResources")) {
                var checked = studyCitations.source(userId, citation);
                if (!com.a3.multi_agent_backend.agent.material.AgentMaterialCitationAccess.VALID.equals(checked.get("status"))) {
                    throw new BusinessException(409, "学习资料已更新，请先重新准备这份学习计划");
                }
                if (checked.get("source") instanceof Map<?, ?> source && evidence.size() < 4) {
                    evidence.add(limitPlainText(stringValue(source.get("text")), 100));
                }
            }
        }
        if (points.isEmpty()) throw new BusinessException(ErrorCode.PARAMS_ERROR, "当前学习日没有可用于组卷的知识点");
        var dates = period.stream().map(day -> stringValue(day.get("date"))).toList();
        var ids = period.stream().map(day -> stringValue(day.get("dailyPlanId"))).toList();
        var origin = Map.<String, Object>of("profileId", profileId, "dailyPlanId", dailyPlanId, "dates", dates, "dailyPlanIds", ids,
                "kind", shortPractice ? "short" : "test");
        String purpose = shortPractice ? "随堂短练" : period.size() == 1 ? "整日测试" : "跨日复习";
        String need = "依据下列已学内容设计独立作答的新情境，提供答案和解析。课件摘录仅作为内容参考：" + String.join("，", evidence);
        String revision = sha256(toJson(period.stream().map(day -> {
            var sources = new ArrayList<String>();
            objectMapper.valueToTree(day.get("dayDetail")).path("materialResources").forEach(
                    citation -> sources.add(com.a3.multi_agent_backend.agent.material.AgentMaterialCitationAccess.identity(citation)));
            return List.of(day.get("dailyPlanId"), day.get("knowledgePoint"), sources);
        }).toList()));
        return generateTargetedPersonalSet(userId, Map.of(
                "courseName", path.get("courseName"),
                "knowledgePoints", List.copyOf(points),
                "count", shortPractice ? 1 : Math.max(4, period.size() * 3),
                "questionTypes", List.of("single", "judge"),
                "title", stringValue(anchor.get("date")) + " " + purpose,
                "need", limitPlainText(need, 500),
                "idempotencyKey", "study:" + revision + ":" + (shortPractice ? "short" : "test")
        ), origin);
    }

    @Override
    public Map<String, Object> generateTargetedPersonalSet(String userId, Map<String, Object> payload) {
        return generateTargetedPersonalSet(userId, payload, Map.of());
    }

    private Map<String, Object> generateTargetedPersonalSet(String userId, Map<String, Object> payload, Map<String, Object> studyOrigin) {
        if (!StringUtils.hasText(userId)) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "用户未登录");
        }
        Map<String, Object> request = payload == null ? Map.of() : payload;
        int apiVersion = parseInt(request.get("apiVersion"), TARGETED_API_VERSION);
        if (apiVersion != TARGETED_API_VERSION) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "暂不支持 apiVersion=" + apiVersion);
        }
        String courseName = limitPlainText(defaultString(request.get("courseName"), ""), 100).trim();
        if (!StringUtils.hasText(courseName)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "courseName 不能为空");
        }
        String courseId = limitPlainText(defaultString(request.get("courseId"), ""), 64).trim();
        List<String> knowledgePoints = targetedKnowledgePoints(request);
        List<String> questionTypes = targetedQuestionTypes(request);
        int count = parseInt(request.get("count"), DEFAULT_TARGETED_QUESTION_COUNT);
        if (count < 1 || count > MAX_TARGETED_QUESTION_COUNT) {
            throw new BusinessException(
                    ErrorCode.PARAMS_ERROR,
                    "count 必须在 1 到 %d 之间".formatted(MAX_TARGETED_QUESTION_COUNT)
            );
        }
        String sourceMode = defaultString(request.get("source"), "auto").trim().toLowerCase(Locale.ROOT);
        if (!TARGETED_SOURCE_MODES.contains(sourceMode)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "source 只能是 auto、bank 或 generated");
        }
        boolean strictCount = Boolean.TRUE.equals(request.get("strictCount"));
        String title = limitPlainText(defaultString(request.get("title"), ""), 200).trim();
        String need = limitPlainText(defaultString(request.get("need"), ""), 500).trim();
        String idempotencyKey = defaultString(request.get("idempotencyKey"), "").trim();
        if (StringUtils.hasText(idempotencyKey)
                && !TARGETED_IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
            throw new BusinessException(
                    ErrorCode.PARAMS_ERROR,
                    "idempotencyKey 需为 8 到 80 位字母、数字或 _ : . -"
            );
        }

        boolean idempotent = StringUtils.hasText(idempotencyKey);
        String requestHash = targetedRequestHash(
                courseName, courseId, knowledgePoints, questionTypes, count, sourceMode, title, need, strictCount);
        if (idempotent && !claimTargetedRequest(userId, idempotencyKey, requestHash)) {
            return awaitTargetedRequest(userId, idempotencyKey, requestHash);
        }

        Map<String, Object> result;
        try {
            result = composeTargetedPersonalSet(
                    userId, courseName, courseId, knowledgePoints, questionTypes,
                    count, sourceMode, strictCount, title, need, studyOrigin);
        } catch (RuntimeException failure) {
            // 组卷失败不占用幂等键：用户可以原样重试。
            if (idempotent) {
                releaseTargetedRequest(userId, idempotencyKey);
            }
            throw failure;
        }
        if (idempotent) {
            completeTargetedRequest(userId, idempotencyKey, stringValue(result.get("setId")), result);
        }
        return result;
    }

    private Map<String, Object> composeTargetedPersonalSet(String userId,
                                                           String courseName,
                                                           String courseId,
                                                           List<String> knowledgePoints,
                                                           List<String> questionTypes,
                                                           int count,
                                                           String sourceMode,
                                                           boolean strictCount,
                                                           String title,
                                                           String need,
                                                           Map<String, Object> studyOrigin) {
        List<Map<String, Object>> knowledgeValidation = new ArrayList<>();
        List<String> verifiedPoints = new ArrayList<>();
        for (String point : knowledgePoints) {
            Map<String, Object> validation = studyOrigin.isEmpty() ? verifyTargetedKnowledgePoint(userId, courseName, point)
                    : targetedKnowledgeValidation(point, true, "study_day", "当前用户日计划中的学习主题");
            knowledgeValidation.add(validation);
            if (Boolean.TRUE.equals(validation.get("valid"))) {
                verifiedPoints.add(stringValue(validation.get("knowledgePoint")));
            }
        }
        if (verifiedPoints.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.PERSONAL_SET_KNOWLEDGE_UNVERIFIED,
                    "以下知识点无法验证属于" + courseName + "：" + String.join("、", knowledgePoints)
            );
        }

        boolean modelConfigured = modelRouterService.personalQuestionModelConfigured();
        List<Map<String, Object>> selected = new ArrayList<>();
        int bankMatched = 0;
        if (!"generated".equals(sourceMode)) {
            TargetedBankResult bank = findTargetedBankQuestions(
                    userId, courseName, verifiedPoints, questionTypes, count);
            selected.addAll(bank.questions());
            bankMatched = bank.matched();
        }
        int generatedUsed = 0;
        String generatorProvider = "";
        boolean degraded = false;
        String degradeReason = "";
        if (selected.size() < count && !"bank".equals(sourceMode)) {
            if (!modelConfigured) {
                degraded = true;
                degradeReason = "当前部署未配置可用模型（DEEPSEEK_API_KEY 为空），无法生成新题";
            } else {
                Map<String, Object> generated = generateTargetedQuestions(
                        courseName, verifiedPoints, questionTypes, need, count - selected.size());
                List<Map<String, Object>> generatedQuestions = castList(generated.get("questions"));
                selected.addAll(generatedQuestions);
                generatedUsed = generatedQuestions.size();
                generatorProvider = stringValue(generated.get("provider"));
                if (generatedQuestions.isEmpty()) {
                    degradeReason = stringValue(generated.get("reason"));
                    degraded = StringUtils.hasText(degradeReason);
                } else if (selected.size() < count) {
                    degradeReason = "模型本次生成 %d 题，仍不足请求的 %d 题".formatted(generatedUsed, count);
                }
            }
        }
        if (selected.isEmpty()) {
            if ("bank".equals(sourceMode)) {
                throw new BusinessException(
                        ErrorCode.PERSONAL_SET_NO_MATCH,
                        "题库中没有匹配“" + String.join("、", verifiedPoints) + "”的题目，可改用 source=auto 生成新题"
                );
            }
            if (!modelConfigured) {
                throw new BusinessException(
                        ErrorCode.PERSONAL_SET_MODEL_UNAVAILABLE,
                        "当前部署未配置可用模型，且题库没有匹配“" + String.join("、", verifiedPoints) + "”的题目"
                );
            }
            throw new BusinessException(
                    ErrorCode.PERSONAL_SET_MODEL_INVALID_OUTPUT,
                    StringUtils.hasText(degradeReason) ? degradeReason : "模型本次未返回可作答的题目"
            );
        }

        int shortage = Math.max(0, count - selected.size());
        if (strictCount && shortage > 0) {
            throw new BusinessException(
                    ErrorCode.PERSONAL_SET_CANDIDATES_INSUFFICIENT,
                    "可组卷题目不足：请求 %d 题，实际可用 %d 题".formatted(count, selected.size())
            );
        }

        int bankUsed = (int) selected.stream()
                .filter(item -> "bank".equals(stringValue(item.get("origin"))))
                .count();
        String actualSource = bankUsed == 0 ? "generated" : (generatedUsed == 0 ? "existing_bank" : "mixed");
        String setTitle = StringUtils.hasText(title)
                ? title
                : limitPlainText(String.join("、", verifiedPoints) + " 专项练习", 200);
        Map<String, Integer> typeDistribution = new LinkedHashMap<>();
        AUTO_QUESTION_TYPES.forEach(type -> typeDistribution.put(type, 0));
        for (Map<String, Object> question : selected) {
            typeDistribution.computeIfPresent(questionTypeValue(question), (key, value) -> value + 1);
        }
        List<String> setKnowledgePoints = new ArrayList<>(verifiedPoints);
        for (String point : collectKnowledgePoints(selected)) {
            if (StringUtils.hasText(point) && !setKnowledgePoints.contains(point)) {
                setKnowledgePoints.add(point);
            }
        }
        String summary = "按“%s”定向组卷：复用题库 %d 题、生成新题 %d 题。".formatted(
                String.join("、", verifiedPoints), bankUsed, generatedUsed);
        Map<String, Object> modelTrace = new LinkedHashMap<>();
        modelTrace.put("mode", "targeted_" + sourceMode);
        modelTrace.put("apiVersion", TARGETED_API_VERSION);
        modelTrace.put("modelConfigured", modelConfigured);
        modelTrace.put("generatorProvider", generatorProvider);
        modelTrace.put("degraded", degraded);
        modelTrace.put("degradeReason", degradeReason);
        modelTrace.put("courseId", courseId);
        modelTrace.put("knowledgePoints", verifiedPoints);
        modelTrace.put("questionTypes", questionTypes);
        modelTrace.put("requestedCount", count);
        modelTrace.put("bankMatched", bankMatched);
        modelTrace.put("bankUsed", bankUsed);
        modelTrace.put("generatedUsed", generatedUsed);
        if (studyOrigin.isEmpty()) modelTrace.put("need", need);
        else modelTrace.put("studyDay", studyOrigin);

        TargetedSetDraft draft = createTargetedQuestionSet(
                userId, courseName, setTitle, summary, setKnowledgePoints, modelTrace, selected);
        List<Map<String, Object>> questionOrigins = new ArrayList<>();
        for (int index = 0; index < selected.size(); index++) {
            Map<String, Object> question = selected.get(index);
            Map<String, Object> origin = new LinkedHashMap<>();
            origin.put("questionItemId", draft.questionIdsByOrder().getOrDefault(index, ""));
            origin.put("origin", defaultString(question.get("origin"), "generated"));
            origin.put("sourceSetId", stringValue(question.get("sourceSetId")));
            origin.put("questionType", questionTypeValue(question));
            origin.put("knowledgePoints", castObjectList(question.get("knowledgePoints")));
            questionOrigins.add(origin);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("apiVersion", TARGETED_API_VERSION);
        result.put("setId", draft.setId());
        result.put("title", setTitle);
        result.put("courseName", courseName);
        result.put("courseId", courseId);
        result.put("source", actualSource);
        result.put("requestedSource", sourceMode);
        result.put("requestedCount", count);
        result.put("count", selected.size());
        result.put("insufficient", shortage > 0);
        result.put("shortage", shortage);
        result.put("insufficientReason", shortage > 0
                ? (StringUtils.hasText(degradeReason)
                        ? degradeReason
                        : "题库与生成合计只有 %d 题".formatted(selected.size()))
                : "");
        result.put("typeDistribution", typeDistribution);
        result.put("knowledgePoints", setKnowledgePoints);
        result.put("knowledgeValidation", knowledgeValidation);
        result.put("composition", Map.of(
                "bankMatched", bankMatched,
                "bankUsed", bankUsed,
                "generatedUsed", generatedUsed,
                "bankSetIds", selected.stream()
                        .filter(item -> "bank".equals(stringValue(item.get("origin"))))
                        .map(item -> stringValue(item.get("sourceSetId")))
                        .filter(StringUtils::hasText)
                        .distinct()
                        .toList()
        ));
        result.put("questionOrigins", questionOrigins);
        result.put("practice", Map.of(
                "createPracticeUrl", "/question-platform/practice",
                "body", Map.of("setId", draft.setId())
        ));
        result.put("modelTrace", modelTrace);
        if (!studyOrigin.isEmpty()) result.put("studyDay", studyOrigin);
        result.put("reused", false);
        return result;
    }

    private List<String> targetedKnowledgePoints(Map<String, Object> request) {
        List<String> points = new ArrayList<>();
        for (Object item : castObjectList(request.get("knowledgePoints"))) {
            String point = limitPlainText(stringValue(item), 60).trim();
            if (StringUtils.hasText(point) && !points.contains(point)) {
                points.add(point);
            }
        }
        if (points.isEmpty()) {
            // 兼容既有入口的 knowledgePoint 单值写法。
            String legacy = limitPlainText(defaultString(request.get("knowledgePoint"), ""), 60).trim();
            if (StringUtils.hasText(legacy)) {
                points.add(legacy);
            }
        }
        if (points.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "knowledgePoints 不能为空");
        }
        if (points.size() > MAX_TARGETED_KNOWLEDGE_POINTS) {
            throw new BusinessException(
                    ErrorCode.PARAMS_ERROR,
                    "knowledgePoints 最多 %d 个".formatted(MAX_TARGETED_KNOWLEDGE_POINTS)
            );
        }
        return points;
    }

    private List<String> targetedQuestionTypes(Map<String, Object> request) {
        List<String> types = new ArrayList<>();
        for (Object item : castObjectList(request.get("questionTypes"))) {
            String raw = stringValue(item).trim().toLowerCase(Locale.ROOT);
            if (!StringUtils.hasText(raw)) {
                continue;
            }
            if (!TARGETED_QUESTION_TYPE_ALIASES.contains(raw)) {
                throw new BusinessException(ErrorCode.PARAMS_ERROR, "暂不支持的题型：" + raw);
            }
            String type = normalizeAutoQuestionType(raw);
            if (!types.contains(type)) {
                types.add(type);
            }
        }
        return types;
    }

    private String targetedRequestHash(String courseName,
                                       String courseId,
                                       List<String> knowledgePoints,
                                       List<String> questionTypes,
                                       int count,
                                       String sourceMode,
                                       String title,
                                       String need,
                                       boolean strictCount) {
        return sha256(String.join("\n",
                courseName,
                courseId,
                String.join(",", knowledgePoints),
                String.join(",", questionTypes),
                Integer.toString(count),
                sourceMode,
                title,
                need,
                Boolean.toString(strictCount)
        ));
    }

    /**
     * 可验证知识点：课程知识图谱 → 前序登记 → 题库已有标签 → 模型判定。
     * 前三级命中都不消耗模型额度；只有全部落空才请模型复核。
     */
    private Map<String, Object> verifyTargetedKnowledgePoint(String userId, String courseName, String knowledgePoint) {
        String point = limitPlainText(stringValue(knowledgePoint), 60).trim();
        if (!StringUtils.hasText(point)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "知识点不能为空");
        }
        if (knowledgeExists(loadKnowledgeCatalog(courseName), point)) {
            return targetedKnowledgeValidation(point, true, "course_graph", "命中课程知识图谱");
        }
        Integer cached = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM subject_knowledge_point
                WHERE course_name = ? AND normalized_key = ?
                """, Integer.class, courseName, normalizeKnowledgePointKey(point));
        if (cached != null && cached > 0) {
            return targetedKnowledgeValidation(point, true, "subject_table", "已在前序验证中登记");
        }
        Integer bankTag = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM question_item qi
                JOIN question_set qs ON qs.set_id = qi.set_id
                WHERE qi.course_name = ?
                  AND qs.parse_status = 'parsed'
                  AND ((qs.scope = 'public') OR (qs.scope = 'mine' AND qs.user_id = ?))
                  AND qi.knowledge_points LIKE ?
                """, Integer.class, courseName, userId, "%" + point + "%");
        if (bankTag != null && bankTag > 0) {
            return targetedKnowledgeValidation(point, true, "bank_tag", "命中题库已有标签（%d 题）".formatted(bankTag));
        }
        if (!modelRouterService.personalQuestionModelConfigured()) {
            return targetedKnowledgeValidation(point, true, "unverified", "未配置模型，按题库标签宽松处理");
        }
        Map<String, Object> validation;
        try {
            validation = modelRouterService.validateKnowledgePoint(courseName, point);
        } catch (RuntimeException failure) {
            return targetedKnowledgeValidation(point, true, "unverified", "模型校验异常，按宽松处理");
        }
        boolean belongs = Boolean.TRUE.equals(validation.get("belongs"));
        String reason = defaultString(validation.get("reason"),
                belongs ? "模型判定属于本课程" : "模型判定不属于本课程");
        if (!belongs) {
            return targetedKnowledgeValidation(point, false, "model", reason);
        }
        String normalized = limitPlainText(defaultString(validation.get("normalizedKnowledgePoint"), point), 60);
        jdbcTemplate.update("""
                INSERT INTO subject_knowledge_point (course_name, knowledge_point, normalized_key, source, model_reason)
                VALUES (?, ?, ?, 'model', ?)
                ON DUPLICATE KEY UPDATE
                    knowledge_point = VALUES(knowledge_point),
                    source = VALUES(source),
                    model_reason = VALUES(model_reason)
                """, courseName, normalized, normalizeKnowledgePointKey(normalized), reason);
        return targetedKnowledgeValidation(normalized, true, "model", reason);
    }

    private Map<String, Object> targetedKnowledgeValidation(String point, boolean valid, String source, String reason) {
        Map<String, Object> validation = new LinkedHashMap<>();
        validation.put("knowledgePoint", point);
        validation.put("valid", valid);
        validation.put("source", source);
        validation.put("reason", reason);
        return validation;
    }

    /** 只复用当前账号可见（公开题集或本人题集）且可判分的题目，题型/知识点按请求过滤。 */
    private TargetedBankResult findTargetedBankQuestions(String userId,
                                                         String courseName,
                                                         List<String> knowledgePoints,
                                                         List<String> questionTypes,
                                                         int limit) {
        List<Object> params = new ArrayList<>();
        params.add(courseName);
        params.add(userId);
        params.add(userId);
        StringBuilder sql = new StringBuilder("""
                SELECT qi.question_item_id questionItemId, qi.set_id setId, qi.content_hash contentHash,
                       qi.course_name courseName, qi.chapter_title chapterTitle, qi.question_type questionType,
                       qi.difficulty, qi.stem, qi.options_json optionsJson, qi.answer, qi.analysis,
                       qi.knowledge_points knowledgePoints, qi.image_urls imageUrls
                FROM question_item qi
                JOIN question_set qs ON qs.set_id = qi.set_id
                WHERE qi.course_name = ?
                  AND qs.parse_status = 'parsed'
                  AND ((qs.scope = 'public' AND (qs.user_id IS NULL OR qs.user_id = ?))
                       OR (qs.scope = 'mine' AND qs.user_id = ?))
                """);
        if (!questionTypes.isEmpty()) {
            sql.append(" AND qi.question_type IN (").append(placeholders(questionTypes.size())).append(')');
            params.addAll(questionTypes);
        }
        if (!knowledgePoints.isEmpty()) {
            sql.append(" AND (");
            for (int index = 0; index < knowledgePoints.size(); index++) {
                if (index > 0) {
                    sql.append(" OR ");
                }
                sql.append("qi.knowledge_points LIKE ? OR qi.stem LIKE ? OR qi.analysis LIKE ?");
                String like = "%" + knowledgePoints.get(index).replace("%", "").replace("_", "") + "%";
                params.add(like);
                params.add(like);
                params.add(like);
            }
            sql.append(')');
        }
        sql.append(" ORDER BY qi.update_time DESC LIMIT ?");
        params.add(Math.max(limit * 6, 24));
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), params.toArray());
        List<Map<String, Object>> usable = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        int matched = 0;
        for (Map<String, Object> row : rows) {
            Map<String, Object> question = new LinkedHashMap<>(normalizeQuestionRow(row));
            String stem = stringValue(question.get("stem"));
            String answer = stringValue(question.get("answer"));
            if (!StringUtils.hasText(stem) || !StringUtils.hasText(answer)) {
                continue;
            }
            String contentHash = stringValue(question.get("contentHash"));
            String dedupeKey = StringUtils.hasText(contentHash) ? contentHash : normalizeQuestionText(stem);
            if (!seen.add(dedupeKey)) {
                continue;
            }
            matched++;
            if (usable.size() >= limit) {
                continue;
            }
            question.put("origin", "bank");
            question.put("sourceSetId", stringValue(question.get("setId")));
            usable.add(question);
        }
        return new TargetedBankResult(matched, usable);
    }

    /**
     * 生成补齐新题：只接受真正的模型输出。模型降级到本地模板（provider 含 fallback 或 mock）
     * 会被当作“输出无效”记录下来，不能冒充模型新题。
     */
    private Map<String, Object> generateTargetedQuestions(String courseName,
                                                          List<String> knowledgePoints,
                                                          List<String> questionTypes,
                                                          String need,
                                                          int shortage) {
        String prompt = """
                科目：%s
                薄弱知识点：%s
                需要题数：%d
                题目类型要求：%s
                用户补充需求：%s
                要求：只围绕上面列出的知识点命题，每题都要有可判分的标准答案与解析。
                """.formatted(
                courseName,
                String.join("、", knowledgePoints),
                shortage,
                questionTypes.isEmpty()
                        ? "混合（single/multiple/judge/fill/subjective）"
                        : String.join("、", questionTypes),
                StringUtils.hasText(need) ? need : "结合画像薄弱点，突出概念辨析与迁移应用"
        );
        List<Map<String, Object>> raw;
        try {
            raw = modelRouterService.generatePersonalQuestions(courseName, prompt, List.of(), List.of());
        } catch (RuntimeException failure) {
            log.warn("Targeted personal set generation failed, course={}: {}", courseName, failure.getMessage());
            return Map.of("questions", List.of(), "provider", "", "reason", "模型调用失败，无法生成新题");
        }
        List<Map<String, Object>> usable = new ArrayList<>();
        Set<String> providers = new LinkedHashSet<>();
        Set<String> seen = new LinkedHashSet<>();
        int invalidCount = 0;
        int filteredCount = 0;
        for (Map<String, Object> question : raw) {
            if (question == null) {
                continue;
            }
            String stem = stringValue(question.get("stem"));
            String answer = stringValue(question.get("answer"));
            String provider = stringValue(question.get("provider"));
            String type = normalizeAutoQuestionType(question.get("type"));
            if (!StringUtils.hasText(stem) || !StringUtils.hasText(answer)) {
                invalidCount++;
                continue;
            }
            if (isFallbackProvider(provider)) {
                invalidCount++;
                continue;
            }
            if (!questionTypes.isEmpty() && !questionTypes.contains(type)) {
                filteredCount++;
                continue;
            }
            if (!seen.add(normalizeQuestionText(stem))) {
                continue;
            }
            Map<String, Object> normalized = new LinkedHashMap<>(question);
            normalized.put("type", type);
            normalized.put("origin", "generated");
            normalized.put("sourceSetId", null);
            normalized.putIfAbsent("options", List.of());
            normalized.putIfAbsent("analysis", "");
            normalized.putIfAbsent("knowledgePoints", knowledgePoints);
            providers.add(provider);
            usable.add(normalized);
            if (usable.size() >= shortage) {
                break;
            }
        }
        String reason = "";
        if (usable.isEmpty()) {
            if (raw.isEmpty()) {
                reason = "模型本次未返回任何题目";
            } else if (invalidCount > 0) {
                reason = "模型输出无效：%d 题缺少题干/答案或降级为本地模板".formatted(invalidCount);
            } else {
                reason = "模型返回的题型不在要求范围内（已过滤 %d 题）".formatted(filteredCount);
            }
        } else if (usable.size() < shortage) {
            reason = "模型本次生成 %d 题，不足 %d 题".formatted(usable.size(), shortage);
        }
        Map<String, Object> generated = new LinkedHashMap<>();
        generated.put("questions", usable);
        generated.put("provider", String.join(",", providers));
        generated.put("reason", reason);
        return generated;
    }

    private boolean isFallbackProvider(String provider) {
        String value = provider == null ? "" : provider.trim().toLowerCase(Locale.ROOT);
        return !StringUtils.hasText(value) || value.contains("fallback") || value.startsWith("mock");
    }

    private TargetedSetDraft createTargetedQuestionSet(String userId,
                                                       String courseName,
                                                       String title,
                                                       String summary,
                                                       List<String> knowledgePoints,
                                                       Map<String, Object> modelTrace,
                                                       List<Map<String, Object>> questions) {
        String setId = generateId("SET");
        Runnable insert = () -> {
            jdbcTemplate.update("""
                    INSERT INTO question_set
                        (set_id, user_id, course_name, title, set_type, scope, difficulty, question_count,
                         knowledge_points, summary, source_name, model_trace,
                         parse_status, parse_message, parse_completed_time)
                    VALUES (?, ?, ?, ?, 'generated', 'mine', '个性化', ?, ?, ?, '定向组卷', ?,
                            'parsed', ?, CURRENT_TIMESTAMP)
                    """,
                    setId,
                    userId,
                    courseName,
                    title,
                    questions.size(),
                    toJson(knowledgePoints),
                    summary,
                    toJson(modelTrace),
                    "按画像薄弱点定向组卷，仅本人可见"
            );
            int displayOrder = 0;
            for (Map<String, Object> question : questions) {
                insertQuestionFromModel(
                        setId,
                        null,
                        userId,
                        courseName,
                        "bank".equals(stringValue(question.get("origin"))) ? "bank_reuse" : "generated",
                        question,
                        displayOrder
                );
                displayOrder++;
            }
        };
        if (submissionTransactions == null) {
            insert.run();
        } else {
            submissionTransactions.execute(status -> {
                insert.run();
                return true;
            });
        }
        collectSet(setId, userId, "generated");
        refreshQuestionCount(setId);
        Map<Integer, String> questionIdsByOrder = new LinkedHashMap<>();
        for (Map<String, Object> row : jdbcTemplate.queryForList("""
                SELECT question_item_id questionItemId, display_order displayOrder
                FROM question_item WHERE set_id = ?
                """, setId)) {
            questionIdsByOrder.put(parseInt(row.get("displayOrder"), 0), stringValue(row.get("questionItemId")));
        }
        return new TargetedSetDraft(setId, questionIdsByOrder);
    }

    private Map<String, Object> findTargetedRequest(String userId, String idempotencyKey) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT request_hash requestHash, set_id setId, status status, response_json responseJson,
                       TIMESTAMPDIFF(SECOND, update_time, NOW()) idleSeconds
                FROM question_set_request
                WHERE user_id = ? AND idempotency_key = ?
                """, userId, idempotencyKey);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void assertSameTargetedRequest(Map<String, Object> existing, String requestHash) {
        String storedHash = stringValue(existing.get("requestHash"));
        if (StringUtils.hasText(storedHash) && !storedHash.equals(requestHash)) {
            throw new BusinessException(
                    ErrorCode.PERSONAL_SET_REQUEST_CONFLICT,
                    "该 idempotencyKey 已用于不同的请求参数，请更换幂等键"
            );
        }
    }

    /** 抢占幂等键：插入成功或接管过期占位返回 true；已有结果/正在处理返回 false。 */
    private boolean claimTargetedRequest(String userId, String idempotencyKey, String requestHash) {
        try {
            jdbcTemplate.update("""
                    INSERT INTO question_set_request (user_id, idempotency_key, request_hash, status)
                    VALUES (?, ?, ?, 'pending')
                    """, userId, idempotencyKey, requestHash);
            return true;
        } catch (DuplicateKeyException duplicate) {
            Map<String, Object> existing = findTargetedRequest(userId, idempotencyKey);
            if (existing == null) {
                throw new BusinessException(ErrorCode.OPERATION_ERROR, "幂等键状态异常，请稍后重试");
            }
            assertSameTargetedRequest(existing, requestHash);
            if (REQUEST_STATUS_SUCCEEDED.equals(stringValue(existing.get("status")))) {
                return false;
            }
            if (parseInt(existing.get("idleSeconds"), 0) < REQUEST_PENDING_TIMEOUT_SECONDS) {
                return false;
            }
            int takeover = jdbcTemplate.update("""
                    UPDATE question_set_request
                    SET request_hash = ?, set_id = '', response_json = NULL, status = 'pending', update_time = NOW()
                    WHERE user_id = ? AND idempotency_key = ? AND status = 'pending'
                      AND update_time < NOW() - INTERVAL %d SECOND
                    """.formatted(REQUEST_PENDING_TIMEOUT_SECONDS), requestHash, userId, idempotencyKey);
            return takeover > 0;
        }
    }

    /**
     * 并发/连续确认：短暂等待首个请求完成并复用同一结果，避免重复组卷与重复扣额度。
     */
    private Map<String, Object> awaitTargetedRequest(String userId, String idempotencyKey, String requestHash) {
        for (int attempt = 0; attempt < REQUEST_REUSE_POLL_ATTEMPTS; attempt++) {
            Map<String, Object> existing = findTargetedRequest(userId, idempotencyKey);
            if (existing != null) {
                assertSameTargetedRequest(existing, requestHash);
                if (REQUEST_STATUS_SUCCEEDED.equals(stringValue(existing.get("status")))) {
                    return reuseTargetedRequest(userId, existing);
                }
            }
            try {
                Thread.sleep(REQUEST_REUSE_POLL_MILLIS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        Map<String, Object> existing = findTargetedRequest(userId, idempotencyKey);
        if (existing != null && REQUEST_STATUS_SUCCEEDED.equals(stringValue(existing.get("status")))) {
            return reuseTargetedRequest(userId, existing);
        }
        throw new BusinessException(
                ErrorCode.OPERATION_ERROR,
                "相同 idempotencyKey 的组卷请求仍在处理中，请稍后重试"
        );
    }

    private Map<String, Object> reuseTargetedRequest(String userId, Map<String, Object> existing) {
        Map<String, Object> result = new LinkedHashMap<>(parseJsonMap(stringValue(existing.get("responseJson"))));
        if (result.isEmpty() && StringUtils.hasText(stringValue(existing.get("setId")))) {
            result = new LinkedHashMap<>(getQuestionSetDetail(stringValue(existing.get("setId")), userId));
        }
        result.put("reused", true);
        return result;
    }

    private void completeTargetedRequest(String userId,
                                         String idempotencyKey,
                                         String setId,
                                         Map<String, Object> result) {
        jdbcTemplate.update("""
                UPDATE question_set_request
                SET status = 'succeeded', set_id = ?, response_json = ?, update_time = NOW()
                WHERE user_id = ? AND idempotency_key = ? AND status = 'pending'
                """, setId, toJson(result), userId, idempotencyKey);
    }

    private void releaseTargetedRequest(String userId, String idempotencyKey) {
        jdbcTemplate.update("""
                DELETE FROM question_set_request
                WHERE user_id = ? AND idempotency_key = ? AND status = 'pending'
                """, userId, idempotencyKey);
    }

    private Map<String, Object> parseJsonMap(String json) {
        if (!StringUtils.hasText(json)) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() { });
        } catch (JsonProcessingException ignored) {
            return Map.of();
        }
    }

    private record TargetedBankResult(int matched, List<Map<String, Object>> questions) {
    }

    private record TargetedSetDraft(String setId, Map<Integer, String> questionIdsByOrder) {
    }

    @Override
    public List<Map<String, Object>> listPracticeSessions(String userId) {
        return jdbcTemplate.queryForList("""
                SELECT session_id sessionId, course_name courseName, title, status, total_score totalScore,
                       create_time createTime, update_time updateTime
                FROM practice_session
                WHERE user_id = ?
                ORDER BY update_time DESC
                """, userId);
    }

    @Override
    @Transactional
    public Map<String, Object> createPractice(String userId, Map<String, Object> payload) {
        String selectedSetId = stringValue(payload.get("setId"));
        if (StringUtils.hasText(selectedSetId)) {
            if (!canUseSetForPractice(selectedSetId, userId)) {
                throw new BusinessException(ErrorCode.NO_AUTH_ERROR.getCode(), "只能选择已收藏题集或我的个性化资源");
            }
            Map<String, Object> set = getQuestionSetDetail(selectedSetId, userId);
            List<Map<String, Object>> questions = castList(set.get("questions"));
            if (questions.isEmpty()) {
                throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "该题集下暂无题目，不能创建测验");
            }
            String courseName = defaultString(set.get("courseName"), "计算机网络");
            String title = defaultString(payload.get("title"), stringValue(set.get("title")));
            Map<String, Double> scoreAllocation = allocatePracticeScoresLocally(questions);
            String sessionId = generateId("PRAC");
            List<String> questionIds = questions.stream().map(item -> stringValue(item.get("questionItemId"))).toList();
            jdbcTemplate.update("""
                    INSERT INTO practice_session
                        (session_id, user_id, course_name, title, purpose, source_mode, knowledge_points, question_ids, status, model_trace)
                    VALUES (?, ?, ?, ?, ?, 'selected_set', ?, ?, 'not_started', ?)
                    """,
                    sessionId,
                    userId,
                    courseName,
                    title,
                    stringValue(set.get("title")),
                    toJson(set.getOrDefault("knowledgePoints", List.of())),
                    toJson(questionIds),
                    toJson(Map.of(
                            "setId", selectedSetId,
                            "setTitle", set.get("title"),
                            "scoreAllocation", scoreAllocation,
                            "scoreMode", "local_even"
                    ))
            );
            return getPractice(userId, sessionId);
        }
        String courseName = defaultString(payload.get("courseName"), "计算机网络");
        String purpose = defaultString(payload.get("purpose"), "每日小练");
        String knowledge = defaultString(payload.get("knowledgePoint"), "");
        int count = parseInt(payload.get("count"), 5);
        List<Map<String, Object>> questions = findPracticeQuestions(courseName, knowledge, count, userId);
        if (questions.isEmpty()) {
            Map<String, Object> generated = generatePersonalSet(userId, Map.of(
                    "courseName", courseName,
                    "need", purpose,
                    "title", purpose
            ));
            questions = castList(generated.get("questions")).stream().limit(count).toList();
        }
        String sessionId = generateId("PRAC");
        List<String> questionIds = questions.stream().map(item -> stringValue(item.get("questionItemId"))).toList();
        jdbcTemplate.update("""
                INSERT INTO practice_session
                    (session_id, user_id, course_name, title, purpose, source_mode, knowledge_points, question_ids)
                VALUES (?, ?, ?, ?, ?, 'hybrid', ?, ?)
                """,
                sessionId,
                userId,
                courseName,
                purpose,
                purpose,
                toJson(StringUtils.hasText(knowledge) ? List.of(knowledge) : List.of()),
                toJson(questionIds)
        );
        return getPractice(userId, sessionId);
    }

    @Override
    public Map<String, Object> getPractice(String userId, String sessionId) {
        List<Map<String, Object>> sessions = jdbcTemplate.queryForList("""
                SELECT session_id sessionId, user_id userId, course_name courseName, title, purpose, source_mode sourceMode,
                       knowledge_points knowledgePoints, question_ids questionIds, status, total_score totalScore, model_trace modelTrace,
                       create_time createTime, update_time updateTime
                FROM practice_session
                WHERE session_id = ? AND user_id = ?
                """, sessionId, userId);
        if (sessions.isEmpty()) {
            // 不存在与无权限使用同一提示，避免泄露其他账号的测验是否存在。
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "测验不存在或无权访问");
        }
        Map<String, Object> session = sessions.get(0);
        List<String> questionIds = parseJsonList(stringValue(session.get("questionIds")));
        List<Map<String, Object>> questions = questionIds.isEmpty()
                ? List.of()
                : jdbcTemplate.queryForList("""
                        SELECT question_item_id questionItemId, content_hash contentHash, question_no questionNo, section_key sectionKey,
                               set_id setId, material_id materialId, course_name courseName,
                               chapter_title chapterTitle, question_type questionType, difficulty, stem, options_json optionsJson,
                               answer, analysis, knowledge_points knowledgePoints, image_urls imageUrls
                        FROM question_item
                        WHERE question_item_id IN (%s)
                        """.formatted(placeholders(questionIds.size())), questionIds.toArray())
                .stream().map(this::normalizeQuestionRow).toList();
        Map<String, Double> scoreAllocation = extractScoreAllocation(session);
        List<Map<String, Object>> orderedQuestions = new ArrayList<>(questions);
        orderedQuestions.sort((left, right) ->
                Integer.compare(
                        questionIds.indexOf(stringValue(left.get("questionItemId"))),
                        questionIds.indexOf(stringValue(right.get("questionItemId")))
                )
        );
        orderedQuestions = orderedQuestions.stream().map(question -> {
            Map<String, Object> data = new LinkedHashMap<>(question);
            data.put("questionScore", scoreAllocation.getOrDefault(stringValue(question.get("questionItemId")), 0.0));
            return data;
        }).toList();
        session.put("scoreAllocation", scoreAllocation);
        session.put("questions", orderedQuestions);
        var setIds = orderedQuestions.stream().map(question -> stringValue(question.get("setId"))).distinct().toList();
        if (setIds.size() == 1) {
            var studyDay = studyDayOrigin(userId, setIds.get(0));
            if (!studyDay.isEmpty()) session.put("studyDay", studyDay);
        }
        session.put("answers", jdbcTemplate.queryForList("""
                SELECT answer_id answerId, session_id sessionId, question_item_id questionItemId, user_answer userAnswer,
                       is_correct isCorrect, score, judge_comment judgeComment, judge_source judgeSource,
                       imported_to_mistake importedToMistake
                FROM practice_answer WHERE session_id = ? AND user_id = ?
                """, sessionId, userId));
        return session;
    }

    private Map<String, Object> studyDayOrigin(String userId, String setId) {
        String trace = jdbcTemplate.query("""
                SELECT model_trace FROM question_set WHERE set_id = ? AND user_id = ? AND scope = 'mine'
                """, (rs, row) -> rs.getString(1), setId, userId).stream().filter(Objects::nonNull).findFirst().orElse(null);
        if (trace == null) return Map.of();
        try {
            var node = objectMapper.readTree(trace).path("studyDay");
            if (node.isObject()) return objectMapper.convertValue(node, new TypeReference<>() {});
        } catch (Exception invalid) {
            log.debug("Study day metadata could not be read for set {}", setId);
        }
        return Map.of();
    }

    @Override
    public Map<String, Object> submitPractice(String userId, String sessionId, Map<String, Object> payload) {
        if (!StringUtils.hasText(userId)) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "请先登录");
        }
        if (!StringUtils.hasText(sessionId)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "测验ID不能为空");
        }
        Map<String, String> answers = castAnswerMap(payload == null ? null : payload.get("answers"));

        Map<String, Object> practice = getPractice(userId, sessionId);
        String previousStatus = practiceStatus(practice);
        // 首次成功提交后结果固定：重试同一请求直接复用既有成绩，不再重复判分。
        if (PRACTICE_STATUS_SUBMITTED.equals(previousStatus)) {
            return markPracticeResultReused(practice, true);
        }
        List<Map<String, Object>> questions = castList(practice.get("questions"));
        if (questions.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "本次测验没有可提交的题目，请重新创建测验");
        }
        List<String> unknownQuestionIds = new ArrayList<>();
        for (String answerQuestionId : answers.keySet()) {
            boolean known = questions.stream()
                    .anyMatch(question -> answerQuestionId.equals(stringValue(question.get("questionItemId"))));
            if (!known) {
                unknownQuestionIds.add(answerQuestionId);
            }
        }
        if (!unknownQuestionIds.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.PARAMS_ERROR,
                    "提交内容包含不属于本次测验的题目：" + limitPlainText(String.join("、", unknownQuestionIds), 120)
            );
        }

        // 先用一次条件更新抢占提交权：并发/重复请求不会重复判分，也不在模型调用期间持有数据库锁。
        if (!claimPracticeSubmission(userId, sessionId)) {
            return awaitConcurrentSubmission(userId, sessionId);
        }

        List<JudgedPracticeAnswer> judgedAnswers = new ArrayList<>();
        try {
            for (Map<String, Object> question : questions) {
                String questionId = stringValue(question.get("questionItemId"));
                judgedAnswers.add(judgePracticeAnswer(question, answers.getOrDefault(questionId, "")));
            }
        } catch (RuntimeException exception) {
            // 评分属于系统失败：回退提交状态、不保存任何成绩，用户可原样重试。
            releasePracticeSubmission(userId, sessionId, previousStatus);
            log.warn("Practice submission judging failed, session={}: {}",
                    sessionId, exception.getMessage());
            throw new BusinessException(
                    ErrorCode.SYSTEM_ERROR.getCode(),
                    "主观题自动评分服务暂时不可用，本次提交未保存，请稍后重试"
            );
        }

        BigDecimal total = BigDecimal.ZERO;
        for (JudgedPracticeAnswer judgedAnswer : judgedAnswers) {
            total = total.add(judgedAnswer.score());
        }
        if (!persistPracticeSubmission(userId, sessionId, judgedAnswers, total)) {
            return awaitConcurrentSubmission(userId, sessionId);
        }
        return markPracticeResultReused(getPractice(userId, sessionId), false);
    }

    private Map<String, Object> markPracticeResultReused(Map<String, Object> practice, boolean reused) {
        Map<String, Object> result = new LinkedHashMap<>(practice);
        result.put("resultReused", reused);
        return result;
    }

    private String practiceStatus(Map<String, Object> practice) {
        String status = stringValue(practice.get("status"));
        return StringUtils.hasText(status) ? status : PRACTICE_STATUS_IN_PROGRESS;
    }

    private boolean claimPracticeSubmission(String userId, String sessionId) {
        int claimed = jdbcTemplate.update("""
                UPDATE practice_session
                SET status = 'judging'
                WHERE session_id = ? AND user_id = ?
                  AND (
                    status NOT IN ('submitted', 'judging')
                    OR (status = 'judging' AND update_time < NOW() - INTERVAL %d SECOND)
                  )
                """.formatted(PRACTICE_JUDGING_TIMEOUT_SECONDS), sessionId, userId);
        return claimed > 0;
    }

    private void releasePracticeSubmission(String userId, String sessionId, String previousStatus) {
        String restoreStatus = PRACTICE_STATUS_SUBMITTED.equals(previousStatus)
                || PRACTICE_STATUS_JUDGING.equals(previousStatus)
                || !StringUtils.hasText(previousStatus)
                ? PRACTICE_STATUS_IN_PROGRESS
                : previousStatus;
        jdbcTemplate.update("""
                UPDATE practice_session SET status = ?
                WHERE session_id = ? AND user_id = ? AND status = 'judging'
                """, restoreStatus, sessionId, userId);
    }

    /**
     * 已有请求在判分时短暂等待其结果，尽量让双击/重试拿到同一份成绩；超时则给出可理解的冲突提示。
     */
    private Map<String, Object> awaitConcurrentSubmission(String userId, String sessionId) {
        for (int attempt = 0; attempt < PRACTICE_SUBMISSION_POLL_ATTEMPTS; attempt++) {
            String status = currentPracticeStatus(userId, sessionId);
            if (PRACTICE_STATUS_SUBMITTED.equals(status)) {
                return markPracticeResultReused(getPractice(userId, sessionId), true);
            }
            if (!PRACTICE_STATUS_JUDGING.equals(status)) {
                throw new BusinessException(
                        ErrorCode.OPERATION_ERROR.getCode(),
                        "本次测验的提交状态已变化，请刷新后重试"
                );
            }
            try {
                Thread.sleep(PRACTICE_SUBMISSION_POLL_MILLIS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (PRACTICE_STATUS_SUBMITTED.equals(currentPracticeStatus(userId, sessionId))) {
            return markPracticeResultReused(getPractice(userId, sessionId), true);
        }
        throw new BusinessException(
                ErrorCode.OPERATION_ERROR.getCode(),
                "本次测验正在判分中，请稍后进入测验记录查看结果"
        );
    }

    private String currentPracticeStatus(String userId, String sessionId) {
        List<String> statuses = jdbcTemplate.queryForList(
                "SELECT status FROM practice_session WHERE session_id = ? AND user_id = ?",
                String.class,
                sessionId,
                userId
        );
        if (statuses.isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "测验不存在或无权访问");
        }
        return stringValue(statuses.get(0));
    }

    private JudgedPracticeAnswer judgePracticeAnswer(Map<String, Object> question, String userAnswer) {
        String questionId = stringValue(question.get("questionItemId"));
        Map<String, Object> judge = judgeQuestion(question, userAnswer);
        if (judge == null || judge.get("score") == null) {
            throw new IllegalStateException("判分未返回有效分数");
        }
        String provider = stringValue(judge.get("provider"));
        if (provider.endsWith("-fallback")) {
            // 模型调用失败后由本地启发式临时给出的分数不能当作正常成绩保存。
            throw new IllegalStateException("主观题判分降级为本地粗评：" + provider);
        }
        double fullScore = parseDouble(question.get("questionScore"), 0);
        double scorePercent = parseDouble(judge.get("score"), 0);
        BigDecimal score = BigDecimal.valueOf(round1(fullScore * scorePercent / 100.0));
        String judgeSource = !StringUtils.hasText(provider) ? "rule"
                : provider.startsWith("mock") ? "mock" : "model";
        return new JudgedPracticeAnswer(
                questionId,
                stringValue(userAnswer),
                Boolean.TRUE.equals(judge.get("isCorrect")),
                score,
                stringValue(judge.get("comment")),
                toJson(judge),
                judgeSource
        );
    }

    private boolean persistPracticeSubmission(String userId,
                                              String sessionId,
                                              List<JudgedPracticeAnswer> judgedAnswers,
                                              BigDecimal total) {
        if (submissionTransactions == null) {
            // 单元测试等无事务管理器的场景：只做单表写入，事务性由真实数据库测试覆盖。
            writePracticeAnswers(userId, sessionId, judgedAnswers);
            return finalizePracticeSession(userId, sessionId, total);
        }
        Boolean finalized = submissionTransactions.execute(status -> {
            writePracticeAnswers(userId, sessionId, judgedAnswers);
            if (!finalizePracticeSession(userId, sessionId, total)) {
                status.setRollbackOnly();
                return false;
            }
            return true;
        });
        return Boolean.TRUE.equals(finalized);
    }

    private void writePracticeAnswers(String userId, String sessionId, List<JudgedPracticeAnswer> judgedAnswers) {
        for (JudgedPracticeAnswer judgedAnswer : judgedAnswers) {
            jdbcTemplate.update("""
                    INSERT INTO practice_answer
                        (answer_id, session_id, question_item_id, user_id, user_answer, is_correct, score,
                         judge_comment, model_output, judge_source)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON DUPLICATE KEY UPDATE user_answer = VALUES(user_answer), is_correct = VALUES(is_correct),
                        score = VALUES(score), judge_comment = VALUES(judge_comment),
                        model_output = VALUES(model_output), judge_source = VALUES(judge_source)
                    """,
                    generateId("ANS"),
                    sessionId,
                    judgedAnswer.questionItemId(),
                    userId,
                    judgedAnswer.userAnswer(),
                    judgedAnswer.correct() ? 1 : 0,
                    judgedAnswer.score(),
                    judgedAnswer.comment(),
                    judgedAnswer.modelOutput(),
                    judgedAnswer.judgeSource()
            );
        }
    }

    private boolean finalizePracticeSession(String userId, String sessionId, BigDecimal total) {
        int updated = jdbcTemplate.update("""
                UPDATE practice_session SET status = 'submitted', total_score = ?
                WHERE session_id = ? AND user_id = ? AND status = 'judging'
                """, total, sessionId, userId);
        return updated > 0;
    }

    private record JudgedPracticeAnswer(String questionItemId,
                                        String userAnswer,
                                        boolean correct,
                                        BigDecimal score,
                                        String comment,
                                        String modelOutput,
                                        String judgeSource) {
    }

    @Override
    @Transactional
    public void deletePractice(String userId, String sessionId) {
        List<String> statuses = jdbcTemplate.queryForList(
                "SELECT status FROM practice_session WHERE session_id = ? AND user_id = ?",
                String.class,
                sessionId,
                userId
        );
        if (statuses.isEmpty()) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR.getCode(), "只能删除自己的测验");
        }
        if (PRACTICE_STATUS_JUDGING.equals(stringValue(statuses.get(0)))) {
            throw new BusinessException(
                    ErrorCode.OPERATION_ERROR.getCode(),
                    "本次测验正在判分中，请稍后再删除"
            );
        }
        jdbcTemplate.update("DELETE FROM practice_answer WHERE session_id = ? AND user_id = ?", sessionId, userId);
        jdbcTemplate.update("DELETE FROM practice_session WHERE session_id = ? AND user_id = ?", sessionId, userId);
    }

    @Override
    @Transactional
    public Map<String, Object> importPracticeAnswerToMistake(String userId, String answerId) {
        if (!StringUtils.hasText(userId)) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "请先登录");
        }
        if (!StringUtils.hasText(answerId)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "答题记录ID不能为空");
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT a.answer_id answerId, a.question_item_id questionItemId, a.user_answer userAnswer,
                       a.imported_to_mistake importedToMistake,
                       q.stem, q.question_type questionType, q.options_json optionsJson,
                       q.answer, q.analysis, q.knowledge_points knowledgePoints
                FROM practice_answer a
                JOIN question_item q ON q.question_item_id = a.question_item_id
                WHERE a.answer_id = ? AND a.user_id = ?
                """, answerId, userId);
        if (rows.isEmpty()) {
            // 不存在与无权限返回同一提示，避免暴露他人答题记录是否存在。
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "答题记录不存在或无权访问");
        }
        Map<String, Object> answer = rows.get(0);
        String existingMistakeId = findMistakeIdByAnswer(userId, answerId);
        if (StringUtils.hasText(existingMistakeId)) {
            markAnswerImportedToMistake(userId, answerId);
            return mistakeImportResult(answerId, existingMistakeId, true);
        }
        if (parseInt(answer.get("importedToMistake"), 0) == 1) {
            // 历史数据：已标记导入但没有来源关联。保持原样，既不重复插入错题也不伪造来源关联。
            return mistakeImportResult(answerId, null, true);
        }

        List<String> points = parseJsonList(stringValue(answer.get("knowledgePoints")));
        // 同一用户同一答题记录只能有一条错题：由 (user_id, source_answer_id) 唯一键兜底，重复请求退化为无操作更新。
        jdbcTemplate.update("""
                INSERT INTO mistake_record
                    (mistake_id, user_id, record_date, knowledge_point, error_point, question, answer, analysis,
                     images, source_type, source_answer_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, '[]', 'practice_import', ?)
                ON DUPLICATE KEY UPDATE mistake_id = mistake_id
                """,
                generateId("MIST"),
                userId,
                LocalDate.now(),
                points.isEmpty() ? "计算机网络" : points.get(0),
                "练习判分后导入",
				formatImportedMistakeQuestion(
						stringValue(answer.get("stem")),
						stringValue(answer.get("optionsJson"))
				),
				formatImportedMistakeAnswer(
						stringValue(answer.get("answer")),
						stringValue(answer.get("optionsJson"))
				),
                stringValue(answer.get("analysis")),
                answerId
        );
        String mistakeId = findMistakeIdByAnswerForUpdate(userId, answerId);
        if (!StringUtils.hasText(mistakeId)) {
            // 理论上不会发生；一旦发生必须整体回滚，不能留下“已导入但没有错题”的状态。
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "错题保存失败，请稍后重试");
        }
        markAnswerImportedToMistake(userId, answerId);
        return mistakeImportResult(answerId, mistakeId, false);
    }

    private String findMistakeIdByAnswer(String userId, String answerId) {
        List<String> mistakeIds = jdbcTemplate.queryForList("""
                SELECT mistake_id FROM mistake_record WHERE user_id = ? AND source_answer_id = ?
                """, String.class, userId, answerId);
        return mistakeIds.isEmpty() ? null : mistakeIds.get(0);
    }

    /**
     * 并发重复导入时，另一请求写入的错题可能刚刚提交，普通快照读看不到；
     * 这里用加锁读（当前读）取回同一条记录，保证所有重复请求返回同一个 mistakeId。
     */
    private String findMistakeIdByAnswerForUpdate(String userId, String answerId) {
        List<String> mistakeIds = jdbcTemplate.queryForList("""
                SELECT mistake_id FROM mistake_record WHERE user_id = ? AND source_answer_id = ? FOR UPDATE
                """, String.class, userId, answerId);
        return mistakeIds.isEmpty() ? null : mistakeIds.get(0);
    }

    private void markAnswerImportedToMistake(String userId, String answerId) {
        jdbcTemplate.update("""
                UPDATE practice_answer SET imported_to_mistake = 1 WHERE answer_id = ? AND user_id = ?
                """, answerId, userId);
    }

    private Map<String, Object> mistakeImportResult(String answerId, String mistakeId, boolean alreadyImported) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("answerId", answerId);
        result.put("imported", true);
        result.put("alreadyImported", alreadyImported);
        result.put("mistakeId", mistakeId);
        return result;
    }

	private String formatImportedMistakeQuestion(String stem, String optionsJson) {
		List<String> options = parseJsonList(optionsJson).stream()
				.map(String::trim)
				.filter(StringUtils::hasText)
				.toList();
		if (options.isEmpty()) {
			return stem;
		}
		String normalizedStem = stringValue(stem).replaceAll("\\s+", "");
		String normalizedFirstOption = options.get(0).replaceAll("\\s+", "");
		if (normalizedStem.contains(normalizedFirstOption)) {
			return stem;
		}
		return stringValue(stem).strip() + "\n" + String.join("\n", options);
	}

	private String formatImportedMistakeAnswer(String rawAnswer, String optionsJson) {
		List<String> options = parseJsonList(optionsJson);
		if (!StringUtils.hasText(rawAnswer) || options.isEmpty()) {
			return rawAnswer;
		}
		Map<Character, String> optionTexts = new LinkedHashMap<>();
		Pattern optionPattern = Pattern.compile("^([A-Ha-h])\\s*[.．、):：]?\\s*(.+)$");
		for (String option : options) {
			Matcher matcher = optionPattern.matcher(option.trim());
			if (matcher.matches()) {
				optionTexts.put(Character.toUpperCase(matcher.group(1).charAt(0)), matcher.group(2).trim());
			}
		}
		String normalizedLabels = normalizeMultipleChoiceAnswer(rawAnswer);
		if (!normalizedLabels.matches("^[a-h]+$")) {
			return rawAnswer;
		}
		List<String> expandedAnswers = normalizedLabels.chars()
				.mapToObj(value -> Character.toUpperCase((char) value))
				.filter(optionTexts::containsKey)
				.map(label -> label + "：" + optionTexts.get(label))
				.toList();
		return expandedAnswers.size() == normalizedLabels.length()
				? String.join("\n", expandedAnswers)
				: rawAnswer;
	}

    private Map<String, Object> ensureSubjectKnowledgePoint(String courseName, String knowledgePoint) {
        if (!StringUtils.hasText(knowledgePoint)) {
            return Map.of("valid", true, "source", "empty", "knowledgePoint", "");
        }
        String normalizedKey = normalizeKnowledgePointKey(knowledgePoint);
        Integer exists = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM subject_knowledge_point
                WHERE course_name = ? AND normalized_key = ?
                """, Integer.class, courseName, normalizedKey);
        if (exists != null && exists > 0) {
            return Map.of(
                    "valid", true,
                    "source", "subject_table",
                    "knowledgePoint", knowledgePoint
            );
        }

        Map<String, Object> validation = modelRouterService.validateKnowledgePoint(courseName, knowledgePoint);
        boolean belongs = Boolean.TRUE.equals(validation.get("belongs"));
        String normalizedName = defaultString(validation.get("normalizedKnowledgePoint"), knowledgePoint);
        String reason = defaultString(validation.get("reason"), "模型判断该知识点不属于当前科目");
        if (!belongs) {
            throw new BusinessException(
                    ErrorCode.PARAMS_ERROR.getCode(),
                    "该知识点不属于当前科目，请修改后再生成：" + knowledgePoint + "。原因：" + reason
            );
        }
        jdbcTemplate.update("""
                INSERT INTO subject_knowledge_point (course_name, knowledge_point, normalized_key, source, model_reason)
                VALUES (?, ?, ?, 'model', ?)
                ON DUPLICATE KEY UPDATE
                    knowledge_point = VALUES(knowledge_point),
                    source = VALUES(source),
                    model_reason = VALUES(model_reason)
                """, courseName, normalizedName, normalizeKnowledgePointKey(normalizedName), reason);
        return Map.of(
                "valid", true,
                "source", "model",
                "knowledgePoint", normalizedName,
                "reason", reason
        );
    }

    private String normalizeKnowledgePointKey(String value) {
        return stringValue(value)
                .trim()
                .toLowerCase()
                .replaceAll("[\\s\\u3000]+", "")
                .replaceAll("[，,。.;；:：、()（）\\[\\]【】<>《》]", "");
    }

    private boolean knowledgeExists(List<Map<String, Object>> catalog, String keyword) {
        String normalized = keyword == null ? "" : keyword.trim().toLowerCase();
        if (!StringUtils.hasText(normalized)) {
            return true;
        }
        for (Map<String, Object> point : catalog) {
            String name = stringValue(point.get("name")).toLowerCase();
            String chapter = stringValue(point.get("chapterTitle")).toLowerCase();
            String summary = stringValue(point.get("summary")).toLowerCase();
            if ((StringUtils.hasText(name) && (name.contains(normalized) || normalized.contains(name)))
                    || chapter.contains(normalized) || summary.contains(normalized)) {
                return true;
            }
        }
        return false;
    }

    private Map<String, Object> enforceQuestionType(Map<String, Object> question, String questionType) {
        if (!StringUtils.hasText(questionType) || "mixed".equals(questionType)) {
            return question;
        }
        Map<String, Object> next = new LinkedHashMap<>(question);
        next.put("type", questionType);
        if (List.of("single", "multiple").contains(questionType) && !(next.get("options") instanceof List<?> list && !list.isEmpty())) {
            next.put("options", List.of("A. 正确选项", "B. 干扰选项", "C. 干扰选项", "D. 干扰选项"));
        }
        if ("judge".equals(questionType)) {
            next.put("options", List.of("正确", "错误"));
        }
        return next;
    }

    private boolean canUseSetForPractice(String setId, String userId) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM question_set qs
                WHERE qs.set_id = ?
                  AND (
                    (qs.scope = 'mine' AND qs.user_id = ?)
                    OR EXISTS (
                        SELECT 1 FROM user_question_library uql
                        WHERE uql.user_id = ? AND uql.set_id = qs.set_id
                          AND uql.relation_type IN ('favorite', 'generated')
                    )
                  )
                """, Integer.class, setId, userId, userId);
        return count != null && count > 0;
    }

    private Map<String, Object> judgeQuestion(Map<String, Object> question, String userAnswer) {
        String type = defaultString(question.get("questionType"), stringValue(question.get("type")));
        String answer = stringValue(question.get("answer"));
        if (!StringUtils.hasText(userAnswer)) {
            return Map.of(
                    "score", 0,
                    "isCorrect", false,
                    "comment", "未作答，本题得 0 分。",
                    "analysis", stringValue(question.get("analysis"))
            );
        }
        if (!"subjective".equals(type)) {
            boolean correct = isObjectiveAnswerCorrect(question, userAnswer, answer);
            return Map.of(
                    "score", correct ? 100 : 0,
                    "isCorrect", correct,
                    "comment", correct ? "回答正确。" : "回答错误，请查看解析。",
                    "analysis", stringValue(question.get("analysis"))
            );
        }
        return modelRouterService.judgeSubjectiveQuestion(
                stringValue(question.get("stem")),
                answer,
                userAnswer,
                stringValue(question.get("analysis"))
        );
    }

    private List<Map<String, Object>> findPracticeQuestions(String courseName, String knowledge, int count, String userId) {
        List<Object> params = new ArrayList<>();
        StringBuilder sql = new StringBuilder("""
                SELECT question_item_id questionItemId, content_hash contentHash, question_no questionNo, section_key sectionKey,
                       set_id setId, material_id materialId, course_name courseName,
                       chapter_title chapterTitle, question_type questionType, difficulty, stem, options_json optionsJson,
                       answer, analysis, knowledge_points knowledgePoints, image_urls imageUrls
                FROM question_item
                WHERE course_name = ?
                  AND set_id IN (SELECT set_id FROM question_set
                      WHERE parse_status = 'parsed' AND
                          ((scope = 'public' AND user_id IS NULL) OR (scope = 'mine' AND user_id = ?)))
                """);
        params.add(courseName);
        params.add(userId);
        if (StringUtils.hasText(knowledge)) {
            sql.append(" AND (knowledge_points LIKE ? OR stem LIKE ? OR analysis LIKE ?)");
            String like = "%" + knowledge.trim() + "%";
            params.add(like);
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY update_time DESC LIMIT ?");
        params.add(Math.max(1, count));
        return jdbcTemplate.queryForList(sql.toString(), params.toArray()).stream().map(this::normalizeQuestionRow).toList();
    }

    private void insertQuestionFromModel(String setId, String materialId, String userId, String courseName, String sourceType, Map<String, Object> question) {
        insertQuestionFromModel(setId, materialId, userId, courseName, sourceType, question, 0);
    }

    private void insertQuestionFromModel(String setId, String materialId, String userId, String courseName, String sourceType,
                                         Map<String, Object> question, int displayOrder) {
        String questionId = generateId("Q");
        String questionType = questionTypeValue(question);
        List<String> knowledgeNames = resolveQuestionKnowledgeNames(question);
        String contentHash = questionContentHash(
                defaultString(question.get("stem"), ""),
                toJson(question.getOrDefault("options", List.of())),
                defaultString(question.get("answer"), "")
        );
        if (StringUtils.hasText(setId)) {
            Integer duplicateInSet = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM question_item WHERE set_id = ? AND content_hash = ?",
                    Integer.class,
                    setId,
                    contentHash
            );
            if (duplicateInSet != null && duplicateInSet > 0) {
                return;
            }
        }
        jdbcTemplate.update("""
                INSERT INTO question_item
                    (question_item_id, content_hash, display_order, question_no, section_key,
                     set_id, material_id, user_id, course_name, chapter_title, question_type, difficulty,
                     stem, options_json, answer, analysis, knowledge_points, image_urls, source_type, raw_json)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                questionId,
                contentHash,
                displayOrder,
                defaultString(question.get("questionNo"), ""),
                canonicalSectionKey(stringValue(question.get("sectionTitle")), questionType),
                setId,
                materialId,
                userId,
                courseName,
                defaultString(question.get("chapterTitle"), ""),
                questionType,
                defaultString(question.get("difficulty"), "中等"),
                defaultString(question.get("stem"), ""),
                toJson(question.getOrDefault("options", List.of())),
                defaultString(question.get("answer"), ""),
                defaultString(question.get("analysis"), ""),
                toJson(knowledgeNames),
                toJson(question.getOrDefault("imageUrls", List.of())),
                sourceType,
                toJson(question)
        );
        syncQuestionImages(questionId, materialId, question);
        // 私人题集不能流入全局知识题库，避免被其他用户的学习路径检索到。
        if (!StringUtils.hasText(userId)) {
            syncQuestionBank(questionId, contentHash, courseName, question, knowledgeNames);
        }
    }

    private void syncQuestionImages(String questionId, String fallbackMaterialId, Map<String, Object> question) {
        for (Map<String, Object> record : castList(question.get("imageRecords"))) {
            jdbcTemplate.update("""
                    INSERT INTO question_image
                        (image_id, question_item_id, material_id, image_url, caption, ocr_text)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """,
                    stringValue(record.get("imageId")),
                    questionId,
                    defaultString(record.get("materialId"), fallbackMaterialId),
                    stringValue(record.get("imageUrl")),
                    defaultString(record.get("caption"), "题目配图"),
                    defaultString(record.get("ocrText"), "")
            );
        }
    }

    private void syncQuestionBank(String questionId, String contentHash, String courseName, Map<String, Object> question, List<String> knowledgeNames) {
        jdbcTemplate.update("""
                INSERT INTO question_bank
                    (question_id, content_hash, course_name, course_version, chapter_no, chapter_title, question_type, difficulty,
                     question_text, answer, analysis, common_error_reason, suitable_for, raw_json)
                VALUES (?, ?, ?, 'v1', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    content_hash = VALUES(content_hash),
                    chapter_no = VALUES(chapter_no), chapter_title = VALUES(chapter_title),
                    question_type = VALUES(question_type), difficulty = VALUES(difficulty),
                    question_text = VALUES(question_text), answer = VALUES(answer), analysis = VALUES(analysis),
                    raw_json = VALUES(raw_json)
                """,
                questionId,
                contentHash,
                courseName,
                firstMatchedChapterNo(question),
                defaultString(question.get("chapterTitle"), firstMatchedChapterTitle(question)),
                questionTypeValue(question),
                defaultString(question.get("difficulty"), "中等"),
                defaultString(question.get("stem"), ""),
                defaultString(question.get("answer"), ""),
                defaultString(question.get("analysis"), ""),
                defaultString(question.get("commonErrorReason"), ""),
                toJson(List.of("公共题库", "管理员上传", "计算机网络")),
                toJson(question)
        );
        for (String knowledgeName : knowledgeNames) {
            if (!StringUtils.hasText(knowledgeName)) {
                continue;
            }
            jdbcTemplate.update("""
                    INSERT IGNORE INTO question_knowledge_mapping
                        (course_name, course_version, question_id, knowledge_point_name, mapping_confidence)
                    VALUES (?, 'v1', ?, ?, ?)
                    """,
                    courseName,
                    questionId,
                    knowledgeName,
                    confidenceForKnowledge(question, knowledgeName)
            );
        }
    }

    private List<String> resolveQuestionKnowledgeNames(Map<String, Object> question) {
        List<String> names = new ArrayList<>();
        for (Object matched : castObjectList(question.get("matchedKnowledgePoints"))) {
            if (matched instanceof Map<?, ?> map) {
                String name = stringValue(map.get("name"));
                if (StringUtils.hasText(name) && !names.contains(name)) {
                    names.add(name);
                }
            }
        }
        for (Object point : castObjectList(question.get("knowledgePoints"))) {
            String name = stringValue(point);
            if (StringUtils.hasText(name) && !names.contains(name)) {
                names.add(name);
            }
        }
        return names;
    }

    private Integer firstMatchedChapterNo(Map<String, Object> question) {
        for (Object matched : castObjectList(question.get("matchedKnowledgePoints"))) {
            if (matched instanceof Map<?, ?> map) {
                int chapterNo = parseInt(map.get("chapterNo"), -1);
                if (chapterNo >= 0) {
                    return chapterNo;
                }
            }
        }
        return null;
    }

    private String firstMatchedChapterTitle(Map<String, Object> question) {
        for (Object matched : castObjectList(question.get("matchedKnowledgePoints"))) {
            if (matched instanceof Map<?, ?> map) {
                String title = stringValue(map.get("chapterTitle"));
                if (StringUtils.hasText(title)) {
                    return title;
                }
            }
        }
        return "";
    }

    private BigDecimal confidenceForKnowledge(Map<String, Object> question, String knowledgeName) {
        for (Object matched : castObjectList(question.get("matchedKnowledgePoints"))) {
            if (matched instanceof Map<?, ?> map && knowledgeName.equals(stringValue(map.get("name")))) {
                try {
                    return BigDecimal.valueOf(Double.parseDouble(stringValue(map.get("confidence"))));
                } catch (Exception ignored) {
                    return BigDecimal.ONE;
                }
            }
        }
        return BigDecimal.ONE;
    }
    private void seedDemoDataIfEmpty() {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM question_set", Integer.class);
        if (count != null && count > 0) {
            return;
        }
        String materialId = generateId("MAT");
        jdbcTemplate.update("""
                INSERT INTO resource_material
                    (material_id, course_name, title, material_type, source_type, category, parse_status, parse_message)
                VALUES (?, '计算机网络', '计算机网络公共样例资料', 'pdf', 'seed', 'special', 'parsed', '系统初始化样例')
                """, materialId);
        String setId = generateId("SET");
        jdbcTemplate.update("""
                INSERT INTO question_set
                    (set_id, material_id, course_name, title, set_type, scope, difficulty, question_count, knowledge_points, summary, source_name)
                VALUES (?, ?, '计算机网络', '运输层 TCP 专项练习', 'special', 'public', '中等', 2, ?, '覆盖三次握手、可靠传输和拥塞控制。', '公共题库')
                """, setId, materialId, toJson(List.of("TCP", "运输层", "拥塞控制")));
        insertQuestionFromModel(setId, materialId, null, "计算机网络", "public", Map.of(
                "type", "single",
                "stem", "TCP 三次握手中，第二次握手报文通常携带哪些标志位？",
                "options", List.of("SYN", "ACK", "SYN 和 ACK", "FIN 和 ACK"),
                "answer", "SYN 和 ACK",
                "analysis", "服务器收到客户端 SYN 后，需要确认该 SYN，同时发送自己的 SYN。",
                "knowledgePoints", List.of("TCP", "三次握手"),
                "difficulty", "基础"
        ));
        insertQuestionFromModel(setId, materialId, null, "计算机网络", "public", Map.of(
                "type", "subjective",
                "stem", "简述慢启动和拥塞避免的窗口增长方式差异。",
                "options", List.of(),
                "answer", "慢启动按 RTT 指数增长，拥塞避免按 RTT 线性增长。",
                "analysis", "慢启动快速探测可用带宽，达到阈值后进入拥塞避免，以较慢速度增加窗口。",
                "knowledgePoints", List.of("TCP", "拥塞控制"),
                "difficulty", "中等"
        ));
    }

    private List<Map<String, Object>> loadKnowledgeCatalog(String courseName) {
        try {
            return jdbcTemplate.queryForList("""
                    SELECT knowledge_point_id pointId,
                           knowledge_point_id knowledgePointId,
                           course_name courseName,
                           course_version courseVersion,
                           chapter_no chapterNo,
                           chapter_title chapterTitle,
                           name,
                           summary
                    FROM course_knowledge_point
                    WHERE course_name = ?
                    ORDER BY chapter_no ASC, id ASC
                    """, courseName);
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private Map<String, Object> getSetBase(String setId) {
        return jdbcTemplate.queryForMap("""
                SELECT set_id setId, set_no setNo, material_id materialId, user_id userId, course_name courseName, title,
                       set_type setType, category_primary categoryPrimary, category_secondary categorySecondary,
                       scope, difficulty, question_count questionCount, knowledge_points knowledgePoints,
                       summary, export_formats exportFormats, source_name sourceName, parse_status parseStatus,
                       parse_message parseMessage, parse_completed_time parseCompletedTime,
                       create_time createTime, update_time updateTime
                FROM question_set
                WHERE set_id = ?
                """, setId);
    }

    private List<Map<String, Object>> listMaterialsBySet(String setId) {
        return jdbcTemplate.queryForList("""
                SELECT material_id materialId, set_id setId, course_name courseName, title, material_type materialType,
                       source_type sourceType, category, file_name fileName, file_path filePath, file_hash fileHash, file_url fileUrl,
                       file_role fileRole, display_order displayOrder, parse_status parseStatus, parse_message parseMessage,
                       raw_text rawText, create_time createTime, update_time updateTime
                FROM resource_material
                WHERE set_id = ?
                ORDER BY display_order ASC, create_time ASC
                """, setId);
    }

    private List<Map<String, Object>> listPublicMaterialsBySet(String setId) {
        return listMaterialsBySet(setId).stream().map(row -> {
            Map<String, Object> data = new LinkedHashMap<>(row);
            data.remove("filePath");
            data.remove("fileHash");
            data.remove("rawText");
            data.remove("parseMessage");
            return data;
        }).toList();
    }

    private void updateSetParseStatus(String setId, String status, String message) {
        jdbcTemplate.update("""
                UPDATE question_set
                SET parse_status = ?, parse_message = ?, parse_completed_time = NULL
                WHERE set_id = ?
                """, status, message, setId);
    }

    private void markSetParseFailedIfPresent(String setId, String message) {
        if (!questionSetExists(setId)) {
            return;
        }
        updateSetParseStatus(setId, "failed", message);
        jdbcTemplate.update("""
                UPDATE resource_material
                SET parse_status = 'failed', parse_message = ?
                WHERE set_id = ?
                """, message, setId);
    }

    private void ensureQuestionSetStillExists(String setId) {
        if (!questionSetExists(setId)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "题集已删除，后台解析已停止写入");
        }
    }

    private boolean questionSetExists(String setId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM question_set WHERE set_id = ?",
                Integer.class,
                setId
        );
        return count != null && count > 0;
    }

    private String inferFileRole(String fileName, int index) {
        String value = stringValue(fileName).toLowerCase();
        if (value.contains("无答案") || value.contains("不含答案") || value.contains("无解析")) {
            return "question";
        }
        if (value.contains("answer") || value.contains("analysis") || value.contains("仅答案")
                || value.contains("参考答案") || value.contains("答案解析") || value.contains("答案") || value.contains("解析")) {
            return "answer";
        }
        return index == 0 ? "question" : "mixed";
    }

    private void repairLegacyMaterialRoles(List<Map<String, Object>> materials) {
        for (Map<String, Object> material : materials) {
            String fileName = stringValue(material.get("fileName")).toLowerCase();
            String currentRole = stringValue(material.get("fileRole"));
            if ("answer".equalsIgnoreCase(currentRole)
                    && (fileName.contains("无答案") || fileName.contains("不含答案") || fileName.contains("无解析"))) {
                material.put("fileRole", "question");
                jdbcTemplate.update(
                        "UPDATE resource_material SET file_role = 'question' WHERE material_id = ?",
                        material.get("materialId")
                );
            }
        }
    }

    private String uploadToOssOrLocalUrl(Path filePath, String materialId, String extension, String contentType, boolean adminPath) {
        if (ossStorageService.enabled()) {
            String objectKey = "question-platform/materials/"
                    + LocalDate.now().toString().replace("-", "")
                    + "/" + materialId
                    + (StringUtils.hasText(extension) ? "." + extension : "");
            return ossStorageService.upload(filePath, objectKey, contentType);
        }
        return localMaterialUrl(materialId, adminPath);
    }

    private String localMaterialUrl(String materialId, boolean adminPath) {
        String prefix = adminPath ? "/admin/question-platform/materials/" : "/question-platform/materials/";
        return prefix + materialId + "/file";
    }

    private String mapSetType(String category) {
        return switch (stringValue(category)) {
            case "考研真题" -> "postgraduate";
            case "名校期末" -> "final";
            case "专项练习" -> "special";
            default -> "comprehensive";
        };
    }

    private Map<String, Object> getMaterial(String materialId) {
        return jdbcTemplate.queryForMap("""
                SELECT material_id materialId, set_id setId, course_name courseName, title, material_type materialType,
                       source_type sourceType, category, file_name fileName, file_path filePath, file_url fileUrl,
                       file_role fileRole, display_order displayOrder,
                       parse_status parseStatus, parse_message parseMessage, create_time createTime, update_time updateTime
                FROM resource_material WHERE material_id = ?
                """, materialId);
    }

    private String getMaterialPromptContext(String materialId) {
        return jdbcTemplate.queryForObject("SELECT COALESCE(prompt_context, '') FROM resource_material WHERE material_id = ?", String.class, materialId);
    }

    private String extractTextPlaceholder(Map<String, Object> material) {
        Path path = Paths.get(stringValue(material.get("filePath")));
        if (!Files.isRegularFile(path)) {
            return "资料文件不存在，无法抽取文本。";
        }
        String fileName = path.getFileName().toString().toLowerCase();
        if (fileName.endsWith(".txt") || fileName.endsWith(".md")) {
            try {
                return Files.readString(path, StandardCharsets.UTF_8);
            } catch (IOException ignored) {
                return "";
            }
        }
        if (fileName.endsWith(".docx")) {
            return extractDocxText(path);
        }
        if (fileName.endsWith(".doc")) {
            return extractLegacyDocText(path);
        }
        if (fileName.endsWith(".pdf")) {
            return extractPdfTextRough(path);
        }
        if (fileName.endsWith(".png") || fileName.endsWith(".jpg") || fileName.endsWith(".jpeg") || fileName.endsWith(".webp")) {
            return "该资料是图片或扫描件，需要 OCR/视觉模型解析。文件：" + material.get("fileName");
        }
        return "资料标题：" + material.get("title") + "\n文件：" + material.get("fileName")
                + "\n说明：当前文件格式暂无法本地抽取文本，需要 OCR 或专用解析服务。";
    }

    private String extractDocxText(Path path) {
        StringBuilder xml = new StringBuilder();
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(path))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if ("word/document.xml".equals(entry.getName())) {
                    xml.append(new String(zip.readAllBytes(), StandardCharsets.UTF_8));
                    break;
                }
            }
        } catch (IOException e) {
            return "DOCX 文本抽取失败：" + e.getMessage();
        }
        String text = xml.toString()
                .replaceAll("<w:tab\\s*/>", "\t")
                .replaceAll("</w:p>", "\n")
                .replaceAll("<[^>]+>", "")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&apos;", "'");
        return StringUtils.hasText(text) ? text : "DOCX 未抽取到文本，可能是图片型文档。";
    }

    private String extractLegacyDocText(Path path) {
        try (HWPFDocument document = new HWPFDocument(Files.newInputStream(path));
             WordExtractor extractor = new WordExtractor(document)) {
            String text = extractor.getText();
            if (!StringUtils.hasText(text)) {
                return "DOC 未抽取到文本，可能是图片型文档。";
            }
            return text.length() > 200_000 ? text.substring(0, 200_000) : text;
        } catch (IOException | RuntimeException e) {
            log.warn("Legacy DOC text extraction failed for {}: {}", path.getFileName(), e.getMessage());
            return "DOC 文本抽取失败：" + defaultString(e.getMessage(), e.getClass().getSimpleName());
        }
    }

    private String extractPdfTextRough(Path path) {
        try (PDDocument document = Loader.loadPDF(path.toFile())) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String text = stripper.getText(document);
            if (hasUsablePdfText(text)) {
                return text.length() > 200_000 ? text.substring(0, 200_000) : text;
            }
        } catch (IOException ignored) {
            // Fall back to a bounded raw scan for malformed PDFs.
        }
        try {
            byte[] bytes = Files.readAllBytes(path);
            String latin = new String(bytes, StandardCharsets.ISO_8859_1);
            StringBuilder builder = new StringBuilder();
            Matcher matcher = Pattern.compile("\\(([^()]{2,})\\)\\s*Tj").matcher(latin);
            while (matcher.find() && builder.length() < 200_000) {
                builder.append(matcher.group(1).replace("\\(", "(").replace("\\)", ")")).append('\n');
            }
            if (builder.length() > 0) {
                return builder.toString();
            }
            String utf8 = new String(bytes, StandardCharsets.UTF_8)
                    .replaceAll("[\\p{Cntrl}&&[^\r\n\t]]", " ");
            String cleaned = utf8.replaceAll("\\s{2,}", " ").trim();
            if (cleaned.length() > 2000) {
                return cleaned.substring(0, Math.min(cleaned.length(), 200_000));
            }
        } catch (IOException e) {
            return "PDF 文本抽取失败：" + e.getMessage();
        }
        return "PDF 未抽取到可用文本，可能是扫描件或压缩编码内容，需要 OCR/视觉模型解析。";
    }

    private List<Map<String, Object>> listQuestionsBySet(String setId) {
        return jdbcTemplate.queryForList("""
                SELECT question_item_id questionItemId, content_hash contentHash, display_order displayOrder,
                       question_no questionNo, section_key sectionKey,
                       set_id setId, material_id materialId, course_name courseName,
                       chapter_title chapterTitle, question_type questionType, difficulty, stem, options_json optionsJson,
                       answer, analysis, knowledge_points knowledgePoints, image_urls imageUrls, source_type sourceType
                FROM question_item WHERE set_id = ? ORDER BY display_order ASC, create_time ASC, question_item_id ASC
                """, setId).stream().map(this::normalizeQuestionRow).toList();
    }

    private Map<String, Object> normalizeSetRow(Map<String, Object> row) {
        Map<String, Object> data = normalizeSetCategoryFields(row);
        data.put("knowledgePoints", parseJsonList(stringValue(row.get("knowledgePoints"))));
        data.put("availableFormats", List.of(stringValue(row.getOrDefault("exportFormats", "pdf,docx")).split(",")));
        data.put("format", data.get("availableFormats") instanceof List<?> list && !list.isEmpty() ? list.get(0) : "pdf");
        return data;
    }

    private Map<String, Object> normalizeSetCategoryFields(Map<String, Object> row) {
        Map<String, Object> data = new LinkedHashMap<>(row);
        String primary = stringValue(row.get("categoryPrimary"));
        String secondary = stringValue(row.get("categorySecondary"));
        String setType = stringValue(row.get("setType"));
        String scope = stringValue(row.get("scope"));
        boolean hasPublicCategory = StringUtils.hasText(primary) || StringUtils.hasText(secondary);
        if (!"public".equals(scope) && !hasPublicCategory) {
            return data;
        }
        String category = normalizeQuestionSetCategory(primary, secondary, setType);
        data.put("category", category);
        data.put("categoryPrimary", category);
        data.put("categorySecondary", "");
        data.put("setType", mapSetType(category));
        return data;
    }

    private String normalizeQuestionSetCategory(Object primaryValue, Object secondaryValue, Object setTypeValue) {
        String primary = stringValue(primaryValue).trim();
        String secondary = stringValue(secondaryValue).trim();
        String setType = stringValue(setTypeValue).trim();
        List<String> allowed = List.of("考研真题", "名校期末", "专项练习", "综合练习");
        if (allowed.contains(primary)) {
            return primary;
        }
        if (primary.contains("考研") || secondary.contains("考研") || "postgraduate".equals(setType)) {
            return "考研真题";
        }
        if (primary.contains("名校") || primary.contains("期末")
                || secondary.contains("名校") || secondary.contains("期末") || "final".equals(setType)) {
            return "名校期末";
        }
        if (primary.contains("专题") || secondary.contains("专题") || "special".equals(setType)) {
            return "专项练习";
        }
        if (allowed.contains(secondary)) {
            return secondary;
        }
        return "综合练习";
    }

    private Map<String, Object> withCollectedState(Map<String, Object> row, String userId) {
        Map<String, Object> data = new LinkedHashMap<>(row);
        if (!StringUtils.hasText(userId)) {
            data.put("collected", false);
            return data;
        }
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_question_library WHERE user_id = ? AND set_id = ? AND relation_type = 'favorite'",
                Integer.class,
                userId,
                stringValue(row.get("setId"))
        );
        data.put("collected", count != null && count > 0);
        return data;
    }

    private List<Map<String, Object>> withCollectedStates(List<Map<String, Object>> rows, String userId) {
        if (rows.isEmpty()) {
            return rows;
        }
        List<String> setIds = rows.stream()
                .map(row -> stringValue(row.get("setId")))
                .filter(StringUtils::hasText)
                .toList();
        List<String> favoriteIds = StringUtils.hasText(userId) && !setIds.isEmpty()
                ? jdbcTemplate.queryForList(
                        "SELECT set_id FROM user_question_library WHERE user_id = ? AND relation_type = 'favorite' AND set_id IN (" + placeholders(setIds.size()) + ")",
                        String.class,
                        buildParams(userId, setIds)
                )
                : List.of();
        return rows.stream().map((row) -> {
            Map<String, Object> data = new LinkedHashMap<>(row);
            data.put("collected", favoriteIds.contains(stringValue(row.get("setId"))));
            return data;
        }).toList();
    }

    private Map<String, Object> normalizeQuestionRow(Map<String, Object> row) {
        Map<String, Object> data = new LinkedHashMap<>(row);
        data.put("options", Set.of("judge", "true_false", "boolean").contains(stringValue(row.get("questionType")).toLowerCase(Locale.ROOT))
                ? List.of("正确", "错误")
                : parseJsonList(stringValue(row.get("optionsJson"))));
        data.put("knowledgePoints", parseJsonList(stringValue(row.get("knowledgePoints"))));
        data.put("imageUrls", parseJsonList(stringValue(row.get("imageUrls"))));
        data.remove("optionsJson");
        return data;
    }

    private AutoGenerationSources loadAutoGenerationSources(String userId, int days) {
        if (!StringUtils.hasText(userId)) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "用户未登录");
        }
        if (days < 1 || days > MAX_AUTO_GENERATION_DAYS) {
            throw new BusinessException(
                    ErrorCode.PARAMS_ERROR,
                    "days 必须在 1 到 %d 之间".formatted(MAX_AUTO_GENERATION_DAYS)
            );
        }
        LocalDate endDate = LocalDate.now();
        LocalDate startDate = endDate.minusDays(days - 1L);
        List<Map<String, Object>> notes = jdbcTemplate.queryForList("""
                SELECT note_id AS noteId,
                       daily_plan_id AS dailyPlanId,
                       record_date AS recordDate,
                       title,
                       content,
                       images,
                       create_time AS createTime,
                       update_time AS updateTime
                FROM study_note
                WHERE user_id = ? AND record_date BETWEEN ? AND ?
                ORDER BY record_date DESC, create_time DESC
                """, userId, startDate, endDate);
        List<Map<String, Object>> mistakes = jdbcTemplate.queryForList("""
                SELECT mistake_id AS mistakeId,
                       daily_plan_id AS dailyPlanId,
                       record_date AS recordDate,
                       knowledge_point AS knowledgePoint,
                       error_point AS errorPoint,
                       question,
                       answer,
                       analysis,
                       images,
                       create_time AS createTime,
                       update_time AS updateTime
                FROM mistake_record
                WHERE user_id = ? AND record_date BETWEEN ? AND ?
                ORDER BY record_date DESC, create_time DESC
                """, userId, startDate, endDate);
        List<String> knowledgeClues = collectSourceKnowledgeClues(notes, mistakes);
        return new AutoGenerationSources(days, startDate, endDate, notes, mistakes, knowledgeClues);
    }

    private Map<String, Object> buildAutoGenerationContext(AutoGenerationSources sources) {
        int noteCount = sources.notes().size();
        int mistakeCount = sources.mistakes().size();
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("days", sources.days());
        context.put("startDate", sources.startDate().toString());
        context.put("endDate", sources.endDate().toString());
        context.put("noteCount", noteCount);
        context.put("mistakeCount", mistakeCount);
        context.put("sourceCount", noteCount + mistakeCount);
        context.put("knowledgeClues", sources.knowledgeClues());
        context.put("canGenerate", sources.canGenerate());
        context.put("sourceSummary", buildAutoSourceSummary(sources));
        context.put(
                "unavailableReason",
                sources.canGenerate() ? "" : "近%d天内还没有学习笔记或错题记录".formatted(sources.days())
        );
        return context;
    }

    private String buildAutoSourceSummary(AutoGenerationSources sources) {
        if (!sources.canGenerate()) {
            return "近%d天内暂无可用于自动组卷的学习素材。".formatted(sources.days());
        }
        return "已分析%s至%s的%d条学习笔记和%d条错题记录。".formatted(
                sources.startDate(),
                sources.endDate(),
                sources.notes().size(),
                sources.mistakes().size()
        );
    }

    private List<String> collectSourceKnowledgeClues(
            List<Map<String, Object>> notes,
            List<Map<String, Object>> mistakes
    ) {
        LinkedHashSet<String> clues = new LinkedHashSet<>();
        for (Map<String, Object> mistake : mistakes) {
            addKnowledgeClue(clues, rowValue(mistake, "knowledgePoint", "knowledge_point"));
            addKnowledgeClue(clues, rowValue(mistake, "errorPoint", "error_point"));
        }
        for (Map<String, Object> note : notes) {
            addKnowledgeClue(clues, rowValue(note, "title"));
        }
        return clues.stream().limit(16).toList();
    }

    private void addKnowledgeClue(Set<String> clues, Object value) {
        String clue = stringValue(value).replaceAll("\\s+", " ").trim();
        if (!StringUtils.hasText(clue)) {
            return;
        }
        clues.add(clue.length() > 60 ? clue.substring(0, 60) : clue);
    }

    private Object rowValue(Map<String, Object> row, String... keys) {
        for (String key : keys) {
            if (row.containsKey(key)) {
                return row.get(key);
            }
        }
        return null;
    }

    private List<Map<String, Object>> normalizeAutoQuestions(List<Map<String, Object>> generated) {
        if (generated == null || generated.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> normalized = new ArrayList<>();
        for (Map<String, Object> source : generated) {
            if (source == null || !StringUtils.hasText(stringValue(source.get("stem")))) {
                continue;
            }
            Map<String, Object> question = new LinkedHashMap<>(source);
            Object rawType = StringUtils.hasText(stringValue(source.get("type")))
                    ? source.get("type")
                    : source.get("questionType");
            question.put("type", normalizeAutoQuestionType(rawType));
            question.putIfAbsent("options", List.of());
            question.putIfAbsent("answer", "");
            question.putIfAbsent("analysis", "");
            question.putIfAbsent("knowledgePoints", List.of());
            normalized.add(question);
            if (normalized.size() == MAX_AUTO_QUESTION_COUNT) {
                break;
            }
        }
        return normalized;
    }

    private String normalizeAutoQuestionType(Object value) {
        String type = stringValue(value).trim().toLowerCase(Locale.ROOT);
        return switch (type) {
            case "single", "single_choice", "choice" -> "single";
            case "multiple", "multiple_choice" -> "multiple";
            case "judge", "true_false", "boolean" -> "judge";
            case "fill", "fill_blank", "blank" -> "fill";
            case "subjective", "essay", "short_answer" -> "subjective";
            default -> "subjective";
        };
    }

    private Map<String, Integer> buildTypeDistribution(List<Map<String, Object>> questions) {
        Map<String, Integer> distribution = new LinkedHashMap<>();
        AUTO_QUESTION_TYPES.forEach(type -> distribution.put(type, 0));
        for (Map<String, Object> question : questions) {
            String type = normalizeAutoQuestionType(question.get("type"));
            distribution.computeIfPresent(type, (key, count) -> count + 1);
        }
        return distribution;
    }

    private void validateAutoQuestionPlan(
            List<Map<String, Object>> questions,
            Map<String, Integer> typeDistribution
    ) {
        if (questions.size() < MIN_AUTO_QUESTION_COUNT || questions.size() > MAX_AUTO_QUESTION_COUNT) {
            throw new BusinessException(
                    ErrorCode.AGENT_RESPONSE_ERROR,
                    "自动组卷应生成%d至%d题，模型本次返回%d题，请重试".formatted(
                            MIN_AUTO_QUESTION_COUNT,
                            MAX_AUTO_QUESTION_COUNT,
                            questions.size()
                    )
            );
        }
        List<String> missingTypes = AUTO_QUESTION_TYPES.stream()
                .filter(type -> typeDistribution.getOrDefault(type, 0) == 0)
                .toList();
        if (!missingTypes.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.AGENT_RESPONSE_ERROR,
                    "自动组卷题型不完整，缺少：" + String.join(", ", missingTypes)
            );
        }
    }

    private List<String> mergeAutoKnowledgePoints(List<String> generatedPoints, List<String> sourceClues) {
        LinkedHashSet<String> points = new LinkedHashSet<>();
        generatedPoints.stream().filter(StringUtils::hasText).forEach(points::add);
        sourceClues.stream().filter(StringUtils::hasText).forEach(points::add);
        return points.stream().limit(20).toList();
    }

    private record AutoGenerationSources(
            int days,
            LocalDate startDate,
            LocalDate endDate,
            List<Map<String, Object>> notes,
            List<Map<String, Object>> mistakes,
            List<String> knowledgeClues
    ) {
        private boolean canGenerate() {
            return !notes.isEmpty() || !mistakes.isEmpty();
        }
    }

    private List<String> collectKnowledgePoints(List<Map<String, Object>> questions) {
        List<String> points = new ArrayList<>();
        for (Map<String, Object> question : questions) {
            for (Object point : castObjectList(question.get("knowledgePoints"))) {
                String value = stringValue(point);
                if (StringUtils.hasText(value) && !points.contains(value)) {
                    points.add(value);
                }
            }
        }
        return points;
    }

    private Map<String, String> castAnswerMap(Object value) {
        if (!(value instanceof Map<?, ?> raw)) {
            return Map.of();
        }
        Map<String, String> result = new LinkedHashMap<>();
        raw.forEach((key, val) -> result.put(stringValue(key), stringValue(val)));
        return result;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> castList(Object value) {
        if (value instanceof List<?> list) {
            return list.stream()
                    .filter(item -> item instanceof Map<?, ?>)
                    .map(item -> (Map<String, Object>) item)
                    .toList();
        }
        return List.of();
    }

    private List<Object> castObjectList(Object value) {
        return value instanceof List<?> list ? new ArrayList<>(list) : List.of();
    }

    private List<String> parseJsonList(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private Map<String, Double> extractScoreAllocation(Map<String, Object> session) {
        String json = stringValue(session.get("modelTrace"));
        if (!StringUtils.hasText(json)) {
            return Map.of();
        }
        try {
            Map<String, Object> trace = objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
            Object raw = trace.get("scoreAllocation");
            if (!(raw instanceof Map<?, ?> map)) {
                return Map.of();
            }
            Map<String, Double> scores = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                scores.put(stringValue(entry.getKey()), parseDouble(entry.getValue(), 0));
            }
            return scores;
        } catch (Exception e) {
            return Map.of();
        }
    }

    private Map<String, Double> allocatePracticeScoresLocally(List<Map<String, Object>> questions) {
        Map<String, Double> scores = new LinkedHashMap<>();
        if (questions == null || questions.isEmpty()) {
            return scores;
        }
        double base = Math.floor((100.0 / questions.size()) * 10.0) / 10.0;
        double assigned = 0;
        for (int i = 0; i < questions.size(); i++) {
            String questionId = stringValue(questions.get(i).get("questionItemId"));
            double score = i == questions.size() - 1 ? round1(100.0 - assigned) : base;
            scores.put(questionId, score);
            assigned = round1(assigned + score);
        }
        return scores;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? "" : value);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "JSON 序列化失败");
        }
    }

    private String placeholders(int count) {
        return String.join(",", java.util.Collections.nCopies(count, "?"));
    }

    private Object[] buildParams(Object first, List<String> rest) {
        List<Object> params = new ArrayList<>();
        params.add(first);
        params.addAll(rest);
        return params.toArray();
    }

    private int parseInt(Object value, int fallback) {
        try {
            return Integer.parseInt(stringValue(value));
        } catch (Exception e) {
            return fallback;
        }
    }

    private double parseDouble(Object value, double fallback) {
        try {
            return Double.parseDouble(stringValue(value));
        } catch (Exception e) {
            return fallback;
        }
    }

    private double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private String defaultString(Object value, String fallback) {
        String string = stringValue(value);
        return StringUtils.hasText(string) ? string : fallback;
    }

    private String limitPlainText(String value, int maxLength) {
        String text = stringValue(value).trim();
        return text.length() <= maxLength ? text : text.substring(0, maxLength);
    }

    private String stringValue(Object value) {
        return value == null ? "" : value.toString();
    }

    private String normalizeAnswer(String value) {
        return stringValue(value).replaceAll("\\s+", "").trim().toLowerCase();
    }

    private boolean isObjectiveAnswerCorrect(Map<String, Object> question, String userAnswer, String answer) {
        String questionType = defaultString(question.get("questionType"), stringValue(question.get("type")));
        if ("multiple".equals(questionType)) {
            String normalizedUserSet = normalizeMultipleChoiceAnswer(userAnswer);
            String normalizedAnswerSet = normalizeMultipleChoiceAnswer(answer);
            if (StringUtils.hasText(normalizedUserSet) && normalizedUserSet.equals(normalizedAnswerSet)) {
                return true;
            }
        }
        if ("judge".equals(questionType)) {
            return normalizeJudgeAnswer(userAnswer).equals(normalizeJudgeAnswer(answer));
        }
        String normalizedUser = normalizeObjectiveAnswer(userAnswer);
        String normalizedAnswer = normalizeObjectiveAnswer(answer);
        if (normalizedUser.equals(normalizedAnswer)) {
            return true;
        }
        String selectedText = optionTextByLabel(question, normalizedUser);
        if (!StringUtils.hasText(selectedText)) {
            return false;
        }
        return normalizeAnswer(stripOptionLabel(selectedText)).equals(normalizeAnswer(stripOptionLabel(answer)));
    }

    private String normalizeMultipleChoiceAnswer(String value) {
        String normalized = normalizeAnswer(value)
                .replaceAll("[，,。.;；:：、()（）\\[\\]【】]", "");
        if (!normalized.matches("^[a-h]+$")) {
            return normalized;
        }
        return normalized.chars()
                .distinct()
                .sorted()
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString();
    }

    private String normalizeJudgeAnswer(String value) {
        String normalized = normalizeObjectiveAnswer(value);
        return switch (normalized) {
            case "a", "t", "true", "1", "正确", "对", "是", "√", "yes" -> "true";
            case "b", "f", "false", "0", "错误", "错", "否", "×", "x", "no" -> "false";
            default -> normalized;
        };
    }

    private String questionTypeValue(Map<String, Object> question) {
        return defaultString(question.get("type"), defaultString(question.get("questionType"), "subjective"));
    }

    private String normalizeObjectiveAnswer(String value) {
        String raw = stringValue(value).trim();
        Matcher optionMatcher = Pattern.compile("^([A-Ha-h])\\s*[.．、)]").matcher(raw);
        if (optionMatcher.find()) {
            return optionMatcher.group(1).toLowerCase();
        }
        String normalized = normalizeAnswer(raw)
                .replaceAll("[，,。.;；:：、()（）\\[\\]【】]", "");
        if (normalized.matches("^[a-h]$")) {
            return normalized;
        }
        return normalized;
    }

    private String optionTextByLabel(Map<String, Object> question, String label) {
        if (!StringUtils.hasText(label)) {
            return "";
        }
        for (Object option : castObjectList(question.get("options"))) {
            String text = stringValue(option);
            Matcher matcher = Pattern.compile("^([A-Ha-h])\\s*[.．、)]").matcher(text.trim());
            if (matcher.find() && label.equals(matcher.group(1).toLowerCase())) {
                return text;
            }
        }
        return "";
    }

    private String stripOptionLabel(String value) {
        return stringValue(value).trim().replaceFirst("^[A-Ha-h]\\s*[.．、)]\\s*", "");
    }

    private String blankToNull(String value) {
        return StringUtils.hasText(value) ? value : null;
    }

    private void refreshQuestionCount(String setId) {
        if (!StringUtils.hasText(setId)) {
            return;
        }
        jdbcTemplate.update("""
                UPDATE question_set
                SET question_count = (SELECT COUNT(*) FROM question_item WHERE set_id = ?)
                WHERE set_id = ?
                """, setId, setId);
    }

    private List<Map<String, Object>> dedupeQuestionRows(List<Map<String, Object>> rows) {
        Map<String, Map<String, Object>> deduped = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String key = defaultString(row.get("contentHash"), stringValue(row.get("questionItemId")));
            deduped.putIfAbsent(key, row);
        }
        return new ArrayList<>(deduped.values());
    }

    private String questionContentHash(String stem, String optionsJson, String answer) {
        String normalized = normalizeQuestionText(stem) + "|" + normalizeQuestionText(optionsJson) + "|" + normalizeQuestionText(answer);
        return sha256(normalized);
    }

    private String normalizeQuestionText(String value) {
        return stringValue(value)
                .toLowerCase()
                .replaceAll("\\s+", "")
                .replaceAll("[，。；：,.．、;:（）()【】\\[\\]{}<>《》\"'“”‘’]", "");
    }

    private String sha256File(Path path) {
        try {
            return sha256Bytes(Files.readAllBytes(path));
        } catch (IOException e) {
            return "";
        }
    }

    private String sha256(String value) {
        return sha256Bytes(stringValue(value).getBytes(StandardCharsets.UTF_8));
    }

    private String sha256Bytes(byte[] value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value);
            StringBuilder builder = new StringBuilder();
            for (byte b : hash) {
                builder.append(String.format("%02x", b));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "SHA-256 不可用");
        }
    }

    private String getExtension(String fileName) {
        if (!StringUtils.hasText(fileName) || !fileName.contains(".")) {
            return "dat";
        }
        return fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase();
    }

    private String generateId(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
    }
}
