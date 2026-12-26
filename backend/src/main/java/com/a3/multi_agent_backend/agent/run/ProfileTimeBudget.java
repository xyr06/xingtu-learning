package com.a3.multi_agent_backend.agent.run;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.EnumMap;
import java.util.Locale;
import java.util.regex.Pattern;

/** Parses stated time limits before the conversation chooses a question. */
record ProfileTimeBudget(Integer weekday, Integer weekend, Boolean weekdaysOnly) {
    private static final String WEEKDAYS = "工作日|平时|周一\\s*(?:到|至|[-—])\\s*周五|weekdays?\\b";
    private static final String WEEKENDS = "周末|双休日|休息日|weekends?\\b";
    private static final String QUANTITY = "([0-9]{1,3}(?:\\.[0-9]{1,2})?|[零一二两三四五六七八九十百]{1,5}(?:个半|又半)?|半)";
    private static final String UNIT = "(小时|分钟|分|hours?\\b|hrs?\\b|h\\b|min(?:ute)?s?\\b)";
    private static final Pattern SCOPED = Pattern.compile(
            "(" + WEEKENDS + "|" + WEEKDAYS + "|每天|每日|一天|daily\\b)"
                    + "[^0-9零一二两三四五六七八九十百半，,。；;\\r\\n]{0,16}" + QUANTITY + "\\s*" + UNIT,
            Pattern.CASE_INSENSITIVE);
    private static final Pattern WEEKDAY_LABEL = Pattern.compile(WEEKDAYS, Pattern.CASE_INSENSITIVE);
    private static final Pattern WEEKEND_LABEL = Pattern.compile(WEEKENDS, Pattern.CASE_INSENSITIVE);
    private static final Pattern OFF = Pattern.compile("(?:" + WEEKENDS
            + ")\\s*(?:不学(?:习)?|不安排(?:学习)?|休息|不上课|不排|off\\b)", Pattern.CASE_INSENSITIVE);
    private static final Pattern BARE = Pattern.compile(QUANTITY + "\\s*" + UNIT + "?", Pattern.CASE_INSENSITIVE);
    private static final Pattern REVISES = Pattern.compile("改一下|改为|改成|改到|更正|原定");

    private enum Slot { EVERY_DAY, WEEKDAY, WEEKEND }

    static ProfileTimeBudget parse(String input, boolean expectsWeekday, boolean expectsWeekend, boolean keepWeekend) {
        String text = Normalizer.normalize(input, Normalizer.Form.NFKC).strip();
        var caps = new EnumMap<Slot, Integer>(Slot.class);
        var matcher = SCOPED.matcher(text);
        while (matcher.find()) {
            String label = matcher.group(1);
            Slot slot = WEEKEND_LABEL.matcher(label).matches() ? Slot.WEEKEND
                    : WEEKDAY_LABEL.matcher(label).matches() ? Slot.WEEKDAY
                    : expectsWeekend ? Slot.WEEKEND : Slot.EVERY_DAY;
            Integer value = duration(matcher.group(2), matcher.group(3), slot == Slot.WEEKEND);
            if (value == null) continue;
            Integer previous = caps.put(slot, value);
            if (previous != null && !previous.equals(value) && !REVISES.matcher(text).find()) {
                throw new Conflict("同一时段有两个学习时长。请确认每个时段用多少分钟，已填信息会保留。");
            }
        }
        boolean explicitlyWeekday = caps.containsKey(Slot.WEEKDAY);
        for (String clause : text.split("[，,。；;\\r\\n]")) {
            var bare = BARE.matcher(clause.strip().replaceFirst("[。！？!?]+$", ""));
            if (!bare.matches() || !caps.isEmpty()) continue;
            Slot slot = expectsWeekend ? Slot.WEEKEND : expectsWeekday ? Slot.WEEKDAY : Slot.EVERY_DAY;
            if (bare.group(2) == null && !(expectsWeekday || expectsWeekend)) continue;
            Integer value = duration(bare.group(1), bare.group(2), slot == Slot.WEEKEND);
            if (value != null) caps.put(slot, value);
        }
        Integer weekday = caps.getOrDefault(Slot.WEEKDAY, caps.get(Slot.EVERY_DAY));
        Integer weekend = caps.getOrDefault(Slot.WEEKEND, keepWeekend ? null : caps.get(Slot.EVERY_DAY));
        if (OFF.matcher(text).find() || expectsWeekend && text.matches("(?:不学(?:习)?|不安排|休息)[。！!]?")) weekend = 0;
        Boolean weekdaysOnly = weekend != null ? Boolean.valueOf(weekend == 0)
                : weekday != null && explicitlyWeekday ? Boolean.TRUE : null;
        return new ProfileTimeBudget(weekday, weekend, weekdaysOnly);
    }

    static Integer duration(String quantity, String unit, boolean allowZero) {
        boolean half = quantity.endsWith("半");
        String whole = half ? quantity.replaceFirst("(?:个|又)?半$", "") : quantity;
        BigDecimal amount = whole.isEmpty() ? BigDecimal.ZERO
                : whole.matches("[0-9.]+") ? new BigDecimal(whole) : BigDecimal.valueOf(chineseNumber(whole));
        if (half) amount = amount.add(new BigDecimal("0.5"));
        String normalized = unit == null ? "" : unit.toLowerCase(Locale.ROOT);
        if ("小时".equals(normalized) || normalized.startsWith("h")) amount = amount.multiply(BigDecimal.valueOf(60));
        if (amount.signum() == 0 && allowZero) return 0;
        return amount.stripTrailingZeros().scale() <= 0 && amount.compareTo(BigDecimal.valueOf(5)) >= 0
                && amount.compareTo(BigDecimal.valueOf(240)) <= 0 ? amount.intValueExact() : null;
    }

    private static int chineseNumber(String number) {
        int sum = 0;
        int digit = 0;
        for (char character : number.replace('两', '二').toCharArray()) {
            if (character == '十' || character == '百') {
                sum += (digit == 0 ? 1 : digit) * (character == '十' ? 10 : 100);
                digit = 0;
            } else {
                digit = "零一二三四五六七八九".indexOf(character);
            }
        }
        return sum + digit;
    }

    static final class Conflict extends RuntimeException {
        Conflict(String message) { super(message); }
    }
}
