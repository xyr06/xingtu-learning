package com.a3.multi_agent_backend.service;

import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

public interface LearningResourceService {

    Map<String, Object> createResource(Map<String, String> form, MultipartFile video);

    List<Map<String, Object>> listResources(String courseName, String keyword, boolean adminView);

    List<Map<String, Object>> listResources(String courseName, String keyword, boolean adminView, String userId);

    Map<String, Object> getResource(String resourceId, boolean adminView);

    Map<String, Object> updateResource(String resourceId, Map<String, String> form);

    void deleteResource(String resourceId);
}
