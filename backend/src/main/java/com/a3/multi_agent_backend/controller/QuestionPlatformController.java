package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.service.QuestionPlatformService;
import com.a3.multi_agent_backend.service.QuestionSetExporter;
import com.a3.multi_agent_backend.utils.JwtUtil;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/question-platform")
public class QuestionPlatformController {

    private final QuestionPlatformService questionPlatformService;
    private final JdbcTemplate jdbcTemplate;
    private final JwtUtil jwtUtil;
    private final Path questionImageRoot;

    public QuestionPlatformController(
            QuestionPlatformService questionPlatformService,
            JdbcTemplate jdbcTemplate,
            JwtUtil jwtUtil,
            @Value("${app.upload-dir:uploads}") String uploadDir
    ) {
        this.questionPlatformService = questionPlatformService;
        this.jdbcTemplate = jdbcTemplate;
        this.jwtUtil = jwtUtil;
        this.questionImageRoot = Paths.get(uploadDir).toAbsolutePath().normalize()
                .resolve("materials")
                .resolve("question-images")
                .normalize();
    }

    @GetMapping("/sets")
    public BaseResponse<List<Map<String, Object>>> listSets(
            @RequestParam(required = false) String courseName,
            @RequestParam(defaultValue = "public") String scope,
            @RequestParam(defaultValue = "all") String setType,
            @RequestParam(required = false) String keyword
    ) {
        List<Map<String, Object>> visibleSets = questionPlatformService
                .listQuestionSets(courseName, scope, setType, keyword, getCurrentUserId())
                .stream()
                .filter(set -> "parsed".equals(String.valueOf(set.get("parseStatus"))))
                .toList();
        return ResultUtils.success(
                visibleSets,
                "查询成功"
        );
    }

    @GetMapping("/sets/{setId}")
    public BaseResponse<Map<String, Object>> getSet(@PathVariable String setId) {
        return ResultUtils.success(questionPlatformService.getQuestionSetDetail(setId, getCurrentUserId()), "查询成功");
    }

    @GetMapping("/sets/{setId}/export")
    public ResponseEntity<byte[]> exportSet(
            @PathVariable String setId,
            @RequestParam(defaultValue = "pdf") String format
    ) {
        Map<String, Object> detail = questionPlatformService.getQuestionSetDetail(setId, getCurrentUserId());
        String fileName = detail.get("title") + "." + format;
        format = format.toLowerCase(java.util.Locale.ROOT);
        byte[] body = QuestionSetExporter.export(detail, format);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("pdf".equals(format) ? "application/pdf" : "docx".equals(format)
                        ? "application/vnd.openxmlformats-officedocument.wordprocessingml.document" : "text/plain;charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(fileName, StandardCharsets.UTF_8).build().toString())
                .body(body);
    }

    @PostMapping("/sets/{setId}/collect")
    public BaseResponse<Map<String, Object>> collectSet(
            @PathVariable String setId,
            @RequestBody(required = false) Map<String, Object> payload
    ) {
        String relationType = payload == null
                ? "favorite"
                : String.valueOf(payload.getOrDefault("relationType", "favorite"));
        return ResultUtils.success(questionPlatformService.collectSet(setId, getCurrentUserId(), relationType), "操作成功");
    }

    @PostMapping("/sets/{setId}/download-record")
    public BaseResponse<Map<String, Object>> recordDownload(@PathVariable String setId) {
        return ResultUtils.success(questionPlatformService.collectSet(setId, getCurrentUserId(), "download"), "已记录下载");
    }

    @GetMapping("/materials/{materialId}/file")
    public ResponseEntity<Resource> getMaterialFile(
            @PathVariable String materialId,
            @RequestParam(defaultValue = "false") boolean download
    ) {
        Map<String, Object> material = jdbcTemplate.queryForMap("""
                SELECT file_path filePath, file_url fileUrl, file_name fileName, title
                FROM resource_material
                WHERE material_id = ?
                """, materialId);
        String filePath = String.valueOf(material.getOrDefault("filePath", ""));
        String fileUrl = String.valueOf(material.getOrDefault("fileUrl", ""));
        try {
            String fileName = String.valueOf(material.getOrDefault("fileName", material.getOrDefault("title", materialId)));
            Resource resource;
            if (fileUrl.startsWith("http://") || fileUrl.startsWith("https://")) {
                resource = new InputStreamResource(new URL(fileUrl).openStream());
            } else {
                if (!Files.isRegularFile(Path.of(filePath))) {
                    return ResponseEntity.notFound().build();
                }
                resource = new UrlResource(Path.of(filePath).toUri());
            }
            MediaType mediaType = MediaTypeFactory.getMediaType(fileName).orElse(MediaType.APPLICATION_OCTET_STREAM);
            ContentDisposition disposition = (download ? ContentDisposition.attachment() : ContentDisposition.inline())
                    .filename(fileName, StandardCharsets.UTF_8)
                    .build();
            return ResponseEntity.ok()
                    .contentType(mediaType)
                    .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                    .body(resource);
        } catch (IOException e) {
            return ResponseEntity.notFound().build();
        }
    }

    /**
     * 题目图片：公开题集的图片保持匿名可读（历史行为），
     * 私人题集（scope=mine 且有归属用户）的图片要求登录且为该用户本人（D2/D3 权限边界）。
     * 归属判定覆盖两种现有形态：题目→题集，以及仅关联资料（resource_material→题集）。
     */
    @GetMapping("/question-images/{imageId}")
    public ResponseEntity<Resource> getQuestionImage(@PathVariable String imageId,
                                                     jakarta.servlet.http.HttpServletRequest request) {
        if (!imageId.matches("IMG[A-Z0-9]{16}")) {
            return ResponseEntity.badRequest().build();
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT s.user_id ownerId, s.scope scope, 'ITEM' source
                FROM question_image qi
                JOIN question_item item ON item.question_item_id = qi.question_item_id
                LEFT JOIN question_set s ON s.set_id = item.set_id
                WHERE qi.image_id = ?
                UNION ALL
                SELECT s2.user_id ownerId, s2.scope scope, 'MATERIAL' source
                FROM question_image qi
                JOIN resource_material rm ON rm.material_id = qi.material_id
                LEFT JOIN question_set s2 ON s2.set_id = rm.set_id
                WHERE qi.image_id = ?
                """, imageId, imageId);
        if (rows.isEmpty()) {
            // 仅登记了图片行、没有任何归属信息时按公开处理（历史数据兼容）。
            Integer exists = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM question_image WHERE image_id = ?", Integer.class, imageId);
            if (exists == null || exists == 0) {
                return ResponseEntity.notFound().build();
            }
            rows = List.of(Map.of("ownerId", "", "scope", "public"));
        }
        String ownerId = null;
        boolean privateSet = false;
        for (Map<String, Object> meta : rows) {
            Object rowOwner = meta.get("ownerId");
            Object scope = meta.get("scope");
            if (rowOwner == null || String.valueOf(rowOwner).isBlank()) {
                continue;
            }
            if (scope != null && !"public".equalsIgnoreCase(String.valueOf(scope))) {
                privateSet = true;
                ownerId = String.valueOf(rowOwner);
                break;
            }
        }
        if (privateSet) {
            String requesterId = requesterId(request);
            if (requesterId == null) {
                return ResponseEntity.status(401).build();
            }
            if (!requesterId.equals(ownerId)) {
                return ResponseEntity.status(403).build();
            }
        }
        Path imagePath = questionImageRoot.resolve(imageId + ".png").normalize();
        if (!imagePath.startsWith(questionImageRoot) || !Files.isRegularFile(imagePath)) {
            return ResponseEntity.notFound().build();
        }
        try {
            return ResponseEntity.ok()
                    .contentType(MediaType.IMAGE_PNG)
                    .header(HttpHeaders.CACHE_CONTROL, privateSet
                            ? "private, no-store" : "public, max-age=31536000, immutable")
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            ContentDisposition.inline().filename(imageId + ".png").build().toString())
                    .body(new UrlResource(imagePath.toUri()));
        } catch (IOException e) {
            return ResponseEntity.notFound().build();
        }
    }

    /** 该端点不在登录拦截器范围内（公开图片要匿名可读），因此在这里按需解析 Token。 */
    private String requesterId(jakarta.servlet.http.HttpServletRequest request) {
        String token = request.getHeader("Token");
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            Object id = jwtUtil.parseToken(token).get("id");
            return id == null ? null : String.valueOf(id);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    @PostMapping("/personal-sets")
    public BaseResponse<Map<String, Object>> generatePersonalSet(@RequestBody Map<String, Object> payload) {
        return ResultUtils.success(questionPlatformService.generatePersonalSet(getCurrentUserId(), payload), "个性化资源已生成并导入");
    }

    @PostMapping("/personal-sets/preview")
    public BaseResponse<Map<String, Object>> previewPersonalSet(@RequestBody Map<String, Object> payload) {
        return ResultUtils.success(questionPlatformService.previewPersonalSet(getCurrentUserId(), payload), "个性化资源已生成");
    }

    @GetMapping("/personal-sets/auto-context")
    public BaseResponse<Map<String, Object>> getAutoGenerationContext(
            @RequestParam(defaultValue = "5") int days
    ) {
        return ResultUtils.success(
                questionPlatformService.getAutoGenerationContext(getCurrentUserId(), days),
                "自动组卷上下文查询成功"
        );
    }

    @PostMapping("/personal-sets/auto-preview")
    public BaseResponse<Map<String, Object>> previewAutoPersonalSet(
            @RequestBody(required = false) Map<String, Object> payload
    ) {
        return ResultUtils.success(
                questionPlatformService.previewAutoPersonalSet(getCurrentUserId(), payload),
                "自动组卷预览已生成"
        );
    }

    @PostMapping("/personal-sets/import")
    public BaseResponse<Map<String, Object>> importPersonalSet(@RequestBody Map<String, Object> payload) {
        return ResultUtils.success(questionPlatformService.importPersonalSet(getCurrentUserId(), payload), "已导入我的个性化资源");
    }

    /**
     * 定向个性化组卷（契约 v1，供画像/路径侧调用）：
     * 按课程 + 可验证薄弱知识点复用题库或生成新题，返回可直接开始练习的私有题集。
     */
    @PostMapping("/personal-sets/study-day")
    public BaseResponse<Map<String, Object>> generateStudyDaySet(
            @RequestParam String profileId, @RequestParam String dailyPlanId,
            @RequestParam(defaultValue = "1") int days, @RequestParam(defaultValue = "false") boolean shortPractice) {
        return ResultUtils.success(questionPlatformService.generateStudyDaySet(
                getCurrentUserId(), profileId, dailyPlanId, days, shortPractice), "学习测试已准备");
    }

    @PostMapping("/personal-sets/targeted")
    public BaseResponse<Map<String, Object>> generateTargetedPersonalSet(
            @RequestBody(required = false) Map<String, Object> payload
    ) {
        Map<String, Object> result = questionPlatformService.generateTargetedPersonalSet(getCurrentUserId(), payload);
        boolean reused = Boolean.TRUE.equals(result.get("reused"));
        boolean insufficient = Boolean.TRUE.equals(result.get("insufficient"));
        String message = reused
                ? "已返回该幂等键下已生成的题集"
                : insufficient ? "已生成个性化题集，但题量少于请求数量" : "已生成个性化题集";
        return ResultUtils.success(result, message);
    }

    @DeleteMapping("/personal-sets/{setId}")
    public BaseResponse<Boolean> deletePersonalSet(@PathVariable String setId) {
        questionPlatformService.deletePersonalSet(getCurrentUserId(), setId);
        return ResultUtils.success(true, "删除成功");
    }

    @GetMapping("/practices")
    public BaseResponse<List<Map<String, Object>>> listPractices() {
        return ResultUtils.success(questionPlatformService.listPracticeSessions(getCurrentUserId()), "查询成功");
    }

    @PostMapping("/practice")
    public BaseResponse<Map<String, Object>> createPractice(@RequestBody Map<String, Object> payload) {
        return ResultUtils.success(questionPlatformService.createPractice(getCurrentUserId(), payload), "测验已创建");
    }

    @GetMapping("/practice/{sessionId}")
    public BaseResponse<Map<String, Object>> getPractice(@PathVariable String sessionId) {
        return ResultUtils.success(questionPlatformService.getPractice(getCurrentUserId(), sessionId), "查询成功");
    }

    @DeleteMapping("/practice/{sessionId}")
    public BaseResponse<Boolean> deletePractice(@PathVariable String sessionId) {
        questionPlatformService.deletePractice(getCurrentUserId(), sessionId);
        return ResultUtils.success(true, "删除成功");
    }

    @PostMapping("/practice/{sessionId}/submit")
    public BaseResponse<Map<String, Object>> submitPractice(
            @PathVariable String sessionId,
            @RequestBody Map<String, Object> payload
    ) {
        Map<String, Object> result = questionPlatformService.submitPractice(getCurrentUserId(), sessionId, payload);
        boolean reused = Boolean.TRUE.equals(result.get("resultReused"));
        return ResultUtils.success(result, reused ? "该测验已提交，已返回原有成绩" : "测验已提交");
    }

    @PostMapping("/practice/answers/{answerId}/mistake")
    public BaseResponse<Map<String, Object>> importMistake(@PathVariable String answerId) {
        Map<String, Object> result = questionPlatformService.importPracticeAnswerToMistake(getCurrentUserId(), answerId);
        boolean alreadyImported = Boolean.TRUE.equals(result.get("alreadyImported"));
        return ResultUtils.success(result, alreadyImported ? "该题已在错题本中" : "已导入错题");
    }

    private String getCurrentUserId() {
        Map<String, Object> userMap = ThreadLocalUtil.get();
        if (userMap == null || userMap.get("id") == null) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "用户未登录");
        }
        return userMap.get("id").toString();
    }

    private String buildExportText(Map<String, Object> detail) {
        StringBuilder builder = new StringBuilder();
        builder.append(detail.get("title")).append("\n\n");
        Object questions = detail.get("questions");
        if (questions instanceof List<?> list) {
            for (int i = 0; i < list.size(); i++) {
                if (!(list.get(i) instanceof Map<?, ?> question)) {
                    continue;
                }
                builder.append(i + 1).append(". ").append(question.get("stem")).append("\n");
                builder.append("答案：").append(question.get("answer")).append("\n");
                builder.append("解析：").append(question.get("analysis")).append("\n\n");
            }
        }
        return builder.toString();
    }
}
