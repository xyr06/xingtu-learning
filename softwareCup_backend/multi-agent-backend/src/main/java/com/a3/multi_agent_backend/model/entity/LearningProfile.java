package com.a3.multi_agent_backend.model.entity;


import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("learning_profile")
public class LearningProfile {

    @TableId(value = "profile_id", type = IdType.INPUT)
    private String profileId;

    @TableField("user_id")
    private String userId;

    @TableField("course_name")
    private String courseName;

    private String major;

    private String grade;

    @TableField("learning_goal")
    private String learningGoal;

    @TableField("foundation_level")
    private String foundationLevel;

    @TableField("learning_history")
    private String learningHistory;

    @TableField("weak_points")
    private String weakPoints;

    @TableField("cognitive_style")
    private String cognitiveStyle;

    @TableField("error_preference")
    private String errorPreference;

    @TableField("resource_preference")
    private String resourcePreference;

    @TableField("available_time")
    private String availableTime;

    @TableField("is_current")
    private Integer isCurrent;

    @TableField("create_time")
    private LocalDateTime createTime;

    @TableField("update_time")
    private LocalDateTime updateTime;
}
