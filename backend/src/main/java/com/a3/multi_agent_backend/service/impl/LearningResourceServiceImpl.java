package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.service.LearningResourceService;
import com.a3.multi_agent_backend.service.OssStorageService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class LearningResourceServiceImpl implements LearningResourceService {

    private static final String RESOURCE_TYPE = "video";
    private static final String CATEGORY = "学习视频";
    private static final long MAX_VIDEO_BYTES = 500L * 1024 * 1024;
    private static final Set<String> VIDEO_EXTENSIONS = Set.of("mp4", "mov", "m4v", "webm");

    private final JdbcTemplate jdbcTemplate;
    private final OssStorageService ossStorageService;

    public LearningResourceServiceImpl(JdbcTemplate jdbcTemplate, OssStorageService ossStorageService) {
        this.jdbcTemplate = jdbcTemplate;
        this.ossStorageService = ossStorageService;
    }

    @Override
    @Transactional
    public Map<String, Object> createResource(Map<String, String> form, MultipartFile video) {
        String courseName = required(form.get("courseName"), "请输入所属科目");
        String title = required(form.get("title"), "请输入资源名称");
        validateLength(courseName, 100, "所属科目不能超过100个字符");
        validateLength(title, 200, "资源名称不能超过200个字符");
        validateVideo(video);
        if (!ossStorageService.enabled()) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "OSS 未配置，无法上传学习视频");
        }

        String resourceId = "LR" + UUID.randomUUID().toString().replace("-", "").substring(0, 30);
        String fileName = StringUtils.hasText(video.getOriginalFilename())
                ? Path.of(video.getOriginalFilename()).getFileName().toString()
                : resourceId + ".mp4";
        String extension = extension(fileName);
        String contentType = resolveContentType(video.getContentType(), extension);
        String objectKey = "learning-resources/" + resourceId + "/video." + extension;
        Path tempFile = null;
        String fileUrl = "";
        try {
            tempFile = Files.createTempFile("learning-resource-", "." + extension);
            video.transferTo(tempFile);
            fileUrl = ossStorageService.upload(tempFile, objectKey, contentType);
            if (!StringUtils.hasText(fileUrl)) {
                throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "视频上传 OSS 失败");
            }
            jdbcTemplate.update("""
                    INSERT INTO learning_resource
                        (resource_id, course_name, title, resource_type, category, file_name,
                         file_url, object_key, content_type, file_size, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'published')
                    """, resourceId, courseName, title, RESOURCE_TYPE, CATEGORY, fileName,
                    fileUrl, objectKey, contentType, video.getSize());
        } catch (IOException e) {
            if (StringUtils.hasText(fileUrl)) {
                ossStorageService.delete(objectKey);
            }
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "视频暂存失败：" + e.getMessage());
        } catch (RuntimeException e) {
            if (StringUtils.hasText(fileUrl)) {
                ossStorageService.delete(objectKey);
            }
            throw e;
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Temporary files are also cleaned by the operating system.
                }
            }
        }
        return getResource(resourceId, true);
    }

    @Override
    public List<Map<String, Object>> listResources(String courseName, String keyword, boolean adminView) {
        return listResources(courseName, keyword, adminView, null);
    }

    @Override
    public List<Map<String, Object>> listResources(String courseName, String keyword, boolean adminView, String userId) {
        List<Object> params = new ArrayList<>();
        StringBuilder sql = new StringBuilder("""
                SELECT resource_id resourceId, course_name courseName, title,
                       resource_type resourceType, category, file_name fileName,
                       file_url fileUrl, content_type contentType, file_size fileSize,
                       status, create_time createTime, update_time updateTime
                FROM learning_resource
                WHERE resource_type = 'video'
                """);
        if (!adminView) {
            sql.append(" AND status = 'published'");
        }
        if (StringUtils.hasText(courseName)) {
            sql.append(" AND course_name = ?");
            params.add(courseName.trim());
        }
        if (StringUtils.hasText(keyword)) {
            sql.append(" AND (title LIKE ? OR course_name LIKE ? OR file_name LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            params.add(like);
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY update_time DESC, create_time DESC");
        List<Map<String, Object>> resources = jdbcTemplate.queryForList(sql.toString(), params.toArray());
        if (!adminView && StringUtils.hasText(userId) && !resources.isEmpty()) {
            Set<String> favoriteIds = Set.copyOf(jdbcTemplate.queryForList("""
                    SELECT set_id
                    FROM user_question_library
                    WHERE user_id = ? AND relation_type = 'favorite'
                      AND set_id IN (SELECT resource_id FROM learning_resource)
                    """, String.class, userId));
            resources.forEach(resource -> resource.put(
                    "collected",
                    favoriteIds.contains(String.valueOf(resource.get("resourceId")))
            ));
        } else if (!adminView) {
            resources.forEach(resource -> resource.put("collected", false));
        }
        return resources;
    }

    @Override
    public Map<String, Object> getResource(String resourceId, boolean adminView) {
        String sql = """
                SELECT resource_id resourceId, course_name courseName, title,
                       resource_type resourceType, category, file_name fileName,
                       file_url fileUrl, object_key objectKey, content_type contentType,
                       file_size fileSize, status, create_time createTime, update_time updateTime
                FROM learning_resource
                WHERE resource_id = ?
                """ + (adminView ? "" : " AND status = 'published'");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, resourceId);
        if (rows.isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "学习资源不存在");
        }
        return rows.get(0);
    }

    @Override
    @Transactional
    public Map<String, Object> updateResource(String resourceId, Map<String, String> form) {
        getResource(resourceId, true);
        String courseName = required(form.get("courseName"), "请输入所属科目");
        String title = required(form.get("title"), "请输入资源名称");
        String status = "hidden".equalsIgnoreCase(form.get("status")) ? "hidden" : "published";
        validateLength(courseName, 100, "所属科目不能超过100个字符");
        validateLength(title, 200, "资源名称不能超过200个字符");
        jdbcTemplate.update("""
                UPDATE learning_resource
                SET course_name = ?, title = ?, category = ?, status = ?
                WHERE resource_id = ?
                """, courseName, title, CATEGORY, status, resourceId);
        return getResource(resourceId, true);
    }

    @Override
    @Transactional
    public void deleteResource(String resourceId) {
        Map<String, Object> resource = getResource(resourceId, true);
        int affected = jdbcTemplate.update("DELETE FROM learning_resource WHERE resource_id = ?", resourceId);
        if (affected == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "学习资源不存在");
        }
        String objectKey = String.valueOf(resource.getOrDefault("objectKey", ""));
        if (StringUtils.hasText(objectKey)) {
            ossStorageService.delete(objectKey);
        }
    }

    private void validateVideo(MultipartFile video) {
        if (video == null || video.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请选择学习视频");
        }
        if (video.getSize() > MAX_VIDEO_BYTES) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "学习视频不能超过500MB");
        }
        String fileName = StringUtils.hasText(video.getOriginalFilename()) ? video.getOriginalFilename() : "";
        String extension = extension(fileName);
        String contentType = StringUtils.hasText(video.getContentType())
                ? video.getContentType().toLowerCase(Locale.ROOT)
                : "";
        if (!VIDEO_EXTENSIONS.contains(extension)
                || (!contentType.startsWith("video/") && !"application/octet-stream".equals(contentType))) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "仅支持 MP4、MOV、M4V、WEBM 视频");
        }
    }

    private String resolveContentType(String value, String extension) {
        if (StringUtils.hasText(value) && value.toLowerCase(Locale.ROOT).startsWith("video/")) {
            return value;
        }
        return switch (extension) {
            case "mov" -> "video/quicktime";
            case "webm" -> "video/webm";
            case "m4v" -> "video/x-m4v";
            default -> "video/mp4";
        };
    }

    private String extension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot >= 0 && dot < fileName.length() - 1
                ? fileName.substring(dot + 1).toLowerCase(Locale.ROOT)
                : "";
    }

    private String required(String value, String message) {
        if (!StringUtils.hasText(value)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), message);
        }
        return value.trim();
    }

    private void validateLength(String value, int maxLength, String message) {
        if (value.length() > maxLength) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), message);
        }
    }
}
