package com.a3.multi_agent_backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("question_knowledge_mapping")
public class QuestionKnowledgeMapping {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("course_name")
    private String courseName;

    @TableField("course_version")
    private String courseVersion;

    @TableField("question_id")
    private String questionId;

    @TableField("knowledge_point_name")
    private String knowledgePointName;

    @TableField("mapping_confidence")
    private BigDecimal mappingConfidence;

    @TableField("created_at")
    private LocalDateTime createdAt;
}
