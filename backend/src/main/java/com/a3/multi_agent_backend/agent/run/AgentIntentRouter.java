package com.a3.multi_agent_backend.agent.run;

import java.util.Map;
import java.util.regex.Pattern;

import static com.a3.multi_agent_backend.agent.run.AgentRun.Mode;

final class AgentIntentRouter {
    private static final Pattern DEFER = Pattern.compile("取消|停止|算了|先别|别再|不要.*(?:生成|调整)|换个任务");
    private static final Map<Mode, Pattern> INTENTS = Map.of(
            Mode.PROFILE, Pattern.compile("(?:创建|建立|构建|生成|整理).*?(?:学习画像|学习档案)|(?:学习画像|学习档案).*?(?:创建|怎么填)"),
            Mode.LEARNING_PATH, Pattern.compile("学习路径|学习路线|复习路线|学习阶段|分阶段|学习顺序"),
            Mode.DAILY_PLAN, Pattern.compile("每日计划|每天.*(?:安排|任务)|(?:安排|列出).*?(?:今天|明天|每天).*?学习|今日学习计划"),
            Mode.FEEDBACK_ADJUSTMENT, Pattern.compile("(?:调整|减少|缩短|缩减|减轻|降低|改短).*?(?:计划|任务|负担|时长|时间)|(?:上一|昨天|今天).*?(?:没做完|没完成|太重|做不完)"),
            Mode.LEARNING_QA, Pattern.compile("是什么|为什么|有什么区别|怎么理解|如何理解|请解释|什么意思|是否|怎么工作|如何工作|请比较"));

    private AgentIntentRouter() {
    }

    static Mode resolve(String message) {
        if (DEFER.matcher(message).find()) {
            return Mode.AUTO;
        }
        if (AgentGuidance.matches(message)) {
            return Mode.CHAT;
        }
        var matches = INTENTS.entrySet().stream().filter(entry -> entry.getValue().matcher(message).find())
                .map(Map.Entry::getKey).toList();
        if (matches.isEmpty() && ProfileMessage.statesStudyConstraints(message)) {
            return Mode.PROFILE;
        }
        if (matches.size() == 2 && matches.contains(Mode.FEEDBACK_ADJUSTMENT) && matches.contains(Mode.DAILY_PLAN)) {
            return Mode.FEEDBACK_ADJUSTMENT;
        }
        return matches.size() == 1 ? matches.get(0) : Mode.AUTO;
    }
}
