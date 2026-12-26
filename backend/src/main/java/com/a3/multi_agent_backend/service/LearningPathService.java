package com.a3.multi_agent_backend.service;

import com.a3.multi_agent_backend.model.dto.DailyPlanFeedbackDTO;
import com.a3.multi_agent_backend.model.dto.LearningAssessmentDTO;
import com.a3.multi_agent_backend.model.dto.PathGenerateDTO;

import java.time.LocalDate;
import java.util.Map;

public interface LearningPathService {

    Map<String, Object> generatePath(PathGenerateDTO pathGenerateDTO);

    Map<String, Object> generatePathDraft(String taskId, String userRequest);

    Map<String, Object> generateAdaptivePathDraft(String taskId, String userRequest);

    Map<String, Object> generatePathDraftWithDates(
            String taskId,
            LocalDate startDate,
            LocalDate endDate
    );

    Map<String, Object> importPathDraft(String taskId, Map<String, Object> payload);

    Map<String, Object> generateDailyPlanDraft(String taskId);

    Map<String, Object> generateDailyPlanUpdateDraft(String taskId, String userRequest);

    Map<String, Object> importDailyPlanDraft(String taskId, Map<String, Object> payload, java.util.Set<java.time.LocalDate> restDates);

    Map<String, Object> importDailyPlanDraft(String taskId, Map<String, Object> payload);

    Map<String, Object> getCurrentPath(String profileId);

    Map<String, Object> getTodayPlan(String profileId);

    Map<String, Object> submitDailyFeedback(DailyPlanFeedbackDTO feedbackDTO);

    Map<String, Object> generateLearningAssessment(LearningAssessmentDTO assessmentDTO);
}
