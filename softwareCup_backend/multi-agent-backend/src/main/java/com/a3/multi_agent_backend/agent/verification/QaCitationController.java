package com.a3.multi_agent_backend.agent.verification;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ResultUtils;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;

@RestController
@RequestMapping("/chat/citations")
public class QaCitationController {
    private final QaCitationAccess access;
    public QaCitationController(QaCitationAccess access) { this.access = access; }

    @PostMapping("/source")
    public BaseResponse<Map<String, Object>> source(@RequestBody JsonNode citation, HttpServletResponse response) {
        Map<String, Object> claims = ThreadLocalUtil.get();
        if (claims == null || claims.get("id") == null) throw new BusinessException(401, "请先登录");
        response.setHeader("Cache-Control", "private, no-store");
        return ResultUtils.success(access.source(claims.get("id").toString(), citation));
    }
}
