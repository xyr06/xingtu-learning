package com.a3.multi_agent_backend.model.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ProfileResumeDTO {
    @NotBlank(message = "事件ID不能为空")
    private String eventId;

    @NotBlank(message = "补充回答不能为空")
    private String answer;
}
