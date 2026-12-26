package com.a3.multi_agent_backend.agent.material;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 星图资料库 HTTP 接口（账号级私有）。
 * 上传、分页列表、详情/处理状态、重试、删除，以及给 Agent 编排层的授权检索与引用有效性检查。
 */
@RestController
@RequestMapping("/agent/materials")
public class AgentMaterialController {
    private final AgentMaterialService materials;
    private final AgentMaterialRetrieval retrieval;
    private final AgentMaterialCitationAccess citations;
    private final ObjectMapper json;

    public AgentMaterialController(AgentMaterialService materials, AgentMaterialRetrieval retrieval,
                                   AgentMaterialCitationAccess citations, ObjectMapper json) {
        this.materials = materials;
        this.retrieval = retrieval;
        this.citations = citations;
        this.json = json;
    }

    @GetMapping("/capabilities")
    public BaseResponse<Map<String, Object>> capabilities() {
        return ResultUtils.success(materials.capabilities());
    }

    @PostMapping
    public BaseResponse<Map<String, Object>> upload(@RequestParam("file") MultipartFile file,
                                                    @RequestParam(value = "courseName", required = false) String courseName,
                                                    @RequestParam(value = "title", required = false) String title,
                                                    @RequestParam(value = "replaceOf", required = false) String replaceOf) {
        return ResultUtils.success(materials.upload(owner(), file, courseName, title, replaceOf));
    }

    @GetMapping
    public BaseResponse<Map<String, Object>> list(@RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "10") int size,
                                                  @RequestParam(value = "status", required = false) String status) {
        return ResultUtils.success(materials.list(owner(), page, size, status));
    }

    @GetMapping("/{id}")
    public BaseResponse<Map<String, Object>> get(@PathVariable String id) {
        return ResultUtils.success(materials.get(owner(), id));
    }

    @org.springframework.web.bind.annotation.PutMapping("/{id}/pages/{page}")
    public BaseResponse<?> confirmPage(@PathVariable String id,@PathVariable int page,
                                       @RequestBody com.fasterxml.jackson.databind.node.ObjectNode input) {
        return ResultUtils.success(materials.confirmPage(owner(),id,page,input));
    }

    @GetMapping("/{id}/pages/{page}")
    public BaseResponse<?> page(@PathVariable String id,@PathVariable int page,
                                @RequestParam(required=false) String fileRev,jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control","private, no-store");
        var data=materials.page(owner(),id,page);
        if(fileRev!=null&&!fileRev.equals(data.path("fileRev").asText())) {
            response.setStatus(409);
            throw new BusinessException(409,"资料版本已更新，请刷新原页");
        }
        return ResultUtils.success(data);
    }

    @GetMapping("/{id}/segments")
    public BaseResponse<Map<String, Object>> segments(@PathVariable String id,
                                                      @RequestParam(defaultValue = "1") int page,
                                                      @RequestParam(defaultValue = "20") int size) {
        return ResultUtils.success(materials.segments(owner(), id, page, size));
    }

    @PostMapping("/{id}/retry")
    public BaseResponse<Map<String, Object>> retry(@PathVariable String id) {
        return ResultUtils.success(materials.retry(owner(), id));
    }

    @DeleteMapping("/{id}")
    public BaseResponse<Boolean> delete(@PathVariable String id) {
        materials.delete(owner(), id);
        return ResultUtils.success(true);
    }

    /** 授权检索：从登录上下文取用户范围，问题、可选课程和 topK 之外不接受其他作用域参数。 */
    @PostMapping("/retrieval")
    public BaseResponse<Map<String, Object>> search(@RequestBody Map<String, Object> request) {
        String question = asText(request.get("question"));
        String courseName = asText(request.get("courseName"));
        int topK = request.get("topK") instanceof Number number ? number.intValue() : 5;
        return ResultUtils.success(retrieval.search(owner(), question, courseName, topK).asMap());
    }

    /** 引用是否仍有效；历史消息、草稿和重新提问前都应先调用。 */
    @PostMapping("/citations/validate")
    public BaseResponse<AgentMaterialCitationAccess.Batch> validateCitations(
            @RequestBody(required = false) Map<String, Object> request) {
        Object raw = request == null ? null : request.get("citations");
        if (raw == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "请提供 citations 数组");
        }
        return ResultUtils.success(citations.batch(owner(), json.valueToTree(raw)));
    }

    private static String asText(Object value) {
        return value instanceof String text ? text : null;
    }

    private String owner() {
        Map<String, Object> claims = ThreadLocalUtil.get();
        if (claims == null || claims.get("id") == null) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR, "请先登录");
        }
        return claims.get("id").toString();
    }
}
