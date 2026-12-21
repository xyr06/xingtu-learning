package com.a3.multi_agent_backend.agent.run;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ChatArithmeticTest {
    @ParameterizedTest
    @CsvSource({"1+1等于几, 2", "请问，１＋１是多少？, 2", "３×（４＋２）等于多少？, 18",
            "5-3*2, -1", "0.5+0.25等于多少, 0.75", "2÷0, 除数不能为 0。"})
    void computesCompleteArithmeticQuestions(String input, String answer) {
        assertThat(ChatArithmetic.answer(input)).isEqualTo(answer);
    }

    @ParameterizedTest
    @ValueSource(strings = {"我要在2026-12-25学习", "2026-12-25", "每天45分钟", "1++", "给我制定一个学习计划"})
    void leavesPlanningFieldsAndIncompleteExpressionsForTheRouter(String input) {
        assertThat(ChatArithmetic.answer(input)).isNull();
    }
}
