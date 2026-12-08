package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.service.OssStorageService;
import com.a3.multi_agent_backend.service.PhotoQuestionImageStorageService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@RestController
public class FileController {

    private static final long MAX_IMAGE_BYTES = 10L * 1024 * 1024;
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("jpg", "jpeg", "png", "gif", "webp");

    private final OssStorageService ossStorageService;
    private final PhotoQuestionImageStorageService photoImages;
    private final Path imageRoot;

    public FileController(
            OssStorageService ossStorageService,
            PhotoQuestionImageStorageService photoImages,
            @Value("${app.upload-dir:uploads}") String uploadDir
    ) {
        this.ossStorageService = ossStorageService;
        this.photoImages = photoImages;
        this.imageRoot = Paths.get(uploadDir).toAbsolutePath().normalize().resolve("images");
    }

    @PostMapping("/files/upload-image")
    public BaseResponse<Map<String, Object>> uploadImage(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "请选择图片");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "图片不能超过 10MB");
        }

        String extension = getExtension(file.getOriginalFilename());
        String contentType = file.getContentType();
        if (!ALLOWED_EXTENSIONS.contains(extension)
                || !StringUtils.hasText(contentType)
                || !contentType.toLowerCase().startsWith("image/")) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "仅支持 JPG、PNG、GIF、WEBP 图片");
        }

        String fileName = UUID.randomUUID().toString().replace("-", "") + "." + extension;
        Path target = imageRoot.resolve(fileName).normalize();
        if (!target.startsWith(imageRoot)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), "文件名不合法");
        }

        try {
            Files.createDirectories(imageRoot);
            Files.copy(file.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "图片保存失败");
        }

        String objectKey = "learning-records/images/"
                + LocalDate.now().toString().replace("-", "") + "/" + fileName;
        String url = ossStorageService.enabled()
                ? ossStorageService.upload(target, objectKey, contentType)
                : ServletUriComponentsBuilder.fromCurrentContextPath()
                        .path("/public/images/")
                        .path(fileName)
                        .toUriString();
        return ResultUtils.success(Map.of("url", url), "图片上传成功");
    }

    @GetMapping("/public/images/{fileName:.+}")
    public ResponseEntity<Resource> getImage(@PathVariable String fileName) {
        Path target = imageRoot.resolve(fileName).normalize();
        if (!target.startsWith(imageRoot) || !Files.isRegularFile(target)
                || photoImages.blocksPublicImage(target.getFileName().toString())) {
            return ResponseEntity.notFound().build();
        }
        try {
            Resource resource = new UrlResource(target.toUri());
            MediaType mediaType = MediaTypeFactory.getMediaType(resource)
                    .orElse(MediaType.APPLICATION_OCTET_STREAM);
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.maxAge(7, TimeUnit.DAYS).cachePublic())
                    .contentType(mediaType)
                    .body(resource);
        } catch (IOException e) {
            return ResponseEntity.notFound().build();
        }
    }

    private String getExtension(String fileName) {
        if (!StringUtils.hasText(fileName) || !fileName.contains(".")) {
            return "";
        }
        return fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase();
    }
}
