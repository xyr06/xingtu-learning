package com.a3.multi_agent_backend.agent.planning;

import java.time.LocalDate;
import java.util.List;
import java.util.regex.Pattern;

public record StudyCalendar(int weekdayMinutes, int weekendMinutes) {
    private static final Pattern GOAL_HORIZON = Pattern.compile(
            "(?<![0-9一二两三四五六七八九十])([1-9][0-9]{0,2}|[一二两三四五六七八九十]{1,3})"
                    + "\\s*(个月|个星期|星期|周|天|日|年)(?:之?内|之后|后|左右|(?=\\s*(?:能|可以|完成|达到|学会|掌握|通过|实现|入门|$)))");

    public static String goalCoverageNote(String goal, LocalDate start, LocalDate end) {
        if (goal == null || start == null || end == null || end.isBefore(start)) return "";
        var horizon = GOAL_HORIZON.matcher(goal);
        if (!horizon.find()) return "";
        String quantity = horizon.group(1);
        int count = quantity.matches("[0-9]+") ? Integer.parseInt(quantity) : chineseCount(quantity);
        if (count < 1) return "";
        String unit = horizon.group(2);
        var fullPeriodEnd = switch (unit) {
            case "年" -> start.plusYears(count);
            case "个月" -> start.plusMonths(count);
            case "周", "星期", "个星期" -> start.plusWeeks(count);
            default -> start.plusDays(count);
        };
        if (!end.isBefore(fullPeriodEnd.minusDays(1))) return "";
        return "目标周期为" + quantity + unit + "。目前排期只覆盖 " + start + " 至 " + end
                + "，用于推进阶段目标。后续可根据学习进展继续安排。";
    }

    private static int chineseCount(String quantity) {
        String digits = "零一二三四五六七八九";
        String normalized = quantity.replace('两', '二');
        int tens = normalized.indexOf('十');
        if (tens < 0) return normalized.length() == 1 ? digits.indexOf(normalized.charAt(0)) : 0;
        int leading = tens == 0 ? 1 : digits.indexOf(normalized.charAt(0));
        int trailing = tens + 1 == normalized.length() ? 0 : digits.indexOf(normalized.charAt(tens + 1));
        return leading * 10 + trailing;
    }

    public int limit(LocalDate date) {
        return date.getDayOfWeek().getValue() >= 6 ? weekendMinutes : weekdayMinutes;
    }

    public List<LocalDate> learningDates(LocalDate start, LocalDate end) {
        return start.datesUntil(end.plusDays(1)).filter(date -> limit(date) > 0).toList();
    }

    public int totalMinutes(LocalDate start, LocalDate end) {
        return start.datesUntil(end.plusDays(1)).mapToInt(this::limit).sum();
    }

    public static int weekendLimit(int weekday, Integer weekend, Boolean weekdaysOnly) {
        return weekend != null ? weekend : Boolean.TRUE.equals(weekdaysOnly) ? 0 : weekday;
    }
}
