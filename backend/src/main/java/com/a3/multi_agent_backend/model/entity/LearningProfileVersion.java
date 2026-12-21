package com.a3.multi_agent_backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("learning_profile_version")
public class LearningProfileVersion {

    @TableId(value = "version_id", type = IdType.INPUT)
    private String versionId;

    @TableField("task_id")
    private String taskId;

    @TableField("profile_id")
    private String profileId;

    @TableField("user_id")
    private String userId;

    private Integer version;

    private String title;

    private String source;

    @TableField("snapshot_json")
    private String snapshotJson;

    @TableField("create_time")
    private LocalDateTime createTime;
}
