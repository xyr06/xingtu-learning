package com.a3.multi_agent_backend.service;

import com.a3.multi_agent_backend.model.entity.DailyPlan;
import com.a3.multi_agent_backend.model.entity.DailyPlanFeedback;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.ZoneId;

public final class DailyPlanProtection {
    private DailyPlanProtection() {
    }

    public static LocalDate today() {
        return LocalDate.now(ZoneId.of("Asia/Shanghai"));
    }

    public static boolean mustPreserve(DailyPlan plan, DailyPlanFeedback feedback, LocalDate today) {
        if (plan == null) {
            return false;
        }
        return (plan.getPlanDate() != null && plan.getPlanDate().isBefore(today))
                || "done".equals(plan.getStatus()) || "doing".equals(plan.getStatus())
                || (feedback != null && (
                (feedback.getCompletionRate() != null && feedback.getCompletionRate() > 0)
                        || feedback.getCompletedAt() != null
                        || (feedback.getActualMinutes() != null && feedback.getActualMinutes() > 0)
                        || StringUtils.hasText(feedback.getFeedback())
                        || StringUtils.hasText(feedback.getCompletedTaskIndexes())));
    }
}
