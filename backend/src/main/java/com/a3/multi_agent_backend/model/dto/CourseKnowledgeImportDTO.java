package com.a3.multi_agent_backend.model.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class CourseKnowledgeImportDTO {

    @NotBlank(message = "courseName is required")
    private String courseName;

    private String courseVersion;

    private JsonNode graphJson;

    private JsonNode chapter;

    private JsonNode chapters;
}
