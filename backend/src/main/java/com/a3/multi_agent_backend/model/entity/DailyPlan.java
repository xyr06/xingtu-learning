package com.a3.multi_agent_backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("daily_plan")
public class DailyPlan {

    @TableId(value = "daily_plan_id", type = IdType.INPUT)
    private String dailyPlanId;

    @TableField("path_id")
    private String pathId;

    @TableField("milestone_id")
    private String milestoneId;

    @TableField("plan_date")
    private LocalDate planDate;

    private String title;

    @TableField("knowledge_point")
    private String knowledgePoint;

    private String tasks;

    @TableField("estimated_minutes")
    private Integer estimatedMinutes;

    @TableField("expected_outcome")
    private String expectedOutcome;

    @TableField("resource_suggestions")
    private String resourceSuggestions;

    @TableField(value = "details_json", updateStrategy = com.baomidou.mybatisplus.annotation.FieldStrategy.ALWAYS)
    private String detailsJson;

    private String status;

    @TableField("sort_order")
    private Integer sortOrder;

    @TableField("create_time")
    private LocalDateTime createTime;

    @TableField("update_time")
    private LocalDateTime updateTime;
}
