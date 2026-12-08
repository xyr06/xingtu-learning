package com.a3.multi_agent_backend.service;

import com.a3.multi_agent_backend.model.dto.LoginDTO;
import com.a3.multi_agent_backend.model.dto.RegisterDTO;
import com.a3.multi_agent_backend.model.dto.UpdateUserProfileDTO;
import com.a3.multi_agent_backend.model.entity.User;
import com.a3.multi_agent_backend.model.vo.UserProfileVO;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

/**
 * 用户业务接口
 */
public interface UserService extends IService<User> {

    // 用户注册
    String register(RegisterDTO registerDTO);

    // 用户登录
    User login(LoginDTO loginDTO);

    //获取当前登录用户基础信息
    UserProfileVO getCurrentUserProfile();

    // 更新当前登录用户个人资料
    UserProfileVO updateCurrentUserProfile(UpdateUserProfileDTO updateUserProfileDTO);

    UserProfileVO uploadCurrentUserAvatar(MultipartFile avatar);

    Resource loadLocalAvatar(String userId);

    String getAvatarContentType(String userId);
}
