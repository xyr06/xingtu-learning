package com.a3.multi_agent_backend.utils;

import java.util.Random;

public class NicknameUtil {

    // 形容词库（突出 AI、科技、探索感）
    private static final String[] ADJECTIVES = {
            "量子", "极客", "深度", "逻辑", "跃迁",
            "智能", "矩阵", "赛博", "求知", "硬核",
            "开源", "星际", "云端", "全息", "参数"
    };

    // 名词库（突出 学习者、宇宙元素、节点感）
    private static final String[] NOUNS = {
            "探索者", "星辰", "节点", "旅人", "脉冲",
            "引力", "极光", "游侠", "创客", "引擎",
            "领航员", "极客", "新星", "观察者", "灯塔"
    };

    /**
     * 生成随机昵称 (例如: "量子探索者")
     */
    public static String generateRandomNickname() {
        Random random = new Random();
        String adj = ADJECTIVES[random.nextInt(ADJECTIVES.length)];
        String noun = NOUNS[random.nextInt(NOUNS.length)];

        return adj + noun;
    }
}