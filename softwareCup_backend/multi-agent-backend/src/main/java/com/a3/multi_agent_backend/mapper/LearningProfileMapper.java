package com.a3.multi_agent_backend.mapper;

import com.a3.multi_agent_backend.model.entity.LearningProfile;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface LearningProfileMapper extends BaseMapper<LearningProfile> {
    @Delete("DELETE FROM agent_profile_plan_settings WHERE profile_id = #{profileId}")
    void deleteAgentPlanSettings(@Param("profileId") String profileId);
}
