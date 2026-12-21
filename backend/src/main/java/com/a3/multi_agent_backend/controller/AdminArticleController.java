package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.service.ArticleService;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "app.admin.enabled", havingValue = "true")
@RestController
@RequestMapping("/admin/articles")
public class AdminArticleController {

    private final ArticleService articleService;

    public AdminArticleController(ArticleService articleService) {
        this.articleService = articleService;
    }

    @GetMapping
    public BaseResponse<List<Map<String, Object>>> listArticles(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String keyword
    ) {
        return ResultUtils.success(articleService.listArticles(type, keyword), "查询成功");
    }

    @GetMapping("/types")
    public BaseResponse<List<String>> listArticleTypes() {
        return ResultUtils.success(articleService.listArticleTypes(), "查询成功");
    }

    @GetMapping("/{articleId}")
    public BaseResponse<Map<String, Object>> getArticle(@PathVariable String articleId) {
        return ResultUtils.success(articleService.getArticle(articleId), "查询成功");
    }

    @PostMapping
    public BaseResponse<Map<String, Object>> createArticle(
            @RequestParam Map<String, String> form,
            @RequestParam(value = "image", required = false) MultipartFile image
    ) {
        return ResultUtils.success(articleService.createArticle(form, image), "文章上传成功");
    }

    @PutMapping("/{articleId}")
    public BaseResponse<Map<String, Object>> updateArticle(
            @PathVariable String articleId,
            @RequestParam Map<String, String> form,
            @RequestParam(value = "image", required = false) MultipartFile image
    ) {
        return ResultUtils.success(articleService.updateArticle(articleId, form, image), "文章保存成功");
    }

    @PostMapping("/assets")
    public BaseResponse<List<Map<String, Object>>> uploadArticleAssets(
            @RequestParam("images") List<MultipartFile> images
    ) {
        return ResultUtils.success(articleService.uploadArticleAssets(images), "文章插图上传成功");
    }

    @DeleteMapping("/{articleId}")
    public BaseResponse<Void> deleteArticle(@PathVariable String articleId) {
        articleService.deleteArticle(articleId);
        return ResultUtils.success(null, "文章已删除");
    }

    @GetMapping("/{articleId}/image")
    public ResponseEntity<Resource> getArticleImage(@PathVariable String articleId) {
        Resource resource = articleService.loadLocalImage(articleId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(articleService.getImageContentType(articleId)))
                .body(resource);
    }
}
