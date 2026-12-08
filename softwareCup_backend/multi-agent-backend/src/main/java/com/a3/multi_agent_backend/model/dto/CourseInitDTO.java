package com.a3.multi_agent_backend.model.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

@Data
public class CourseInitDTO {

    @NotBlank(message = "课程名称不能为空")
    private String courseName;

    private String courseVersion;

    private List<Integer> chapterRange;

    /**
     * 允许重新调用智能体并按唯一键更新数据；不会删除已有数据。
     */
    private Boolean forceRebuild;
}
