package com.a3.multi_agent_backend.service.impl;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class QuestionFollowUpContextTest {
    @ParameterizedTest
    @ValueSource(strings={"那双方交换什么呢", "两边呢", "具体呢", "举个例子"})
    void keepsTheSubjectForShortFollowUps(String question) {
        var prompt=ChatConversationContext.legacyPrompt(question,List.of(
                Map.of("role","user","content","计算机网络里TCP三次握手有什么用"),
                Map.of("role","assistant","content","双方交换初始序号并确认收发状态。")));
        assertThat(prompt.retrieval()).contains("TCP三次握手",question);
    }
}
