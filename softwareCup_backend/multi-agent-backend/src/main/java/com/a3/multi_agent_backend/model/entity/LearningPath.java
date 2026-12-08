package com.a3.multi_agent_backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("learning_path")
public class LearningPath {

    @TableId(value = "path_id", type = IdType.INPUT)
    private String pathId;

    @TableField("profile_id")
    private String profileId;

    @TableField("user_id")
    private String userId;

    @TableField("course_name")
    private String courseName;

    private String status;

    private String overview;

    @TableField("start_date")
    private LocalDate startDate;

    @TableField("end_date")
    private LocalDate endDate;

    @TableField("planned_days")
    private Integer plannedDays;

    private Integer version;

    private String source;

    @TableField("is_current")
    private Integer isCurrent;

    @TableField("raw_agent_result")
    private String rawAgentResult;

    @TableField("create_time")
    private LocalDateTime createTime;

    @TableField("update_time")
    private LocalDateTime updateTime;
}
