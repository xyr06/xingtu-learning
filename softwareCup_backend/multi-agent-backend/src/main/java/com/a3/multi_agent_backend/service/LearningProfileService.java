package com.a3.multi_agent_backend.service;

import com.a3.multi_agent_backend.model.dto.BuildProfileDTO;
import com.a3.multi_agent_backend.model.dto.ProfileResumeDTO;
import com.a3.multi_agent_backend.model.dto.UpdateProfileDTO;
import com.a3.multi_agent_backend.model.entity.LearningProfile;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;
import java.util.Map;

public interface LearningProfileService extends IService<LearningProfile> {

    //构建学习画像
    Map<String, Object> buildProfile(BuildProfileDTO buildProfileDTO);

    //如果信息不全，补充信息
    Map<String, Object> resumeBuildProfile(ProfileResumeDTO resumeDTO);

    //更新学习画像
    Map<String, Object> updateProfile(UpdateProfileDTO updateProfileDTO);

    Map<String, Object> updateProfileDraft(String taskId, String inputText);

    Map<String, Object> updateProfileDraft(Map<String, Object> currentDraft, String inputText);

    Map<String, Object> importProfileDraft(Map<String, Object> payload, String operationType, String targetTaskId);

    /**
     * Records the planning action finally applied after a profile update.
     */
    Map<String, Object> recordPlanningAction(String versionId, String planningAction);

    Map<String, Object> recordPlanningAction(String versionId,
                                             String planningAction,
                                             String expectedTaskId);

    void recordLatestPlanningAction(String taskId, String planningAction);

    //查询当前用户阶段目标历史
    Map<String, Object> listProfileHistory();

    //查询阶段目标详情
    Map<String, Object> getProfileDetail(String profileId);

    //查询某个阶段任务中所有已确认导入的画像版本
    List<Map<String, Object>> listProfileVersions(String taskId);
}
