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

    private static final Pattern EXAM = Pattern.compile("期末|考试|开考|日考|[月日]考|(?<=\\d)考|\\bexam\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SHORT_EXAM_DATE = Pattern.compile("(?<![\\d./年月-])(\\d{1,2})(?:[./]|月)(\\d{1,2})日?(?![\\d./-])");

    private static final String DATE_TOKEN = "(?:\\d{4}(?:[-/.]|年))?\\d{1,2}(?:[-/.]|月)\\d{1,2}日?";
    private static final Pattern PERIOD = Pattern.compile("(?<![\\d./-])(" + DATE_TOKEN
            + ")\\s*(?:开始)?\\s*(?:至|到|~|—|–|\\s-\\s)\\s*(" + DATE_TOKEN + "|\\d{1,2}日)(?![\\d./-])");
    private static final Pattern CALENDAR_TOKEN = Pattern.compile("(?:(\\d{4})(?:[-/.]|年))?(\\d{1,2})(?:[-/.]|月)(\\d{1,2})日?");
    private static final Pattern START = Pattern.compile(
            "(?:从|自)\\s*(" + DATE_TOKEN + ")\\s*(?:起|开始)|(?:学习)?(?:起始日期|开始日期)\\s*(?:是|为|[:：])?\\s*("
                    + DATE_TOKEN + ")|\\bstart(?:ing)?(?:\\s+(?:date|on))?\\s*[:：]?\\s*(" + DATE_TOKEN + ")",
            Pattern.CASE_INSENSITIVE);

    private ChatPlanningDate() {}

    record Period(LocalDate start, LocalDate end) {}

    static Period period(String text, LocalDate today) {
        var range = PERIOD.matcher(normalized(text));
        if (!range.find()) return null;
        try {
            LocalDate start = calendarToken(range.group(1), today);
            String last = range.group(2);
            LocalDate end = last.matches("\\d{1,2}日")
                    ? start.withDayOfMonth(Integer.parseInt(last.substring(0, last.length()-1)))
                    : calendarToken(last, start);
            if (range.find() || start.isBefore(today) || end.isBefore(start)
                    || java.time.temporal.ChronoUnit.DAYS.between(start, end) > 89) return null;
            return new Period(start, end);
        } catch (DateTimeException invalid) {
            return null;
        }
    }

    static boolean mentionsPeriod(String text) {
        return PERIOD.matcher(normalized(text)).find();
    }

    static LocalDate studyStart(String text, LocalDate today) {
        var start = START.matcher(normalized(text));
        if (!start.find()) return null;
        try {
            var date = calendarToken(start.group(1) != null ? start.group(1)
                    : start.group(2) != null ? start.group(2) : start.group(3), today);
            return !start.find() && !date.isBefore(today) ? date : null;
        } catch (DateTimeException invalid) {
            return null;
        }
    }

    static String withoutStudyStart(String text) {
        return START.matcher(normalized(text)).replaceAll(" ");
    }

    private static LocalDate calendarToken(String token, LocalDate from) {
        var fields = CALENDAR_TOKEN.matcher(token);
        if (!fields.matches()) throw new DateTimeException("Invalid calendar token");
        int month = Integer.parseInt(fields.group(2));
        int day = Integer.parseInt(fields.group(3));
        if (fields.group(1) != null) return LocalDate.of(Integer.parseInt(fields.group(1)), month, day);
        return nextMonthDay(month, day, from);
    }

    private static LocalDate nextMonthDay(int month, int day, LocalDate from) {
        var monthDay = java.time.MonthDay.of(month, day);
        LocalDate date = monthDay.atYear(from.getYear());
        while (date.isBefore(from) || date.getDayOfMonth() != day) {
            date = monthDay.atYear(date.getYear() + 1);
        }
        return date;
    }

    static LocalDate examDate(String text, LocalDate today) {
        var dates = new LinkedHashSet<LocalDate>();
        for (String clause : withoutStudyStart(text).split("[，,。；;\\n]")) {
            if (!EXAM.matcher(clause).find()) continue;
            if (ABSOLUTE.matcher(clause).find() || RELATIVE.matcher(clause).find()) {
                dates.add(deadline(clause, true, today));
                continue;
            }
            var date = SHORT_EXAM_DATE.matcher(clause);
            while (date.find()) {
                try {
                    int month = Integer.parseInt(date.group(1));
                    int day = Integer.parseInt(date.group(2));
                    dates.add(nextMonthDay(month, day, today));
                } catch (DateTimeException invalid) {
                    throw invalid();
                }
            }
        }
        if (dates.size() > 1) throw new Invalid("这句话包含多个考试日期，请确认使用哪一天。");
        return dates.stream().findFirst().orElse(null);
    }

    static boolean bareCalendar(String text) {
        String candidate = normalized(text).replaceFirst("[。.!！?？]+$", "");
        return ABSOLUTE.matcher(candidate).matches();
    }

    static LocalDate pastExamDate(String text, LocalDate today) {
        try {
            LocalDate exam = examDate(text, today);
            return exam != null && exam.isBefore(today) ? exam : null;
        } catch (Invalid ambiguous) {
            return null;
        }
    }

    static boolean mentions(String text) {
        String normalized = normalized(text);
        return ABSOLUTE.matcher(normalized).find() || RELATIVE.matcher(normalized).find();
    }

    static boolean incompleteCalendar(String text) {
        return normalized(text).matches("\\d{4}[-/.年][\\d./年月-]*[。.!！?？]?");
    }

    static LocalDate deadline(String text, boolean expectingDate) {
        return deadline(text, expectingDate, DailyPlanProtection.today());
    }

    static LocalDate deadline(String text, boolean expectingDate, LocalDate today) {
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
            parsed.add(today.plusDays(days * ("周".equals(relative.group(2)) ? 7 : 1)));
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
