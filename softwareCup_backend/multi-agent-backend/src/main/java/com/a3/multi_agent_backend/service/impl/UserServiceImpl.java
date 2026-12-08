package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.mapper.UserMapper;
import com.a3.multi_agent_backend.model.dto.LoginDTO;
import com.a3.multi_agent_backend.model.dto.RegisterDTO;
import com.a3.multi_agent_backend.model.dto.UpdateUserProfileDTO;
import com.a3.multi_agent_backend.model.entity.User;
import com.a3.multi_agent_backend.model.vo.UserProfileVO;
import com.a3.multi_agent_backend.service.UserService;
import com.a3.multi_agent_backend.service.OssStorageService;
import com.a3.multi_agent_backend.utils.BCryptUtil;
import com.a3.multi_agent_backend.utils.NicknameUtil;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

@Service
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements UserService {

    private static final Set<String> LEARNING_PREFERENCE_OPTIONS = Set.of(
            "图解学习", "视频讲解", "案例驱动", "练习巩固",
            "项目实践", "逐步引导", "先总览后细节", "错题复盘",
            "思维导图", "对比表格", "高频反馈", "安静专注"
    );

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final OssStorageService ossStorageService;
    private final Path avatarRoot;

    public UserServiceImpl(
            OssStorageService ossStorageService,
            @Value("${app.upload-dir:uploads}") String uploadDir
    ) {
        this.ossStorageService = ossStorageService;
        this.avatarRoot = Paths.get(uploadDir).toAbsolutePath().normalize().resolve("avatars");
    }

    // 用户注册
    @Override
    public String register(RegisterDTO registerDTO) {
        if (registerDTO == null
                || !StringUtils.hasText(registerDTO.getMobile())
                || !StringUtils.hasText(registerDTO.getPassword())
                || !StringUtils.hasText(registerDTO.getConfirmPassword())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请填写完整注册信息");
        }

        if (!registerDTO.getPassword().equals(registerDTO.getConfirmPassword())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "两次输入的密码不一致");
        }

        LambdaQueryWrapper<User> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(User::getMobile, registerDTO.getMobile());
        long count = this.count(queryWrapper);
        if (count > 0) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "手机号已注册");
        }

        // 3. 生成专属 AI 风格昵称
        String randomNickname = NicknameUtil.generateRandomNickname();

        User user = new User();
        user.setMobile(registerDTO.getMobile());
        user.setPassword(BCryptUtil.encrypt(registerDTO.getPassword()));
        user.setNickname(randomNickname);

        boolean saved = this.save(user);
        if (!saved) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "注册失败");
        }

        return registerDTO.getMobile();
    }

    // 用户登录
    @Override
    public User login(LoginDTO loginDTO) {
        if (loginDTO == null
                || !StringUtils.hasText(loginDTO.getMobile())
                || !StringUtils.hasText(loginDTO.getPassword())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }

        List<User> users = this.lambdaQuery()
                .eq(User::getMobile, loginDTO.getMobile())
                .last("limit 1")
                .list();
        User user = users.isEmpty() ? null : users.get(0);

        if (user == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "用户不存在");
        }
        if (!BCryptUtil.match(loginDTO.getPassword(), user.getPassword())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "密码错误");
        }
        return user;
    }

     // 获取当前登录用户基础信息
    @Override
    public UserProfileVO getCurrentUserProfile() {
        User user = getCurrentUser();
        return toUserProfileVO(user);
    }

    // 更新当前登录用户个人资料
    @Override
    public UserProfileVO updateCurrentUserProfile(UpdateUserProfileDTO updateUserProfileDTO) {
        if (updateUserProfileDTO == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请填写个人资料");
        }

        User currentUser = getCurrentUser();
        boolean updated = this.lambdaUpdate()
                .eq(User::getId, currentUser.getId())
                .set(User::getNickname, trimToNull(updateUserProfileDTO.getNickname()))
                .set(User::getAvatar, trimToNull(updateUserProfileDTO.getAvatar()))
                .set(User::getBirthDate, updateUserProfileDTO.getBirthDate())
                .set(User::getGender, trimToNull(updateUserProfileDTO.getGender()))
                .set(User::getProvince, trimToNull(updateUserProfileDTO.getProvince()))
                .set(User::getCity, trimToNull(updateUserProfileDTO.getCity()))
                .set(User::getSchoolStage, trimToNull(updateUserProfileDTO.getSchoolStage()))
                .set(User::getSchoolName, trimToNull(updateUserProfileDTO.getSchoolName()))
                .set(User::getGrade, trimToNull(updateUserProfileDTO.getGrade()))
                .set(User::getMajor, trimToNull(updateUserProfileDTO.getMajor()))
                .set(User::getAvailableStudyHours, normalizeStudyHours(updateUserProfileDTO.getAvailableStudyHours()))
                .set(User::getAvailableStudyMinutes, normalizeStudyMinutes(updateUserProfileDTO.getAvailableStudyMinutes()))
                .set(User::getAvailableStudyTime, buildAvailableStudyTime(
                        updateUserProfileDTO.getAvailableStudyHours(),
                        updateUserProfileDTO.getAvailableStudyMinutes()
                ))
                .set(User::getLearningPreference, toJson(updateUserProfileDTO.getLearningPreference()))
                .update();
        if (!updated) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "个人资料保存失败");
        }

        return getCurrentUserProfile();
    }

    @Override
    @Transactional
    public UserProfileVO uploadCurrentUserAvatar(MultipartFile avatar) {
        if (avatar == null || avatar.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请选择头像图片");
        }
        String contentType = StringUtils.hasText(avatar.getContentType())
                ? avatar.getContentType()
                : MediaType.APPLICATION_OCTET_STREAM_VALUE;
        if (!contentType.startsWith("image/")) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "头像必须是图片文件");
        }
        if (avatar.getSize() > 8 * 1024 * 1024L) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "头像图片不能超过 8MB");
        }

        User currentUser = getCurrentUser();
        String extension = avatarExtension(avatar.getOriginalFilename(), contentType);
        String storedName = currentUser.getId() + "-avatar." + extension;
        Path target = avatarRoot.resolve(storedName).normalize();
        if (!target.startsWith(avatarRoot)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "头像文件名不合法");
        }
        try {
            Files.createDirectories(avatarRoot);
            deleteOtherLocalAvatars(currentUser.getId(), storedName);
            Files.copy(avatar.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "头像保存失败");
        }

        String objectKey = "users/avatars/" + currentUser.getId() + "/avatar";
        String avatarUrl = ossStorageService.enabled()
                ? ossStorageService.upload(target, objectKey, contentType)
                : "/user/avatar/" + currentUser.getId() + "/image";
        boolean updated = this.lambdaUpdate()
                .eq(User::getId, currentUser.getId())
                .set(User::getAvatar, avatarUrl)
                .update();
        if (!updated) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "头像保存失败");
        }
        return getCurrentUserProfile();
    }

    @Override
    public Resource loadLocalAvatar(String userId) {
        Path avatarPath = findLocalAvatar(userId);
        try {
            return new UrlResource(avatarPath.toUri());
        } catch (MalformedURLException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "头像读取失败");
        }
    }

    @Override
    public String getAvatarContentType(String userId) {
        Path avatarPath = findLocalAvatar(userId);
        return MediaTypeFactory.getMediaType(avatarPath.getFileName().toString())
                .orElse(MediaType.APPLICATION_OCTET_STREAM)
                .toString();
    }

    private Path findLocalAvatar(String userId) {
        if (!StringUtils.hasText(userId) || userId.contains("/") || userId.contains("\\")) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "用户编号不合法");
        }
        if (!Files.isDirectory(avatarRoot)) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "头像不存在");
        }
        try (Stream<Path> files = Files.list(avatarRoot)) {
            return files
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().startsWith(userId + "-avatar."))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "头像不存在"));
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "头像读取失败");
        }
    }

    private void deleteOtherLocalAvatars(String userId, String keepFileName) throws IOException {
        if (!Files.isDirectory(avatarRoot)) {
            return;
        }
        try (Stream<Path> files = Files.list(avatarRoot)) {
            for (Path path : files.filter(Files::isRegularFile).toList()) {
                String fileName = path.getFileName().toString();
                if (fileName.startsWith(userId + "-avatar.") && !fileName.equals(keepFileName)) {
                    Files.deleteIfExists(path);
                }
            }
        }
    }

    private String avatarExtension(String fileName, String contentType) {
        String extension = "";
        if (StringUtils.hasText(fileName) && fileName.contains(".")) {
            extension = fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase();
        }
        if (Set.of("jpg", "jpeg", "png", "webp", "gif").contains(extension)) {
            return extension;
        }
        return switch (contentType.toLowerCase()) {
            case "image/png" -> "png";
            case "image/webp" -> "webp";
            case "image/gif" -> "gif";
            default -> "jpg";
        };
    }

    // 获取当前登录用户
    private User getCurrentUser() {
        Map<String, Object> map = ThreadLocalUtil.get();
        if (map == null || map.get("id") == null) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "用户未登录");
        }

        User user = baseMapper.selectById(map.get("id").toString());
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "用户不存在");
        }
        return user;
    }

    // 转换用户实体为VO,防止密码泄露
    private UserProfileVO toUserProfileVO(User user) {
        UserProfileVO userVO = new UserProfileVO();
        BeanUtils.copyProperties(user, userVO);
        userVO.setLearningPreference(fromJson(user.getLearningPreference()));
        return userVO;
    }

    // 转换字符串为 JSON 字符串
    private String trimToNull(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        return value.trim();
    }

    private Integer normalizeStudyHours(Integer hours) {
        if (hours == null) {
            return null;
        }
        return Math.max(0, Math.min(hours, 24));
    }

    private Integer normalizeStudyMinutes(Integer minutes) {
        if (minutes == null) {
            return null;
        }
        return Math.max(0, Math.min(minutes, 59));
    }

    private String buildAvailableStudyTime(Integer hours, Integer minutes) {
        Integer normalizedHours = normalizeStudyHours(hours);
        Integer normalizedMinutes = normalizeStudyMinutes(minutes);

        if (normalizedHours == null && normalizedMinutes == null) {
            return null;
        }

        int h = normalizedHours == null ? 0 : normalizedHours;
        int m = normalizedMinutes == null ? 0 : normalizedMinutes;
        if (h <= 0 && m <= 0) {
            return "0分钟";
        }
        if (h <= 0) {
            return m + "分钟";
        }
        if (m <= 0) {
            return h + "小时";
        }
        return h + "小时" + m + "分钟";
    }

    // 转换学习偏好列表为 JSON 字符串
    private String toJson(List<String> list) {
        try {
            if (list == null) {
                return "[]";
            }
            List<String> normalizedList = list.stream()
                    .filter(StringUtils::hasText)
                    .map(String::trim)
                    .distinct()
                    .toList();
            if (normalizedList.size() > 6
                    || normalizedList.stream().anyMatch(item -> !LEARNING_PREFERENCE_OPTIONS.contains(item))) {
                throw new BusinessException(
                        ErrorCode.PARAMS_ERROR.getCode(),
                        "学习偏好必须从预设标签中选择，且最多选择6项"
                );
            }
            return objectMapper.writeValueAsString(normalizedList);
        } catch (BusinessException e) {
            throw e;
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "学习偏好保存失败");
        }
    }

    // 转换 JSON 字符串为学习偏好列表
    private List<String> fromJson(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<>();
        }

        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }
}
