package com.a3.multi_agent_backend.model.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

import java.time.LocalDate;

@Data
public class PathGenerateDTO {

    /**
     * 学习画像 ID；为空时使用当前用户最新画像。
     */
    private String profileId;

    /**
     * 课程名称；为空时优先使用学习画像中的 courseName。
     */
    private String courseName;

    /**
     * 计划开始日期；为空时默认今天。
     */
    private LocalDate startDate;

    /**
     * 计划天数；为空时默认 14 天。
     */
    @Min(value = 1, message = "计划天数不能小于 1")
    @Max(value = 90, message = "计划天数不能大于 90")
    private Integer plannedDays;
}
