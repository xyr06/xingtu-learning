package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.service.LibraryResourceService;
import com.a3.multi_agent_backend.service.LibraryResourceService.LibraryResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/library")
@ConditionalOnProperty(name = "app.legacy-library.enabled", havingValue = "true")
public class LibraryController {

    private final LibraryResourceService libraryResourceService;

    public LibraryController(LibraryResourceService libraryResourceService) {
        this.libraryResourceService = libraryResourceService;
    }

    @GetMapping("/resources")
    public BaseResponse<List<LibraryResource>> listResources(
            @RequestParam(defaultValue = "all") String category,
            @RequestParam(defaultValue = "all") String scope,
            @RequestParam(required = false) String course,
            @RequestParam(required = false) String keyword
    ) {
        return ResultUtils.success(
                libraryResourceService.listResources(category, scope, course, keyword),
                "资源列表查询成功"
        );
    }

    @GetMapping("/resources/{resourceId}/download")
    public ResponseEntity<byte[]> downloadResource(
            @PathVariable String resourceId,
            @RequestParam(required = false) String format
    ) {
        LibraryResource resource = libraryResourceService.getResource(resourceId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "资源不存在"));
        byte[] file = libraryResourceService.buildDownloadFile(resource, format);
        String fileName = libraryResourceService.buildDownloadFileName(resource, format);

        return ResponseEntity.ok()
                .contentType(resolveMediaType(fileName))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(fileName, StandardCharsets.UTF_8)
                                .build()
                                .toString())
                .body(file);
    }

    private MediaType resolveMediaType(String fileName) {
        String lowerName = fileName.toLowerCase();
        if (lowerName.endsWith(".pdf")) {
            return MediaType.APPLICATION_PDF;
        }
        if (lowerName.endsWith(".docx")) {
            return MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        }
        if (lowerName.endsWith(".zip")) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
        return MediaType.APPLICATION_OCTET_STREAM;
    }
}
