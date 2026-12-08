package com.a3.multi_agent_backend.model.vo;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class DailyPlanAgentResultVO {

    @JsonAlias("schema_version")
    private String schemaVersion;

    @JsonProperty("is_valid")
    @JsonAlias("isValid")
    private Boolean isValid;

    private String message;

    @JsonAlias("generation_summary")
    private String generationSummary;

    /**
     * 更新每日计划时允许智能体提出新的结束日期；未返回时由 dailyPlans
     * 中的最大日期推导。正式导入仍会重新校验，不能突破 90 天总周期。
     */
    @JsonAlias({"end_date", "pathEndDate", "proposedEndDate"})
    private LocalDate endDate;

    @JsonAlias({"planned_days", "proposedPlannedDays"})
    private Integer plannedDays;

    @JsonAlias("daily_plans")
    private List<PathAgentResultVO.DailyPlanItem> dailyPlans;
}
