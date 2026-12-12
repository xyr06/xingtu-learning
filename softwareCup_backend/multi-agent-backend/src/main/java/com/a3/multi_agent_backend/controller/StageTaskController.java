package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.service.StageTaskService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/tasks")
public class StageTaskController {
    @org.springframework.web.bind.annotation.PostMapping("/{taskId}/select")
    public BaseResponse<Boolean> selectTask(@PathVariable String taskId) {
        stageTaskService.selectTask(taskId);
        return ResultUtils.success(true,"已切换当前学习任务");
    }

    private final StageTaskService stageTaskService;

    public StageTaskController(StageTaskService stageTaskService) {
        this.stageTaskService = stageTaskService;
    }

    @GetMapping
    public BaseResponse<List<Map<String, Object>>> listTasks(
            @RequestParam(required = false) String purpose) {
        return ResultUtils.success(stageTaskService.listTasks(purpose), "查询成功");
    }

    @GetMapping("/detail")
    public BaseResponse<Map<String, Object>> getTaskDetail(
            @RequestParam(required = false) String taskId,
            @RequestParam(required = false) String profileId) {
        return ResultUtils.success(stageTaskService.getTaskDetail(taskId, profileId), "查询成功");
    }

    @GetMapping("/study-stats")
    public BaseResponse<Map<String, Object>> getStudyStats() {
        return ResultUtils.success(stageTaskService.getStudyStats(), "查询成功");
    }

    @DeleteMapping("/{taskId}")
    public BaseResponse<Boolean> deleteTask(@PathVariable String taskId) {
        stageTaskService.deleteTask(taskId);
        return ResultUtils.success(true, "删除成功");
    }
}
