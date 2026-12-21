package com.a3.multi_agent_backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("knowledge_prerequisite")
public class KnowledgePrerequisite {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("course_name")
    private String courseName;

    @TableField("course_version")
    private String courseVersion;

    @TableField("knowledge_point_name")
    private String knowledgePointName;

    @TableField("prerequisite_name")
    private String prerequisiteName;

    @TableField("relation_type")
    private String relationType;

    @TableField("created_at")
    private LocalDateTime createdAt;
}
