package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.agent.planning.StudyPlanDetails;
import com.a3.multi_agent_backend.agent.planning.StudyResourceBundles;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog;
import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.service.LearningResourceService;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.List;
import java.nio.charset.StandardCharsets;

@RestController
public class PlanningResourceController {
    private final PublicCourseCatalog courses;
    private final StudyPlanDetails details;
    private final StudyResourceBundles bundles;
    private final LearningResourceService media;

    public PlanningResourceController(PublicCourseCatalog courses, StudyPlanDetails details, StudyResourceBundles bundles,
                                      LearningResourceService media) {
        this.courses = courses;
        this.details = details;
        this.bundles = bundles;
        this.media = media;
    }

    @GetMapping("/path/study-video")
    public BaseResponse<Map<String, Object>> recommendVideo(@RequestParam String profileId) {
        return ResultUtils.success(bundles.recommendVideo(owner(), profileId, media));
    }

    @GetMapping("/path/resource")
    public BaseResponse<Map<String, Object>> resource(@RequestParam Long courseId, @RequestParam long resourceId,
                                                       @RequestParam(defaultValue = "TEXT_SUMMARY") String variant) {
        return ResultUtils.success(details.resource(courses.require(courseId), resourceId, variant));
    }

    @GetMapping("/path/study-resources")
    public BaseResponse<List<Map<String, Object>>> list(@RequestParam String profileId) {
        return ResultUtils.success(bundles.list(owner(), profileId));
    }

    @GetMapping("/path/study-resources/{bundleId}")
    public BaseResponse<Map<String, Object>> bundle(@PathVariable String bundleId) {
        return ResultUtils.success(bundles.read(owner(), bundleId));
    }

    @PostMapping("/path/study-resources/{bundleId}/practice")
    public BaseResponse<Map<String, Object>> confirmPractice(@PathVariable String bundleId) {
        return ResultUtils.success(bundles.confirmPractice(owner(), bundleId));
    }

    @GetMapping("/path/study-resources/{bundleId}/{kind}/download")
    public ResponseEntity<byte[]> download(@PathVariable String bundleId, @PathVariable String kind) {
        byte[] document = bundles.markdown(owner(), bundleId, kind).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok().contentType(new MediaType("text", "markdown", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(kind.toLowerCase(java.util.Locale.ROOT) + ".md").build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(document);
    }

    private static String owner() {
        Map<String, Object> session = ThreadLocalUtil.get();
        if (session == null || session.get("id") == null) throw new BusinessException(401, "请先登录");
        return session.get("id").toString();
    }
}
