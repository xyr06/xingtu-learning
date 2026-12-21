package com.a3.multi_agent_backend.model.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class StudyNoteSaveDTO {

    private String dailyPlanId;

    @NotNull(message = "记录日期不能为空")
    private LocalDate recordDate;

    @NotBlank(message = "笔记标题不能为空")
    @Size(max = 100, message = "笔记标题不能超过 100 字")
    private String title;

    @NotBlank(message = "笔记正文不能为空")
    @Size(max = 3000, message = "笔记正文不能超过 3000 字")
    private String content;

    @Size(max = 6, message = "笔记图片不能超过 6 张")
    private List<@Size(max = 1000, message = "图片地址过长") String> images = new ArrayList<>();
}
