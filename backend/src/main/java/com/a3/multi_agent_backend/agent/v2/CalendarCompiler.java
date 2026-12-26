package com.a3.multi_agent_backend.agent.v2;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.*;
import java.util.*;

final class CalendarCompiler {
    private CalendarCompiler() {}

    static ObjectNode compile(ObjectNode c) {
        for(String field:List.of("rules","off"))
            if(c.has(field)&&!c.get(field).isArray()) throw new IllegalArgumentException(field+" 应为数组");
        var start = LocalDate.parse(c.path("start").asText());
        var end = c.hasNonNull("durationDays")
                ? start.plusDays(integer(c.get("durationDays"),1,3661)-1L)
                : c.hasNonNull("end")?LocalDate.parse(c.get("end").asText()):LocalDate.parse(c.path("examDate").asText()).minusDays(1);
        if (c.hasNonNull("examDate")) {
            var exam = LocalDate.parse(c.get("examDate").asText());
            if (!end.isBefore(exam)) end = exam.minusDays(1);
        }
        if (end.isBefore(start) || end.toEpochDay()-start.toEpochDay()>3660)
            throw new IllegalArgumentException("请核对学习阶段日期");
        Set<LocalDate> off = new HashSet<>();
        for (var day : c.path("off")) off.add(LocalDate.parse(day.asText()));
        var caps = new TreeMap<LocalDate,Integer>();
        var rank = new HashMap<LocalDate,Integer>();
        var conflicts = new TreeSet<LocalDate>();
        boolean budgetOnly = c.hasNonNull("totalMinutes") && c.path("rules").isEmpty();
        if (budgetOnly) start.datesUntil(end.plusDays(1)).forEach(d -> caps.put(d,1440));
        for (var r : c.path("rules")) {
            if(!r.isObject()||r.has("startMinute")||r.has("endMinute")||r.has("slotId"))
                throw new IllegalArgumentException("只有每日时长时仅写 minutes 和 sourceFactId。早晚时段的 slotId 和分钟数或起止钟点必须位于同一条规则的 slots 数组内");
            for(String field:List.of("slots","weekdays"))
                if(r.has(field)&&!r.get(field).isArray()) throw new IllegalArgumentException(field+" 应为数组");
            var from = r.hasNonNull("from") ? LocalDate.parse(r.get("from").asText()) : start;
            var to = r.hasNonNull("to") ? LocalDate.parse(r.get("to").asText()) : end;
            if (from.isAfter(to)) throw new IllegalArgumentException("区间起止颠倒");
            int priority = from.equals(to) ? 3 : from.isAfter(start)||to.isBefore(end) ? 2 : 1;
            var weekdays = EnumSet.noneOf(DayOfWeek.class);
            for (var n : r.path("weekdays")) weekdays.add(DayOfWeek.of(integer(n,1,7)));
            int minutes = capacity(r);
            for (var d=start; !d.isAfter(end); d=d.plusDays(1)) {
                if (d.isBefore(from)||d.isAfter(to)||off.contains(d)
                        || !weekdays.isEmpty()&&!weekdays.contains(d.getDayOfWeek())) continue;
                int current = rank.getOrDefault(d,0);
                if (priority>current) {
                    rank.put(d,priority);
                    caps.put(d,minutes);
                    conflicts.remove(d);
                } else if (priority==current && caps.get(d)!=minutes) conflicts.add(d);
            }
        }
        if (!conflicts.isEmpty()) throw new IllegalArgumentException("可用时间冲突 "+conflicts);
        off.forEach(caps::remove);
        int available = caps.values().stream().mapToInt(i->i).sum();
        int total = c.hasNonNull("totalMinutes") ? integer(c.get("totalMinutes"),1,Integer.MAX_VALUE) : available;
        if (total>available) throw new IllegalArgumentException("缺少 "+(total-available)+" 分钟");
        if (total==0) throw new IllegalArgumentException("没有可用学习时间");
        // Water filling preserves short days and spreads a shared budget across remaining days.
        int left=total, days=caps.size();
        var ordered=new ArrayList<>(caps.entrySet());
        ordered.sort(Map.Entry.comparingByValue());
        for (var entry : ordered) {
            int allotted=Math.min(entry.getValue(),(left+days-1)/days);
            entry.setValue(allotted);
            left-=allotted;
            days--;
        }
        var result=c.deepCopy().put("end",end.toString()).put("minutes",total);
        var dates=result.putArray("dates");
        caps.forEach((d,n)->{if(n>0) dates.addObject().put("date",d.toString()).put("minutes",n);});
        return result.put("days",dates.size());
    }

    static int integer(JsonNode n,int min,int max) {
        if(n==null || !n.isIntegralNumber() || !n.canConvertToInt() || n.intValue()<min || n.intValue()>max)
            throw new IllegalArgumentException("整数超出范围 "+min+"–"+max);
        return n.intValue();
    }

    private static int capacity(JsonNode r) {
        if (r.path("slots").isEmpty()) return integer(r.get("minutes"),0,1440);
        if (r.hasNonNull("minutes")) throw new IllegalArgumentException("时段与时长不能重复指定");
        var occupied=new BitSet(1440);
        var durations=new HashMap<String,Integer>();
        for(var slot:r.get("slots")) {
            if(slot.hasNonNull("minutes")) {
                if(slot.has("startMinute")||slot.has("endMinute"))
                    throw new IllegalArgumentException("同一时段不能混填分钟数和起止钟点");
                var id=slot.path("slotId").asText("");
                int n=integer(slot.get("minutes"),1,1440);
                if(id.isBlank() || durations.computeIfAbsent(id,key->n)!=n)
                    throw new IllegalArgumentException("请核对时段编号");
            } else {
                int a=integer(slot.get("startMinute"),0,1439), b=integer(slot.get("endMinute"),1,1440);
                if(a>=b) throw new IllegalArgumentException("请按日拆分跨夜时段");
                occupied.set(a,b);
            }
        }
        int n=occupied.cardinality()+durations.values().stream().mapToInt(i->i).sum();
        if(n>1440) throw new IllegalArgumentException("时段超过一天");
        return n;
    }
}
