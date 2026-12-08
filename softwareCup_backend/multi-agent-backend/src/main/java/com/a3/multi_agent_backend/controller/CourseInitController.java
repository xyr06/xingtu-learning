package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.model.dto.CourseInitDTO;
import com.a3.multi_agent_backend.model.dto.CourseKnowledgeImportDTO;
import com.a3.multi_agent_backend.service.CourseInitializationService;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 课程初始化与知识导入属维护方管理能力（D2）：
 * 管理功能关闭时整组路由不注册（默认验收态 404）；
 * 启用时由 {@code AdminAuthorizationInterceptor} 要求管理员授权。
 */
@RestController
@ConditionalOnProperty(name = "app.admin.enabled", havingValue = "true")
@RequestMapping("/admin/course/init")
public class CourseInitController {

    private final CourseInitializationService courseInitializationService;

    public CourseInitController(CourseInitializationService courseInitializationService) {
        this.courseInitializationService = courseInitializationService;
    }

    @PostMapping
    public BaseResponse<Map<String, Object>> initializeCourse(@Valid @RequestBody CourseInitDTO courseInitDTO) {
        return ResultUtils.success(courseInitializationService.initializeCourse(courseInitDTO), "课程初始化完成");
    }

    @PostMapping("/import")
    public BaseResponse<Map<String, Object>> importCourseKnowledge(@Valid @RequestBody CourseKnowledgeImportDTO importDTO) {
        return ResultUtils.success(courseInitializationService.importCourseKnowledge(importDTO), "导入成功");
    }

    @GetMapping("/status")
    public BaseResponse<Map<String, Object>> getInitStatus(@RequestParam String courseName,
                                                           @RequestParam(required = false) String courseVersion) {
        return ResultUtils.success(courseInitializationService.getInitStatus(courseName, courseVersion), "查询成功");
    }
}
