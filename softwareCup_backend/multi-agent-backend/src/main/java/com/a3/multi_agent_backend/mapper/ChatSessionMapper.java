package com.a3.multi_agent_backend.mapper;

import com.a3.multi_agent_backend.model.entity.ChatSession;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ChatSessionMapper extends BaseMapper<ChatSession> {
    @Select("""
            SELECT id, user_id AS userId, title, create_time AS createTime, update_time AS updateTime
            FROM chat_session WHERE id = #{sessionId} AND user_id = #{userId} FOR UPDATE
            """)
    ChatSession selectOwnedForUpdate(@Param("sessionId") String sessionId, @Param("userId") String userId);
}
