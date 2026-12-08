package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.service.LearningResourceService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "app.admin.enabled", havingValue = "true")
@RestController
@RequestMapping("/admin/learning-resources")
public class AdminLearningResourceController {

    private final LearningResourceService learningResourceService;

    public AdminLearningResourceController(LearningResourceService learningResourceService) {
        this.learningResourceService = learningResourceService;
    }

    @GetMapping
    public BaseResponse<List<Map<String, Object>>> listResources(
            @RequestParam(required = false) String courseName,
            @RequestParam(required = false) String keyword
    ) {
        return ResultUtils.success(
                learningResourceService.listResources(courseName, keyword, true),
                "查询成功"
        );
    }

    @GetMapping("/{resourceId}")
    public BaseResponse<Map<String, Object>> getResource(@PathVariable String resourceId) {
        return ResultUtils.success(learningResourceService.getResource(resourceId, true), "查询成功");
    }

    @PostMapping
    public BaseResponse<Map<String, Object>> createResource(
            @RequestParam Map<String, String> form,
            @RequestParam("video") MultipartFile video
    ) {
        return ResultUtils.success(learningResourceService.createResource(form, video), "学习视频上传成功");
    }

    @PutMapping("/{resourceId}")
    public BaseResponse<Map<String, Object>> updateResource(
            @PathVariable String resourceId,
            @RequestParam Map<String, String> form
    ) {
        return ResultUtils.success(learningResourceService.updateResource(resourceId, form), "学习资源保存成功");
    }

    @DeleteMapping("/{resourceId}")
    public BaseResponse<Void> deleteResource(@PathVariable String resourceId) {
        learningResourceService.deleteResource(resourceId);
        return ResultUtils.success(null, "学习资源已删除");
    }
}
