package com.a3.multi_agent_backend.service;

import java.util.List;
import java.util.Map;

public interface StageTaskService {

    List<Map<String, Object>> listTasks(String purpose);

    Map<String, Object> getTaskDetail(String taskId, String profileId);

    Map<String, Object> getStudyStats();

    void deleteTask(String taskId);
    void selectTask(String taskId);
}
