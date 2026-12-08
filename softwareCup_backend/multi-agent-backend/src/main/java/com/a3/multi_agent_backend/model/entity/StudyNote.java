package com.a3.multi_agent_backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("study_note")
public class StudyNote {

    @TableId(value = "note_id", type = IdType.INPUT)
    private String noteId;

    @TableField("user_id")
    private String userId;

    @TableField("daily_plan_id")
    private String dailyPlanId;

    @TableField("record_date")
    private LocalDate recordDate;

    private String title;
    private String content;
    private String images;

    @TableField("create_time")
    private LocalDateTime createTime;

    @TableField("update_time")
    private LocalDateTime updateTime;
}
