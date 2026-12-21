package com.a3.multi_agent_backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("daily_plan_feedback")
public class DailyPlanFeedback {

    @TableId(value = "feedback_id", type = IdType.INPUT)
    private String feedbackId;

    @TableField("daily_plan_id")
    private String dailyPlanId;

    @TableField("user_id")
    private String userId;

    @TableField("completion_rate")
    private Integer completionRate;

    @TableField("completed_task_indexes")
    private String completedTaskIndexes;

    private String quality;

    private String feedback;

    private String difficulty;

    @TableField("actual_minutes")
    private Integer actualMinutes;

    @TableField("completed_at")
    private LocalDateTime completedAt;

    @TableField("create_time")
    private LocalDateTime createTime;

    @TableField("update_time")
    private LocalDateTime updateTime;
}
