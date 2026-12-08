package com.a3.multi_agent_backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("learning_path_milestone")
public class LearningPathMilestone {

    @TableId(value = "milestone_id", type = IdType.INPUT)
    private String milestoneId;

    @TableField("path_id")
    private String pathId;

    @TableField("client_key")
    private String clientKey;

    private String type;

    private String title;

    private String target;

    @TableField("details_json")
    private String detailsJson;

    @TableField("plan_date")
    private LocalDate planDate;

    private String color;

    @TableField("sort_order")
    private Integer sortOrder;

    private String status;

    @TableField("create_time")
    private LocalDateTime createTime;

    @TableField("update_time")
    private LocalDateTime updateTime;
}
