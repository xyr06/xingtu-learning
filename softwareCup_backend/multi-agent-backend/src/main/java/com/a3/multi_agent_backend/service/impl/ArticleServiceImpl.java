package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.service.ArticleService;
import com.a3.multi_agent_backend.service.OssStorageService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.jdbc.core.JdbcTemplate;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class ArticleServiceImpl implements ArticleService {

    private final JdbcTemplate jdbcTemplate;
    private final OssStorageService ossStorageService;
    private final Path articleImageRoot;

    public ArticleServiceImpl(
            JdbcTemplate jdbcTemplate,
            OssStorageService ossStorageService,
            @Value("${app.upload-dir:uploads}") String uploadDir
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.ossStorageService = ossStorageService;
        this.articleImageRoot = Paths.get(uploadDir).toAbsolutePath().normalize().resolve("articles");
    }

    @Override
    @Transactional
    public Map<String, Object> createArticle(Map<String, String> form, MultipartFile image) {
        String title = required(form.get("title"), "请输入文章标题");
        String content = required(form.get("content"), "请输入文章内容");
        String type = required(form.get("type"), "请输入文章类型");
        String articleId = generateId("ART");
        String articleNo = "ART" + LocalDate.now().toString().replace("-", "") + "-"
                + articleId.substring(articleId.length() - 6);
        StoredImage storedImage = storeImage(articleId, image, null);

        jdbcTemplate.update("""
                INSERT INTO article
                    (article_id, article_no, title, content, type, image_url, image_object_key,
                     image_file_name, image_path, image_content_type)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                articleId,
                articleNo,
                title,
                content,
                type,
                storedImage.url(),
                storedImage.objectKey(),
                storedImage.fileName(),
                storedImage.path(),
                storedImage.contentType()
        );
        syncArticleAssets(articleId, form.get("assetIds"));
        return getArticle(articleId);
    }

    @Override
    @Transactional
    public Map<String, Object> updateArticle(String articleId, Map<String, String> form, MultipartFile image) {
        getArticle(articleId);
        String title = required(form.get("title"), "请输入文章标题");
        String content = required(form.get("content"), "请输入文章内容");
        String type = required(form.get("type"), "请输入文章类型");
        if (image != null && !image.isEmpty()) {
            StoredImage storedImage = storeImage(articleId, image, getImageUrl(articleId));
            jdbcTemplate.update("""
                    UPDATE article
                    SET title = ?, content = ?, type = ?, image_url = ?, image_object_key = ?,
                        image_file_name = ?, image_path = ?, image_content_type = ?
                    WHERE article_id = ?
                    """,
                    title,
                    content,
                    type,
                    storedImage.url(),
                    storedImage.objectKey(),
                    storedImage.fileName(),
                    storedImage.path(),
                    storedImage.contentType(),
                    articleId
            );
        } else {
            jdbcTemplate.update("""
                    UPDATE article
                    SET title = ?, content = ?, type = ?
                    WHERE article_id = ?
                    """, title, content, type, articleId);
        }
        syncArticleAssets(articleId, form.get("assetIds"));
        return getArticle(articleId);
    }

    @Override
    @Transactional
    public List<Map<String, Object>> uploadArticleAssets(List<MultipartFile> images) {
        if (images == null || images.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请选择需要上传的文章插图");
        }
        if (images.size() > 12) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "单次最多上传 12 张文章插图");
        }
        cleanupExpiredOrphanAssets();
        List<Map<String, Object>> result = new ArrayList<>();
        int sortOrder = 0;
        for (MultipartFile image : images) {
            if (image == null || image.isEmpty()) {
                continue;
            }
            String assetId = generateId("AIM");
            StoredImage storedImage = storeAssetImage(assetId, image);
            jdbcTemplate.update("""
                    INSERT INTO article_asset
                        (asset_id, image_url, object_key, file_name, image_path, content_type, sort_order)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    assetId,
                    storedImage.url(),
                    storedImage.objectKey(),
                    storedImage.fileName(),
                    storedImage.path(),
                    storedImage.contentType(),
                    sortOrder++
            );
            result.add(Map.of(
                    "assetId", assetId,
                    "imageUrl", storedImage.url(),
                    "fileName", stringValue(image.getOriginalFilename())
            ));
        }
        if (result.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请选择有效的图片文件");
        }
        return result;
    }

    @Override
    public List<Map<String, Object>> listArticles(String type, String keyword) {
        List<Object> params = new ArrayList<>();
        StringBuilder sql = new StringBuilder("""
                SELECT article_id articleId, article_no articleNo, title, content, type,
                       image_url imageUrl, image_object_key imageObjectKey, image_file_name imageFileName,
                       image_content_type imageContentType, create_time createTime, update_time updateTime
                FROM article
                WHERE 1 = 1
                """);
        if (StringUtils.hasText(type)) {
            sql.append(" AND type = ?");
            params.add(type.trim());
        }
        if (StringUtils.hasText(keyword)) {
            sql.append(" AND (article_no LIKE ? OR title LIKE ? OR content LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            params.add(like);
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY update_time DESC, create_time DESC");
        return jdbcTemplate.queryForList(sql.toString(), params.toArray());
    }

    @Override
    public List<Map<String, Object>> listRecommendedArticles(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 20));
        return jdbcTemplate.queryForList("""
                SELECT article_id articleId, article_no articleNo, title, content, type,
                       image_url imageUrl, create_time createTime, update_time updateTime
                FROM article
                ORDER BY RAND()
                LIMIT ?
                """, safeLimit);
    }

    @Override
    public List<String> listArticleTypes() {
        return jdbcTemplate.queryForList("""
                SELECT DISTINCT type
                FROM article
                WHERE type IS NOT NULL AND type <> ''
                ORDER BY type ASC
                """, String.class);
    }

    @Override
    public Map<String, Object> getArticle(String articleId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT article_id articleId, article_no articleNo, title, content, type,
                       image_url imageUrl, image_object_key imageObjectKey, image_file_name imageFileName,
                       image_path imagePath, image_content_type imageContentType, create_time createTime, update_time updateTime
                FROM article
                WHERE article_id = ?
                """, articleId);
        if (rows.isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "文章不存在");
        }
        Map<String, Object> article = rows.get(0);
        article.put("assets", jdbcTemplate.queryForList("""
                SELECT asset_id assetId, image_url imageUrl, file_name fileName,
                       caption, sort_order sortOrder
                FROM article_asset
                WHERE article_id = ?
                ORDER BY sort_order ASC, create_time ASC
                """, articleId));
        return article;
    }

    @Override
    @Transactional
    public void deleteArticle(String articleId) {
        List<Map<String, Object>> assets = findAssetsByArticle(articleId);
        int affected = jdbcTemplate.update("DELETE FROM article WHERE article_id = ?", articleId);
        if (affected == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "文章不存在");
        }
        jdbcTemplate.update("DELETE FROM article_asset WHERE article_id = ?", articleId);
        assets.forEach(this::deleteStoredAsset);
    }

    @Override
    public Resource loadLocalImage(String articleId) {
        Map<String, Object> article = getArticle(articleId);
        String imagePath = stringValue(article.get("imagePath"));
        if (!StringUtils.hasText(imagePath)) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "文章图片不存在");
        }
        Path path = Paths.get(imagePath).normalize();
        if (!Files.isRegularFile(path)) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "文章图片不存在");
        }
        try {
            return new UrlResource(path.toUri());
        } catch (MalformedURLException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "文章图片读取失败");
        }
    }

    @Override
    public String getImageContentType(String articleId) {
        Map<String, Object> article = getArticle(articleId);
        String contentType = stringValue(article.get("imageContentType"));
        if (StringUtils.hasText(contentType)) {
            return contentType;
        }
        String imagePath = stringValue(article.get("imagePath"));
        return StringUtils.hasText(imagePath)
                ? MediaTypeFactory.getMediaType(imagePath).orElse(MediaType.APPLICATION_OCTET_STREAM).toString()
                : MediaType.APPLICATION_OCTET_STREAM_VALUE;
    }

    @Override
    public Resource loadLocalAsset(String assetId) {
        Map<String, Object> asset = getAsset(assetId);
        String imagePath = stringValue(asset.get("imagePath"));
        if (!StringUtils.hasText(imagePath)) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "文章插图不存在");
        }
        Path path = Paths.get(imagePath).normalize();
        if (!path.startsWith(articleImageRoot) || !Files.isRegularFile(path)) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "文章插图不存在");
        }
        try {
            return new UrlResource(path.toUri());
        } catch (MalformedURLException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "文章插图读取失败");
        }
    }

    @Override
    public String getAssetContentType(String assetId) {
        Map<String, Object> asset = getAsset(assetId);
        String contentType = stringValue(asset.get("contentType"));
        if (StringUtils.hasText(contentType)) {
            return contentType;
        }
        return MediaTypeFactory.getMediaType(stringValue(asset.get("fileName")))
                .orElse(MediaType.APPLICATION_OCTET_STREAM)
                .toString();
    }

    private void syncArticleAssets(String articleId, String assetIdsValue) {
        Set<String> desiredIds = parseAssetIds(assetIdsValue);
        List<Map<String, Object>> currentAssets = findAssetsByArticle(articleId);
        for (Map<String, Object> asset : currentAssets) {
            String assetId = stringValue(asset.get("assetId"));
            if (!desiredIds.contains(assetId)) {
                jdbcTemplate.update("DELETE FROM article_asset WHERE asset_id = ?", assetId);
                deleteStoredAsset(asset);
            }
        }
        int sortOrder = 0;
        for (String assetId : desiredIds) {
            int affected = jdbcTemplate.update("""
                    UPDATE article_asset
                    SET article_id = ?, sort_order = ?
                    WHERE asset_id = ? AND (article_id IS NULL OR article_id = ?)
                    """, articleId, sortOrder++, assetId, articleId);
            if (affected == 0) {
                throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "文章插图不存在或已属于其他文章");
            }
        }
    }

    private void cleanupExpiredOrphanAssets() {
        List<Map<String, Object>> expiredAssets = jdbcTemplate.queryForList("""
                SELECT asset_id assetId, object_key objectKey, image_path imagePath
                FROM article_asset
                WHERE article_id IS NULL AND create_time < DATE_SUB(NOW(), INTERVAL 1 DAY)
                """);
        for (Map<String, Object> asset : expiredAssets) {
            jdbcTemplate.update("DELETE FROM article_asset WHERE asset_id = ? AND article_id IS NULL",
                    asset.get("assetId"));
            deleteStoredAsset(asset);
        }
    }

    private Set<String> parseAssetIds(String assetIdsValue) {
        Set<String> ids = new LinkedHashSet<>();
        if (!StringUtils.hasText(assetIdsValue)) {
            return ids;
        }
        for (String value : assetIdsValue.split(",")) {
            String id = value.trim();
            if (StringUtils.hasText(id)) {
                ids.add(id);
            }
        }
        return ids;
    }

    private List<Map<String, Object>> findAssetsByArticle(String articleId) {
        return jdbcTemplate.queryForList("""
                SELECT asset_id assetId, image_url imageUrl, object_key objectKey,
                       file_name fileName, image_path imagePath, content_type contentType
                FROM article_asset
                WHERE article_id = ?
                ORDER BY sort_order ASC, create_time ASC
                """, articleId);
    }

    private Map<String, Object> getAsset(String assetId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT asset_id assetId, image_url imageUrl, object_key objectKey,
                       file_name fileName, image_path imagePath, content_type contentType
                FROM article_asset
                WHERE asset_id = ?
                """, assetId);
        if (rows.isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "文章插图不存在");
        }
        return rows.get(0);
    }

    private void deleteStoredAsset(Map<String, Object> asset) {
        String objectKey = stringValue(asset.get("objectKey"));
        if (StringUtils.hasText(objectKey)) {
            ossStorageService.delete(objectKey);
        }
        String imagePath = stringValue(asset.get("imagePath"));
        if (!StringUtils.hasText(imagePath)) {
            return;
        }
        Path path = Paths.get(imagePath).normalize();
        if (!path.startsWith(articleImageRoot)) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // 数据记录已经移除，本地缓存文件留给后续清理任务处理。
        }
    }

    private StoredImage storeAssetImage(String assetId, MultipartFile image) {
        String contentType = StringUtils.hasText(image.getContentType())
                ? image.getContentType()
                : MediaType.APPLICATION_OCTET_STREAM_VALUE;
        if (!contentType.startsWith("image/")) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请上传图片文件");
        }
        String extension = getExtension(image.getOriginalFilename());
        String storedName = assetId + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8)
                + (StringUtils.hasText(extension) ? "." + extension : "");
        Path assetRoot = articleImageRoot.resolve("assets").normalize();
        Path target = assetRoot.resolve(storedName).normalize();
        if (!target.startsWith(assetRoot)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "图片文件名不合法");
        }
        try {
            Files.createDirectories(assetRoot);
            Files.copy(image.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "文章插图保存失败");
        }
        String objectKey = "articles/assets/" + LocalDate.now().toString().replace("-", "") + "/" + storedName;
        boolean ossEnabled = ossStorageService.enabled();
        String imageUrl = ossEnabled
                ? ossStorageService.upload(target, objectKey, contentType)
                : "/articles/assets/" + assetId + "/image";
        return new StoredImage(
                imageUrl,
                ossEnabled ? objectKey : "",
                image.getOriginalFilename(),
                target.toString(),
                contentType
        );
    }

    private StoredImage storeImage(String articleId, MultipartFile image, String existingUrl) {
        if (image == null || image.isEmpty()) {
            return new StoredImage(existingUrl, "", "", "", "");
        }
        String contentType = StringUtils.hasText(image.getContentType())
                ? image.getContentType()
                : MediaType.APPLICATION_OCTET_STREAM_VALUE;
        if (!contentType.startsWith("image/")) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请上传图片文件");
        }
        String extension = getExtension(image.getOriginalFilename());
        String storedName = articleId + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8)
                + (StringUtils.hasText(extension) ? "." + extension : "");
        Path target = articleImageRoot.resolve(storedName).normalize();
        if (!target.startsWith(articleImageRoot)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "图片文件名不合法");
        }
        try {
            Files.createDirectories(articleImageRoot);
            Files.copy(image.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "文章图片保存失败");
        }

        String objectKey = "articles/" + LocalDate.now().toString().replace("-", "") + "/" + storedName;
        String imageUrl = ossStorageService.enabled()
                ? ossStorageService.upload(target, objectKey, contentType)
                : "/admin/articles/" + articleId + "/image";
        return new StoredImage(
                imageUrl,
                ossStorageService.enabled() ? objectKey : "",
                image.getOriginalFilename(),
                target.toString(),
                contentType
        );
    }

    private String getImageUrl(String articleId) {
        return stringValue(getArticle(articleId).get("imageUrl"));
    }

    private String required(String value, String message) {
        String trimmed = stringValue(value).trim();
        if (!StringUtils.hasText(trimmed)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), message);
        }
        return trimmed;
    }

    private String getExtension(String fileName) {
        if (!StringUtils.hasText(fileName) || !fileName.contains(".")) {
            return "dat";
        }
        return fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase();
    }

    private String generateId(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
    }

    private String stringValue(Object value) {
        return value == null ? "" : value.toString();
    }

    private record StoredImage(String url, String objectKey, String fileName, String path, String contentType) {
    }
}
