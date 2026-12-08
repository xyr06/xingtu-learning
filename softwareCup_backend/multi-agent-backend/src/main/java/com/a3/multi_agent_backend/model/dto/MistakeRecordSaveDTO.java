package com.a3.multi_agent_backend.model.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class MistakeRecordSaveDTO {

    private String dailyPlanId;

    @NotNull(message = "记录日期不能为空")
    private LocalDate recordDate;

    @NotBlank(message = "知识点不能为空")
    @Size(max = 100, message = "知识点不能超过 100 字")
    private String knowledgePoint;

    @NotBlank(message = "易错点不能为空")
    @Size(max = 500, message = "易错点不能超过 500 字")
    private String errorPoint;

    @NotBlank(message = "题目不能为空")
    @Size(max = 2000, message = "题目不能超过 2000 字")
    private String question;

    @Size(max = 3000, message = "答案不能超过 3000 字")
    private String answer;

    @NotBlank(message = "解析不能为空")
    @Size(max = 3000, message = "解析不能超过 3000 字")
    private String analysis;

    @Size(max = 6, message = "错题图片不能超过 6 张")
    private List<@Size(max = 1000, message = "图片地址过长") String> images = new ArrayList<>();
}
