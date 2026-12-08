package com.a3.multi_agent_backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("agent_call_log")
public class AgentCallLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("request_id")
    private String requestId;

    @TableField("agent_name")
    private String agentName;

    @TableField("workflow_id")
    private String workflowId;

    @TableField("course_name")
    private String courseName;

    @TableField("course_version")
    private String courseVersion;

    @TableField("input_json")
    private String inputJson;

    @TableField("output_json")
    private String outputJson;

    private String status;

    @TableField("error_message")
    private String errorMessage;

    @TableField("cost_ms")
    private Long costMs;

    @TableField("created_at")
    private LocalDateTime createdAt;
}
