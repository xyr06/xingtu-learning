package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.service.LearningResourceService;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/learning-resources")
public class LearningResourceController {

    private final LearningResourceService learningResourceService;

    public LearningResourceController(LearningResourceService learningResourceService) {
        this.learningResourceService = learningResourceService;
    }

    @GetMapping
    public BaseResponse<List<Map<String, Object>>> listResources(
            @RequestParam(required = false) String courseName,
            @RequestParam(required = false) String keyword
    ) {
        return ResultUtils.success(
                learningResourceService.listResources(courseName, keyword, false, getCurrentUserId()),
                "查询成功"
        );
    }

    @GetMapping("/{resourceId}")
    public BaseResponse<Map<String, Object>> getResource(@PathVariable String resourceId) {
        return ResultUtils.success(learningResourceService.getResource(resourceId, false), "查询成功");
    }

    private String getCurrentUserId() {
        Map<String, Object> userMap = ThreadLocalUtil.get();
        if (userMap == null || userMap.get("id") == null) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "用户未登录");
        }
        return userMap.get("id").toString();
    }
}
