package com.a3.multi_agent_backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("course_knowledge_point")
public class CourseKnowledgePoint {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("knowledge_point_id")
    private String knowledgePointId;

    @TableField("course_name")
    private String courseName;

    @TableField("course_version")
    private String courseVersion;

    @TableField("chapter_no")
    private Integer chapterNo;

    @TableField("chapter_title")
    private String chapterTitle;

    private String name;

    private String summary;

    private String difficulty;

    private String importance;

    @TableField("common_mistakes")
    private String commonMistakes;

    @TableField("resource_types")
    private String resourceTypes;

    @TableField("raw_json")
    private String rawJson;

    @TableField("created_at")
    private LocalDateTime createdAt;

    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
