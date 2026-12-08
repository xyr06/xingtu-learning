package com.a3.multi_agent_backend.model.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class DailyPlanFeedbackDTO {

    @NotBlank(message = "每日计划 ID 不能为空")
    private String dailyPlanId;

    @NotNull(message = "完成比例不能为空")
    @Min(value = 0, message = "完成比例不能小于 0")
    @Max(value = 100, message = "完成比例不能大于 100")
    private Integer completionRate;

    private List<Integer> completedTaskIndexes;

    private String quality;

    private String difficulty;

    @Min(value = 0, message = "实际用时不能小于 0")
    @Max(value = 1440, message = "实际用时不能大于 1440 分钟")
    private Integer actualMinutes;

    @Size(max = 500, message = "学习感受不能超过 500 字")
    private String feedback;
}
