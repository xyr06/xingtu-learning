package com.a3.multi_agent_backend.agent.run;

import com.a3.multi_agent_backend.service.DailyPlanProtection;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

final class ChatPlanningDate {
    private static final String NUMERIC = "(?<![\\d/-])(\\d{4})([-/])(\\d{1,2})([-/])(\\d{1,2})(?![\\d/-])";
    private static final String CHINESE = "(?<!\\d)(\\d{4})年(\\d{1,2})月(\\d{1,2})日?(?!\\d)";
    private static final Pattern ABSOLUTE = Pattern.compile(NUMERIC + "|" + CHINESE);
    private static final Pattern RELATIVE = Pattern.compile("(?<![0-9])(\\d{1,3}|[一二两三四五六七八九十])\\s*(天|日|周)(?:后|内|[。！!？?]*$)");
    private static final Pattern MALFORMED = Pattern.compile("(?<!\\d)\\d{4}(?:[./-]|年)\\S*\\d");
    private static final Pattern CORRECTION = Pattern.compile("改为|改成|改到|改至|更正为|更正成|而是");

    private ChatPlanningDate() {}

    static boolean bareCalendar(String text) {
        String candidate = normalized(text).replaceFirst("[。.!！?？]+$", "");
        return ABSOLUTE.matcher(candidate).matches();
    }

    static boolean mentions(String text) {
        String normalized = normalized(text);
        return ABSOLUTE.matcher(normalized).find() || RELATIVE.matcher(normalized).find();
    }

    static boolean incompleteCalendar(String text) {
        return normalized(text).matches("\\d{4}[-/.年][\\d./年月-]*[。.!！?？]?");
    }

    static LocalDate deadline(String text, boolean expectingDate) {
        String candidate = normalized(text);
        var revision = CORRECTION.matcher(candidate);
        int end = -1;
        while (revision.find()) end = revision.end();
        if (end >= 0 && mentions(candidate.substring(end))) candidate = candidate.substring(end);
        List<LocalDate> parsed = new ArrayList<>();
        var date = ABSOLUTE.matcher(candidate);
        while (date.find()) {
            try {
                if (date.group(1) != null) {
                    if (!date.group(2).equals(date.group(4))) throw new DateTimeException("Inconsistent separators");
                    parsed.add(LocalDate.of(Integer.parseInt(date.group(1)), Integer.parseInt(date.group(3)), Integer.parseInt(date.group(5))));
                } else {
                    parsed.add(LocalDate.of(Integer.parseInt(date.group(6)), Integer.parseInt(date.group(7)), Integer.parseInt(date.group(8))));
                }
            } catch (DateTimeException invalid) {
                throw invalid();
            }
        }
        var relative = RELATIVE.matcher(ABSOLUTE.matcher(candidate).replaceAll(" ").strip());
        while (relative.find()) {
            String count = relative.group(1).replace('两', '二');
            int ordinal = "一二三四五六七八九十".indexOf(count);
            long days = ordinal < 0 ? Long.parseLong(count) : ordinal + 1L;
            parsed.add(DailyPlanProtection.today().plusDays(days * ("周".equals(relative.group(2)) ? 7 : 1)));
        }
        if (new LinkedHashSet<>(parsed).size() > 1) {
            throw new Invalid("这句话包含多个不同的截止日期。请确认使用哪一天，已填信息会保留。");
        }
        if (parsed.isEmpty() && expectingDate && (MALFORMED.matcher(candidate).find() || incompleteCalendar(candidate))) throw invalid();
        return parsed.isEmpty() ? null : parsed.get(0);
    }

    private static String normalized(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC).strip();
    }

    private static Invalid invalid() {
        return new Invalid("请填写有效的截止日期，例如 YYYY/MM/DD、YYYY-MM-DD 或「两周后」。原草稿和已填信息会保留。");
    }

    static final class Invalid extends RuntimeException {
        Invalid(String message) { super(message); }
    }
}
