package com.a3.multi_agent_backend.model.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

@Data
public class UpdateProfileDTO {
    @NotBlank(message = "用户输入的内容不能为空")
    private String inputText;

    //指定需要更新的字段列表，不传则由智能体自动识别
    private List<String> updateFields;

}
