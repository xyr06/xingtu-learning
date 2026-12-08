package com.a3.multi_agent_backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("mistake_record")
public class MistakeRecord {

    @TableId(value = "mistake_id", type = IdType.INPUT)
    private String mistakeId;

    @TableField("user_id")
    private String userId;

    @TableField("daily_plan_id")
    private String dailyPlanId;

    @TableField("record_date")
    private LocalDate recordDate;

    @TableField("knowledge_point")
    private String knowledgePoint;

    @TableField("error_point")
    private String errorPoint;

    private String question;
    private String answer;
    private String analysis;
    private String images;

    @TableField("review_count")
    private Integer reviewCount;

    @TableField("create_time")
    private LocalDateTime createTime;

    @TableField("update_time")
    private LocalDateTime updateTime;
}
