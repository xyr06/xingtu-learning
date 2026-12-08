package com.a3.multi_agent_backend.model.vo;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class QuestionMappingResultVO {

    private String courseName;

    private String courseVersion;

    @JsonAlias({"questionMapping", "question_mapping", "questions"})
    private List<QuestionMapping> questionMappings;

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class QuestionMapping {
        private String questionId;
        private Integer chapterNo;
        private String chapterTitle;
        private String questionType;
        private String difficulty;
        private List<String> knowledgePoints;
        private String question;
        private String questionText;
        private String answer;
        private String analysis;
        private String commonErrorReason;
        private List<String> suitableFor;
        private BigDecimal mappingConfidence;
    }
}
