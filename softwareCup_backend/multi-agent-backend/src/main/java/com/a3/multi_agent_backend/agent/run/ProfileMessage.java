package com.a3.multi_agent_backend.agent.run;

import com.a3.multi_agent_backend.service.DailyPlanProtection;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

/** Reads explicitly stated profile constraints before asking for the remaining fields. */
final class ProfileMessage {
    private static final Pattern EXAM = Pattern.compile("(?<![0-9])([0-9]{1,3})\\s*[天日]后(?:要)?(?:考试科目是|考试|考)\\s*([\\p{IsHan}a-zA-Z0-9 -]{1,40})");
    private static final Pattern DAILY_TIME = Pattern.compile("(?:每天|每日|一天)\\s*(?:能学|可学|能学习|可以学习|可以学|有|学习)?\\s*([0-9]{1,3})\\s*(?:分钟|分)(?![钟0-9])");
    private static final Pattern WEAK_POINT = Pattern.compile("(?:^|[，,。；;])\\s*([\\p{IsHan}a-zA-Z0-9 -]{1,40}?)(?:比较弱|较弱|薄弱|还不熟)(?=$|[，,。；;])");
    private static final Pattern PREFERENCE = Pattern.compile("^(?:我的|我)?(?:把)?(?:学习资源偏好|学习资料偏好|资源偏好|偏好)"
            + "\\s*(?:是|为|改为|改成|调整为|换成|[:：])?\\s*(.*)$");
    private static final Pattern EXCLUDE_RESOURCE = Pattern.compile("^(?:我)?(?:不想看|不想要|不看|不要|排除|去掉|移除)"
            + "\\s*(?:资源偏好里的|偏好里的)?(.*)$");
    private static final Pattern RESOURCE_KIND = Pattern.compile("视频|教材|讲义|文档|文章|题库|练习|音频|播客|课件|示例|图解|教程|资料|书");
    private static final Pattern CLEAR_PREFERENCE = Pattern.compile("^(?:不限|都可以|无偏好|没偏好|没有偏好|不限制|清空)$");
    private static final Pattern PREFERENCE_INQUIRY = Pattern.compile("^(?:什么|有哪些|有啥|怎么|如何|能填|可以填|需要填|支持哪些).*");
    private static final Pattern PREFERENCE_SEPARATOR = Pattern.compile("[，,。；;！？!?\\n]");
    private static final Pattern RESOURCE_SEPARATOR = Pattern.compile("\\s*(?:、|以及|和)\\s*");
    private static final int MAX_PREFERENCES = 8;
    private static final int MAX_RESOURCE_LENGTH = 70;

    private ProfileMessage() {
    }

    static boolean statesStudyConstraints(String message) {
        return EXAM.matcher(message).find() && DAILY_TIME.matcher(message).find();
    }

    static boolean mentionsResourcePreference(String message) {
        for (String clause : PREFERENCE_SEPARATOR.split(message)) {
            String value = clause.strip();
            if (PREFERENCE.matcher(value).matches()) return true;
            var exclusion = EXCLUDE_RESOURCE.matcher(value);
            if (exclusion.matches() && RESOURCE_KIND.matcher(exclusion.group(1)).find()) return true;
        }
        return false;
    }

    static List<String> resourcePreferences(String message, List<String> previous) {
        var preferences = new LinkedHashSet<>(previous == null ? List.<String>of() : previous);
        boolean supplied = false;
        boolean listContinues = false;
        for (String raw : PREFERENCE_SEPARATOR.split(message)) {
            String clause = raw.strip();
            var named = PREFERENCE.matcher(clause);
            boolean explicit = named.matches();
            String value = explicit ? named.group(1).strip() : clause;
            if (explicit && PREFERENCE_INQUIRY.matcher(value).matches()) {
                listContinues = false;
                continue;
            }
            var exclusion = EXCLUDE_RESOURCE.matcher(value);
            if (exclusion.matches() && (explicit || RESOURCE_KIND.matcher(exclusion.group(1)).find()
                    || preferences.contains(exclusion.group(1)))) {
                if (!supplied && (previous == null || previous.isEmpty())) {
                    throw new InvalidPreferences("还没有已填的资源偏好可以移除。请说希望使用哪些资源，例如「资源偏好是教材」。");
                }
                for (String removed : resources(exclusion.group(1))) {
                    preferences.removeIf(item -> item.endsWith(removed));
                }
                supplied = true;
                listContinues = false;
            } else if (explicit || listContinues && RESOURCE_KIND.matcher(value).matches()) {
                if (explicit) preferences.clear();
                if (!CLEAR_PREFERENCE.matcher(value).matches()) preferences.addAll(resources(value));
                supplied = true;
                listContinues = true;
            } else {
                listContinues = false;
            }
        }
        if (supplied && preferences.size() > MAX_PREFERENCES) {
            throw new InvalidPreferences("资源偏好最多填写 8 项。请保留最想使用的资源，再发一次。");
        }
        return supplied ? List.copyOf(preferences) : null;
    }

    private static List<String> resources(String value) {
        List<String> items = RESOURCE_SEPARATOR.splitAsStream(value).map(String::strip).filter(s -> !s.isBlank()).toList();
        if (items.isEmpty()) throw new InvalidPreferences("请填写具体的资源偏好，例如「资源偏好是短视频和教材」。");
        if (items.stream().anyMatch(item -> item.length() > MAX_RESOURCE_LENGTH)) {
            throw new InvalidPreferences("每项资源偏好最多 70 字。请缩短该项，再发一次。");
        }
        return items;
    }

    static final class InvalidPreferences extends RuntimeException {
        InvalidPreferences(String message) {
            super(message);
        }
    }

    static AgentRun.Planning fill(String message, AgentRun.Planning supplied) {
        String goal = null;
        LocalDate deadline = null;
        Integer minutes = null;
        List<String> weakPoints = null;
        var exam = EXAM.matcher(message);
        if (exam.find()) {
            goal = "备考" + exam.group(2).strip();
            deadline = DailyPlanProtection.today().plusDays(Integer.parseInt(exam.group(1)));
        }
        var daily = DAILY_TIME.matcher(message);
        if (daily.find()) {
            int explicitMinutes = Integer.parseInt(daily.group(1));
            if (explicitMinutes >= 5 && explicitMinutes <= 240) {
                minutes = explicitMinutes;
            }
        }
        var weakness = WEAK_POINT.matcher(message);
        if (weakness.find()) {
            weakPoints = List.of(weakness.group(1).strip());
        }
        return new AgentRun.Planning(goal, null, deadline, minutes, null, null, weakPoints, null).merge(supplied);
    }
}
