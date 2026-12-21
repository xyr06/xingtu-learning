package com.a3.multi_agent_backend.model.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;


@Data
public class BuildProfileDTO {

    @NotBlank(message = "用户输入内容不能为空")
    private String inputText;

}
