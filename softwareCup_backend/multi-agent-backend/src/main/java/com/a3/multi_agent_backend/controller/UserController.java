package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.model.dto.LoginDTO;
import com.a3.multi_agent_backend.model.dto.RegisterDTO;
import com.a3.multi_agent_backend.model.dto.UpdateUserProfileDTO;
import com.a3.multi_agent_backend.model.entity.User;
import com.a3.multi_agent_backend.model.vo.UserProfileVO;
import com.a3.multi_agent_backend.service.UserService;
import com.a3.multi_agent_backend.utils.JwtUtil;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/user")
@Slf4j
public class UserController {

    @Autowired
    private UserService userService;

    @Autowired
    private JwtUtil jwtUtil;

    // 用户注册
    @PostMapping("/register")
    public BaseResponse<Map<String, String>> register(@Valid @RequestBody RegisterDTO registerDTO) {
        String mobile = userService.register(registerDTO);
        Map<String, String> data = new HashMap<>();
        data.put("mobile", mobile);
        return ResultUtils.success(data);
    }

    // 用户登录
    @PostMapping("/login")
    public BaseResponse<Map<String, String>> login(@Valid @RequestBody LoginDTO loginDTO, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "private, no-store");
        try {
            User user = userService.login(loginDTO);
            if (user == null) {
                throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "登录失败");
            }

            Map<String, Object> claims = new HashMap<>();
            claims.put("id", user.getId());
            claims.put("mobile", user.getMobile());

            String token = jwtUtil.genToken(claims);

            Map<String, String> data = new HashMap<>();
            data.put("userId", user.getId());
            data.put("token", token);

            return ResultUtils.success(data);
        } catch (BusinessException e) {
            throw e;
        } catch (RuntimeException e) {
            log.error("Login failed unexpectedly, mobile={}", loginDTO == null ? null : loginDTO.getMobile(), e);
            if (hasCause(e, "CannotGetJdbcConnectionException")
                    || hasCause(e, "CommunicationsException")
                    || hasCause(e, "CJCommunicationsException")) {
                throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "数据库连接失败，请检查 DB_URL 或数据库网络");
            }
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "登录服务异常，请检查后端日志");
        }
    }

    private boolean hasCause(Throwable error, String simpleClassName) {
        Throwable cursor = error;
        while (cursor != null) {
            if (cursor.getClass().getSimpleName().equals(simpleClassName)) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    // 退出登录
    @PostMapping("/logout")
    public BaseResponse<Void> logout() {
        // 后端不需要做任何实质性的销毁动作
        // 只要能进到这个方法，说明拦截器已经放行了（Token是合法的）
        // 直接告诉前端：“我收到了，你把本地票撕了吧”
        return ResultUtils.success("退出登录成功");
    }

    // 获取当前登录用户基础信息
    @GetMapping("/profile")
    public BaseResponse<UserProfileVO> getCurrentUserProfile(){
        UserProfileVO userVO = userService.getCurrentUserProfile();
        return ResultUtils.success(userVO,"查询成功");
    }

    // 更新当前登录用户个人资料
    @PutMapping("/profile")
    public BaseResponse<UserProfileVO> updateCurrentUserProfile(@RequestBody UpdateUserProfileDTO updateUserProfileDTO) {
        UserProfileVO userVO = userService.updateCurrentUserProfile(updateUserProfileDTO);
        return ResultUtils.success(userVO, "保存成功");
    }

    @PostMapping(value = "/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public BaseResponse<UserProfileVO> uploadCurrentUserAvatar(@RequestParam("avatar") MultipartFile avatar) {
        return ResultUtils.success(userService.uploadCurrentUserAvatar(avatar), "头像上传成功");
    }

    @GetMapping("/avatar/{userId}/image")
    public ResponseEntity<Resource> getAvatarImage(@PathVariable String userId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("Pragma", "no-cache")
                .contentType(MediaType.parseMediaType(userService.getAvatarContentType(userId)))
                .body(userService.loadLocalAvatar(userId));
    }
}
