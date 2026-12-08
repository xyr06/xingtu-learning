package com.a3.multi_agent_backend.model.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

@Data
public class LearningAssessmentDTO {

    @NotBlank(message = "每日计划 ID 不能为空")
    private String dailyPlanId;

    @Min(value = 0, message = "完成比例不能小于 0")
    @Max(value = 100, message = "完成比例不能大于 100")
    private Integer completionRate;

    private List<Integer> completedTaskIndexes;
}
