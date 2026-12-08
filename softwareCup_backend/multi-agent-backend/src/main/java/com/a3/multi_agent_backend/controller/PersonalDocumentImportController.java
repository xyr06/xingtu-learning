package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.common.*;
import com.a3.multi_agent_backend.service.PersonalDocumentImportService;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;

@RestController
@RequestMapping("/question-platform/personal-sets/document-imports")
public class PersonalDocumentImportController {
    private final PersonalDocumentImportService documents;
    public PersonalDocumentImportController(PersonalDocumentImportService documents) { this.documents = documents; }

    @GetMapping("/capabilities")
    public BaseResponse<?> capabilities() { return ResultUtils.success(documents.capabilities()); }
    @GetMapping
    public BaseResponse<?> list() { return ResultUtils.success(documents.list(owner())); }
    @PostMapping
    public BaseResponse<?> upload(@RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue="计算机网络") String courseName, @RequestParam(defaultValue="") String title) {
        return ResultUtils.success(documents.upload(owner(), file, courseName, title));
    }
    @GetMapping("/{id}")
    public BaseResponse<?> get(@PathVariable String id) { return ResultUtils.success(documents.get(owner(), id)); }
    @GetMapping("/{id}/file")
    public org.springframework.http.ResponseEntity<org.springframework.core.io.Resource> file(
            @PathVariable String id, @RequestParam(defaultValue="false") boolean download) {
        String user = owner();
        String name = String.valueOf(documents.get(user, id).get("fileName"));
        var resource = documents.sourceFile(user, id);
        var disposition = (download ? org.springframework.http.ContentDisposition.attachment() : org.springframework.http.ContentDisposition.inline())
                .filename(name, java.nio.charset.StandardCharsets.UTF_8).build();
        return org.springframework.http.ResponseEntity.ok()
                .contentType(org.springframework.http.MediaTypeFactory.getMediaType(name).orElse(org.springframework.http.MediaType.APPLICATION_OCTET_STREAM))
                .header("Content-Disposition", disposition.toString()).header("Cache-Control", "private, no-store").body(resource);
    }
    @PostMapping("/{id}/retry")
    public BaseResponse<?> retry(@PathVariable String id) { return ResultUtils.success(documents.retry(owner(), id)); }
    @PostMapping("/{id}/confirm")
    public BaseResponse<?> confirm(@PathVariable String id, @RequestBody Map<String, Object> preview) {
        return ResultUtils.success(documents.confirm(owner(), id, preview));
    }
    @DeleteMapping("/{id}")
    public BaseResponse<?> delete(@PathVariable String id) { documents.delete(owner(), id); return ResultUtils.success(true); }

    private String owner() {
        Map<String, Object> claims = ThreadLocalUtil.get();
        if (claims == null || claims.get("id") == null) throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "请先登录");
        return claims.get("id").toString();
    }
}
