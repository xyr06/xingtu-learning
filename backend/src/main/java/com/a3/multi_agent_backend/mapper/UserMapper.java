package com.a3.multi_agent_backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.a3.multi_agent_backend.model.entity.User;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserMapper extends BaseMapper<User> {
    // 这里什么都不用写，你就已经拥有了增删改查（CRUD）的所有能力！
    // 比如：insert, deleteById, updateById, selectList 等
}