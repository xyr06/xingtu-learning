package com.a3.multi_agent_backend.service;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

public interface ArticleService {

    Map<String, Object> createArticle(Map<String, String> form, MultipartFile image);

    Map<String, Object> updateArticle(String articleId, Map<String, String> form, MultipartFile image);

    List<Map<String, Object>> uploadArticleAssets(List<MultipartFile> images);

    List<Map<String, Object>> listArticles(String type, String keyword);

    List<Map<String, Object>> listRecommendedArticles(int limit);

    List<String> listArticleTypes();

    Map<String, Object> getArticle(String articleId);

    void deleteArticle(String articleId);

    Resource loadLocalImage(String articleId);

    String getImageContentType(String articleId);

    Resource loadLocalAsset(String assetId);

    String getAssetContentType(String assetId);
}
