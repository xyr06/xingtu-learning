package com.a3.multi_agent_backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("question_bank")
public class QuestionBank {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("question_id")
    private String questionId;

    @TableField("course_name")
    private String courseName;

    @TableField("course_version")
    private String courseVersion;

    @TableField("chapter_no")
    private Integer chapterNo;

    @TableField("chapter_title")
    private String chapterTitle;

    @TableField("question_type")
    private String questionType;

    private String difficulty;

    @TableField("question_text")
    private String questionText;

    private String answer;

    private String analysis;

    @TableField("common_error_reason")
    private String commonErrorReason;

    @TableField("suitable_for")
    private String suitableFor;

    @TableField("raw_json")
    private String rawJson;

    @TableField("created_at")
    private LocalDateTime createdAt;

    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
