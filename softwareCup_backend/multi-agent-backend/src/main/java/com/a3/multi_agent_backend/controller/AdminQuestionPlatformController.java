package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.service.QuestionPlatformService;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "app.admin.enabled", havingValue = "true")
@RestController
@RequestMapping("/admin/question-platform")
public class AdminQuestionPlatformController {

    private final QuestionPlatformService questionPlatformService;
    private final JdbcTemplate jdbcTemplate;

    public AdminQuestionPlatformController(QuestionPlatformService questionPlatformService, JdbcTemplate jdbcTemplate) {
        this.questionPlatformService = questionPlatformService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/materials")
    public BaseResponse<List<Map<String, Object>>> listMaterials(
            @RequestParam(required = false) String courseName,
            @RequestParam(required = false) String keyword
    ) {
        return ResultUtils.success(questionPlatformService.listMaterials(courseName, keyword), "查询成功");
    }

    @PostMapping("/materials")
    public BaseResponse<Map<String, Object>> uploadMaterial(
            @RequestParam("file") MultipartFile file,
            @RequestParam Map<String, String> form
    ) {
        return ResultUtils.success(questionPlatformService.uploadMaterial(file, form), "资料上传成功");
    }

    @DeleteMapping("/materials/{materialId}")
    public BaseResponse<Void> deleteMaterial(@PathVariable String materialId) {
        questionPlatformService.deleteMaterial(materialId);
        return ResultUtils.success(null, "资料已删除");
    }

    @PostMapping("/question-sets/upload")
    public BaseResponse<Map<String, Object>> uploadQuestionSet(
            @RequestParam("files") MultipartFile[] files,
            @RequestParam Map<String, String> form
    ) {
        return ResultUtils.success(questionPlatformService.uploadQuestionSet(files, form), "题集上传成功");
    }

    @PostMapping("/question-sets/{setId}/parse")
    public BaseResponse<Map<String, Object>> parseQuestionSet(@PathVariable String setId) {
        return ResultUtils.success(questionPlatformService.startParseQuestionSet(setId), "题集解析已提交");
    }

    @GetMapping("/progress")
    public BaseResponse<List<Map<String, Object>>> listUploadProgress(
            @RequestParam(required = false) String courseName,
            @RequestParam(required = false) String keyword
    ) {
        return ResultUtils.success(questionPlatformService.listUploadProgress(courseName, keyword), "查询成功");
    }

    @GetMapping("/question-sets/{setId}")
    public BaseResponse<Map<String, Object>> getAdminQuestionSet(@PathVariable String setId) {
        return ResultUtils.success(questionPlatformService.getAdminQuestionSetDetail(setId), "查询成功");
    }

    @PostMapping("/materials/{materialId}/parse")
    public BaseResponse<Map<String, Object>> parseMaterial(@PathVariable String materialId) {
        return ResultUtils.success(questionPlatformService.parseMaterial(materialId), "解析完成");
    }

    @GetMapping("/materials/{materialId}/file")
    public ResponseEntity<Resource> getMaterialFile(@PathVariable String materialId) {
        Map<String, Object> material = jdbcTemplate.queryForMap(
                "SELECT file_path filePath, file_url fileUrl, file_name fileName, title FROM resource_material WHERE material_id = ?",
                materialId
        );
        String filePath = String.valueOf(material.getOrDefault("filePath", ""));
        String fileUrl = String.valueOf(material.getOrDefault("fileUrl", ""));
        try {
            Resource resource;
            if (fileUrl.startsWith("http://") || fileUrl.startsWith("https://")) {
                resource = new InputStreamResource(new URL(fileUrl).openStream());
            } else {
                if (!Files.isRegularFile(Path.of(filePath))) {
                    return ResponseEntity.notFound().build();
                }
                resource = new UrlResource(Path.of(filePath).toUri());
            }
            String fileName = String.valueOf(material.getOrDefault("fileName", material.getOrDefault("title", materialId)));
            MediaType mediaType = MediaTypeFactory.getMediaType(fileName).orElse(MediaType.APPLICATION_OCTET_STREAM);
            return ResponseEntity.ok().contentType(mediaType).body(resource);
        } catch (IOException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/sets")
    public BaseResponse<List<Map<String, Object>>> listSets(
            @RequestParam(required = false) String courseName,
            @RequestParam(defaultValue = "all") String scope,
            @RequestParam(defaultValue = "all") String setType,
            @RequestParam(required = false) String keyword
    ) {
        return ResultUtils.success(
                questionPlatformService.listQuestionSets(courseName, scope, setType, keyword, null),
                "查询成功"
        );
    }

    @GetMapping("/sets/{setId}")
    public BaseResponse<Map<String, Object>> getSet(@PathVariable String setId) {
        return ResultUtils.success(questionPlatformService.getQuestionSetDetail(setId, null), "查询成功");
    }

    @PostMapping("/sets")
    public BaseResponse<Map<String, Object>> createSet(@RequestBody Map<String, Object> payload) {
        return ResultUtils.success(questionPlatformService.saveQuestionSet(payload), "题集保存成功");
    }

    @PutMapping("/sets/{setId}")
    public BaseResponse<Map<String, Object>> updateSet(@PathVariable String setId, @RequestBody Map<String, Object> payload) {
        Map<String, Object> data = new HashMap<>(payload);
        data.put("setId", setId);
        return ResultUtils.success(questionPlatformService.saveQuestionSet(data), "题集保存成功");
    }

    @DeleteMapping("/sets/{setId}")
    public BaseResponse<Void> deleteSet(@PathVariable String setId) {
        questionPlatformService.deleteQuestionSet(setId);
        return ResultUtils.success(null, "题集已删除");
    }

    @GetMapping("/questions")
    public BaseResponse<List<Map<String, Object>>> listQuestions(
            @RequestParam(required = false) String setId,
            @RequestParam(required = false) String materialId,
            @RequestParam(required = false) String keyword
    ) {
        return ResultUtils.success(questionPlatformService.listQuestions(setId, materialId, keyword), "查询成功");
    }

    @PostMapping("/questions")
    public BaseResponse<Map<String, Object>> createQuestion(@RequestBody Map<String, Object> payload) {
        return ResultUtils.success(questionPlatformService.saveQuestion(payload), "题目保存成功");
    }

    @PutMapping("/questions/{questionItemId}")
    public BaseResponse<Map<String, Object>> updateQuestion(
            @PathVariable String questionItemId,
            @RequestBody Map<String, Object> payload
    ) {
        Map<String, Object> data = new HashMap<>(payload);
        data.put("questionItemId", questionItemId);
        return ResultUtils.success(questionPlatformService.saveQuestion(data), "题目保存成功");
    }

    @DeleteMapping("/questions/{questionItemId}")
    public BaseResponse<Void> deleteQuestion(@PathVariable String questionItemId) {
        questionPlatformService.deleteQuestion(questionItemId);
        return ResultUtils.success(null, "题目已删除");
    }
}
