package com.a3.multi_agent_backend.agent.run;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import static com.a3.multi_agent_backend.agent.run.AgentRun.Mode;

final class AgentGuidance {
    private static final Pattern GREETING = Pattern.compile("你好|您好|嗨|哈喽|hi|hello|早上好|下午好|晚上好|在吗|谢谢|多谢");
    private static final Pattern HELP = Pattern.compile(
            "帮助|使用帮助|你是谁|你是什么|你能做什么|你可以做什么|你能帮我做什么|你有什么功能|有哪些功能|怎么用|从哪里开始|怎么开始");
    private static final List<Mode> SUGGESTIONS = List.of(Mode.LEARNING_QA, Mode.PROFILE, Mode.LEARNING_PATH);

    private AgentGuidance() {}

    static boolean matches(String message) {
        String text = normalized(message);
        return GREETING.matcher(text).matches() || HELP.matcher(text).matches();
    }

    static Map<String, Object> reply(String message) {
        String text = normalized(message);
        String greeting = switch (text) {
            case "谢谢", "多谢" -> "不客气！\n";
            default -> GREETING.matcher(text).matches() ? "你好！\n" : "";
        };
        String description = """
                查课程知识时选「课程答疑」，选择课程后提交问题。
                初次制定学习计划时选「创建画像」，先确认目标、基础、截止日期和学习时间。已有画像可继续生成学习路径和每日计划。
                需要按实际学习进度修改计划时，选「反馈调整」并选择阶段任务。
                """.strip();
        return Map.of("answer", greeting + description, "suggestedModes", SUGGESTIONS);
    }

    private static String normalized(String message) {
        return message.strip().toLowerCase(Locale.ROOT).replaceAll("[\\s。！!？?，,]+$", "");
    }
}
