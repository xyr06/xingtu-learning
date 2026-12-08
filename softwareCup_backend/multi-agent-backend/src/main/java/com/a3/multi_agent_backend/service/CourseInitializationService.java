package com.a3.multi_agent_backend.service;

import com.a3.multi_agent_backend.model.dto.CourseInitDTO;
import com.a3.multi_agent_backend.model.dto.CourseKnowledgeImportDTO;

import java.util.Map;

public interface CourseInitializationService {

    Map<String, Object> initializeCourse(CourseInitDTO courseInitDTO);

    Map<String, Object> importCourseKnowledge(CourseKnowledgeImportDTO importDTO);

    Map<String, Object> getInitStatus(String courseName, String courseVersion);
}
