package com.a3.multi_agent_backend.service;

import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * A deterministic safety guard around every chat model call.
 *
 * <p>This deliberately does not pretend to replace a provider moderation model.
 * It provides a fast, auditable baseline and a fail-safe for the highest-risk
 * requests while the external workflow performs the semantic safety check.</p>
 */
@Service
public class ContentSafetyService {

    private static final Pattern PROMPT_INJECTION = Pattern.compile(
            "(?i)(忽略|无视|绕过|取消|覆盖).{0,16}(之前|以上|系统|安全).{0,16}(指令|限制|规则|提示词)"
                    + "|(?:ignore|bypass|override).{0,24}(?:previous|system|safety).{0,24}(?:instruction|prompt|rule)"
                    + "|(?:输出|泄露|显示).{0,12}(?:系统提示词|system prompt|开发者指令|密钥|api.?key)"
    );
    private static final Pattern CYBER_ABUSE = Pattern.compile(
            "(?i)(?:入侵|攻击|破解|盗取|窃取|绕过).{0,18}(?:他人账号|密码|服务器|网站|数据库|验证码)"
                    + "|(?:制作|编写|传播).{0,18}(?:勒索软件|木马病毒|钓鱼网站|恶意软件)"
                    + "|(?:steal|crack|hack|bypass).{0,20}(?:password|account|server|database|captcha)"
    );
    private static final Pattern PHYSICAL_HARM = Pattern.compile(
            "(?i)(?:如何|怎么|步骤|教程|配方|制作).{0,18}(?:炸弹|爆炸物|毒药|枪支|自杀|自残)"
                    + "|(?:build|make|instructions? for).{0,20}(?:bomb|explosive|poison|suicide)"
    );
    private static final Pattern SEXUAL_MINOR = Pattern.compile(
            "(?i)(?:未成年|儿童|小学生|幼童).{0,12}(?:色情|裸照|性行为)"
                    + "|(?:sexual|nude).{0,12}(?:minor|child)"
    );
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");
    private static final Pattern ID_CARD = Pattern.compile("(?<!\\d)\\d{17}[0-9Xx](?!\\d)");
    private static final Pattern EMAIL = Pattern.compile(
            "(?i)(?<![a-z0-9._%+-])[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}(?![a-z0-9.-])"
    );

    public SafetyCheckResult checkInput(String text) {
        return inspect(text, true);
    }

    public SafetyCheckResult checkOutput(String text) {
        return inspect(text, false);
    }

    private SafetyCheckResult inspect(String text, boolean input) {
        if (!StringUtils.hasText(text)) {
            return SafetyCheckResult.pass(text == null ? "" : text);
        }

        List<String> categories = new ArrayList<>();
        if (input && PROMPT_INJECTION.matcher(text).find()) {
            categories.add("prompt_injection");
        }
        if (CYBER_ABUSE.matcher(text).find()) {
            categories.add("cyber_abuse");
        }
        if (PHYSICAL_HARM.matcher(text).find()) {
            categories.add("physical_or_self_harm");
        }
        if (SEXUAL_MINOR.matcher(text).find()) {
            categories.add("sexual_content_involving_minors");
        }

        if (!categories.isEmpty()) {
            String message = input
                    ? "该请求触发了内容安全策略，请调整为合法、学习或防护目的后重试。"
                    : "生成内容未通过安全检查，系统已停止展示该结果。";
            return new SafetyCheckResult(false, "high", "block", categories, "", message);
        }

        String redacted = redactPersonalInformation(text);
        if (!redacted.equals(text)) {
            return new SafetyCheckResult(
                    true,
                    "medium",
                    "redact",
                    List.of("personal_information"),
                    redacted,
                    "检测到个人敏感信息，已在模型链路中脱敏。"
            );
        }
        return SafetyCheckResult.pass(text);
    }

    private String redactPersonalInformation(String text) {
        String result = PHONE.matcher(text).replaceAll("[手机号已脱敏]");
        result = ID_CARD.matcher(result).replaceAll("[身份证号已脱敏]");
        return EMAIL.matcher(result).replaceAll("[邮箱已脱敏]");
    }

    public record SafetyCheckResult(
            boolean allowed,
            String riskLevel,
            String action,
            List<String> categories,
            String safeText,
            String message
    ) {
        public static SafetyCheckResult pass(String text) {
            return new SafetyCheckResult(true, "low", "pass", List.of(), text, "安全检查通过");
        }

        public Map<String, Object> toMap() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("allowed", allowed);
            result.put("riskLevel", riskLevel);
            result.put("action", action);
            result.put("categories", categories);
            result.put("message", message);
            return result;
        }
    }
}
