package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.model.dto.BuildProfileDTO;
import com.a3.multi_agent_backend.model.dto.ProfileResumeDTO;
import com.a3.multi_agent_backend.model.dto.UpdateProfileDTO;
import com.a3.multi_agent_backend.service.LearningProfileService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/profile")
public class ProfileController {

    @Autowired
    private LearningProfileService learningProfileService;
    @Autowired
    private com.a3.multi_agent_backend.agent.credential.AgentModelConfigService modelConfigs;

    //构建学习画像
    @PostMapping("/build")
    public BaseResponse<Map<String, Object>> buildProfile(@Valid @RequestBody BuildProfileDTO buildProfileDTO) {
        modelConfigs.requireEnabled();

        Map<String, Object> data = learningProfileService.buildProfile(buildProfileDTO);
        if (Boolean.TRUE.equals(data.get("needReply"))) {
            return ResultUtils.success(data, "请继续补充信息");
        }
        return ResultUtils.success(data, "学习画像构建成功");
    }

    //如果信息不全，补充信息
    @PostMapping("/resume")
    public BaseResponse<Map<String, Object>> resumeBuildProfile(@Valid @RequestBody ProfileResumeDTO resumeDTO) {
        modelConfigs.requireEnabled();

        Map<String, Object> data = learningProfileService.resumeBuildProfile(resumeDTO);

        if (Boolean.TRUE.equals(data.get("needReply"))) {
            return ResultUtils.success(data, "请继续补充信息");
        }

        return ResultUtils.success(data, "学习画像构建成功");
    }

    //更新学习画像
    @PostMapping("/update")
    public BaseResponse<Map<String, Object>> updateProfile(@Valid @RequestBody UpdateProfileDTO updateProfileDTO) {
        modelConfigs.requireEnabled();

        Map<String, Object> data = learningProfileService.updateProfile(updateProfileDTO);

        return ResultUtils.success(data, "学习画像更新成功");
    }

    //查询当前用户阶段目标历史
    @GetMapping("/history")
    public BaseResponse<Map<String, Object>> listProfileHistory() {

        return ResultUtils.success(learningProfileService.listProfileHistory(), "查询成功");
    }

    //查询阶段目标详情
    @GetMapping("/detail")
    public BaseResponse<Map<String, Object>> getProfileDetail(@RequestParam String profileId) {

        return ResultUtils.success(learningProfileService.getProfileDetail(profileId), "查询成功");
    }

    @GetMapping("/versions")
    public BaseResponse<List<Map<String, Object>>> listProfileVersions(@RequestParam String taskId) {
        return ResultUtils.success(learningProfileService.listProfileVersions(taskId), "查询成功");
    }

    @PostMapping("/versions/{versionId}/planning-action")
    public BaseResponse<Map<String, Object>> recordPlanningAction(
            @PathVariable String versionId,
            @RequestBody Map<String, Object> request
    ) {
        String action = request == null || request.get("planningAction") == null
                ? ""
                : String.valueOf(request.get("planningAction"));
        return ResultUtils.success(
                learningProfileService.recordPlanningAction(versionId, action),
                "画像联动选择已记录"
        );
    }
}
