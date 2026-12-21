package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.service.ArticleService;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/articles")
public class ArticleController {

    private final ArticleService articleService;

    public ArticleController(ArticleService articleService) {
        this.articleService = articleService;
    }

    @GetMapping("/recommendations")
    public BaseResponse<List<Map<String, Object>>> recommendations(
            @RequestParam(defaultValue = "3") int limit
    ) {
        return ResultUtils.success(articleService.listRecommendedArticles(limit), "查询成功");
    }

    @GetMapping("/{articleId}")
    public BaseResponse<Map<String, Object>> getArticle(@PathVariable String articleId) {
        return ResultUtils.success(articleService.getArticle(articleId), "查询成功");
    }

    @GetMapping("/{articleId}/image")
    public ResponseEntity<Resource> getArticleImage(@PathVariable String articleId) {
        Resource resource = articleService.loadLocalImage(articleId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(articleService.getImageContentType(articleId)))
                .body(resource);
    }

    @GetMapping("/assets/{assetId}/image")
    public ResponseEntity<Resource> getArticleAsset(@PathVariable String assetId) {
        Resource resource = articleService.loadLocalAsset(assetId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(articleService.getAssetContentType(assetId)))
                .body(resource);
    }
}
