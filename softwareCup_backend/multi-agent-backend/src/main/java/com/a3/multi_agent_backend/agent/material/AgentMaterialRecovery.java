package com.a3.multi_agent_backend.agent.material;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 启动自检：
 * 1. 上次进程遗留的 PROCESSING 资料收敛为可重试失败，避免永久卡住；
 * 2. 修复 D1 遗留的替换状态（旧版本已 SUPERSEDED 但替代版本失败/缺失）。
 * 两步都只处理不一致的行，可重复执行。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 3)
public class AgentMaterialRecovery implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(AgentMaterialRecovery.class);
    private final AgentMaterialService materials;
    private final boolean repairOnStartup;

    public AgentMaterialRecovery(AgentMaterialService materials,
                                 @Value("${agent.material.repair-on-startup:true}") boolean repairOnStartup) {
        this.materials = materials;
        this.repairOnStartup = repairOnStartup;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            materials.recoverInterrupted();
        } catch (RuntimeException unavailable) {
            // 启动不因资料库自检失败而中断；资料在下次启动或重试时继续收敛。
            log.warn("Star material recovery skipped, type={}", unavailable.getClass().getSimpleName());
        }
        if (repairOnStartup) {
            try {
                Map<String, Object> repaired = materials.repairLegacyReplacements();
                log.info("Star material version chain check, result={}", repaired);
            } catch (RuntimeException unavailable) {
                log.warn("Star material replacement repair skipped, type={}", unavailable.getClass().getSimpleName());
            }
        }
        try {
            materials.scheduleIndexBackfill();
        } catch (RuntimeException unavailable) {
            log.warn("Star material search backfill not scheduled, type={}", unavailable.getClass().getSimpleName());
        }
    }
}
