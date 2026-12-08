package com.a3.multi_agent_backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("stage_task")
public class StageTask {

    @TableId(value = "task_id", type = IdType.INPUT)
    private String taskId;

    @TableField("user_id")
    private String userId;

    private String title;

    @TableField("course_name")
    private String courseName;

    @TableField("profile_id")
    private String profileId;

    @TableField("path_id")
    private String pathId;

    @TableField("path_start_date")
    private LocalDate pathStartDate;

    @TableField("path_end_date")
    private LocalDate pathEndDate;

    @TableField("planned_days")
    private Integer plannedDays;

    private String status;

    @TableField("create_time")
    private LocalDateTime createTime;

    @TableField("update_time")
    private LocalDateTime updateTime;
}
