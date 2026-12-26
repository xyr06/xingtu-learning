package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.model.dto.DailyPlanFeedbackDTO;
import com.a3.multi_agent_backend.model.dto.LearningAssessmentDTO;
import com.a3.multi_agent_backend.model.dto.PathGenerateDTO;
import com.a3.multi_agent_backend.service.LearningPathService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/path")
public class LearningPathController {

    @Autowired
    private LearningPathService learningPathService;
    @Autowired
    private com.a3.multi_agent_backend.agent.v2.LegacyPathReader legacyPathReader;
    @Autowired
    private com.a3.multi_agent_backend.agent.planning.StudyDayGuide studyDayGuide;
    @Autowired
    private com.a3.multi_agent_backend.agent.credential.AgentModelConfigService modelConfigs;

    @PostMapping("/generate")
    public BaseResponse<Map<String, Object>> generatePath(
            @Valid @RequestBody PathGenerateDTO pathGenerateDTO) {
        modelConfigs.requireEnabled();
        return ResultUtils.success(learningPathService.generatePath(pathGenerateDTO), "学习路径生成成功");
    }

    @GetMapping("/current")
    public BaseResponse<Map<String, Object>> getCurrentPath(
            @RequestParam(required = false) String profileId) {

        var projection=legacyPathReader.read(profileId,false);
        if(projection!=null) return ResultUtils.success(projection,"只读学习路径");
        return ResultUtils.success(learningPathService.getCurrentPath(profileId), "查询成功");
    }

    @GetMapping("/today")
    public BaseResponse<Map<String, Object>> getTodayPlan(
            @RequestParam(required = false) String profileId) {
        var projection=legacyPathReader.read(profileId,true);
        if(projection!=null) return ResultUtils.success(projection,"只读今日计划");
        return ResultUtils.success(learningPathService.getTodayPlan(profileId), "查询成功");
    }

    @PostMapping("/study-day/guide")
    public BaseResponse<com.fasterxml.jackson.databind.JsonNode> studyDayGuide(@RequestParam String profileId,
                                                                                @RequestParam String dailyPlanId) {
        var projection=legacyPathReader.guide(profileId,dailyPlanId);
        if(projection!=null) return ResultUtils.success(projection,"只读学习内容");
        modelConfigs.requireEnabled();
        Map<String,Object> claims = com.a3.multi_agent_backend.utils.ThreadLocalUtil.get();
        if (claims == null || claims.get("id") == null) throw new com.a3.multi_agent_backend.common.BusinessException(401, "请先登录");
        return ResultUtils.success(studyDayGuide.prepare(claims.get("id").toString(), profileId, dailyPlanId), "学习内容已准备");
    }

    @PostMapping("/daily-feedback")
    public BaseResponse<Map<String, Object>> submitDailyFeedback(
            @Valid @RequestBody DailyPlanFeedbackDTO feedbackDTO) {

        return ResultUtils.success(
                learningPathService.submitDailyFeedback(feedbackDTO),
                "完成反馈提交成功"
        );
    }

    @PostMapping("/learning-assessment")
    public BaseResponse<Map<String, Object>> generateLearningAssessment(
            @Valid @RequestBody LearningAssessmentDTO assessmentDTO) {
        modelConfigs.requireEnabled();
        return ResultUtils.success(
                learningPathService.generateLearningAssessment(assessmentDTO),
                "学习评估生成成功"
        );
    }
}
