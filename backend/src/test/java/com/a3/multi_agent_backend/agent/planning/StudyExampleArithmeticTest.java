package com.a3.multi_agent_backend.agent.planning;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StudyExampleArithmeticTest {
    @Test void verifiesExplicitAdditionSubtractionAndDebitCreditBalance() {
        assertThat(StudyExampleArithmetic.consistent("100,000 + 200,000 + 80,000 = 355,000")).isFalse();
        assertThat(StudyExampleArithmetic.consistent("初始余额 120 − 支出 35 = 85")).isTrue();
        assertThat(StudyExampleArithmetic.consistent("初始余额 120 − 支出 35 = 90")).isFalse();
        assertThat(StudyExampleArithmetic.consistent("借：银行存款 1,000，贷：实收资本 900。")).isFalse();
        assertThat(StudyExampleArithmetic.consistent("借：银行存款 1,000\n借：库存现金 200\n贷：实收资本 1,200")).isTrue();
        assertThat(StudyExampleArithmetic.consistent("借方：银行存款 1,000，库存现金 200；贷方：实收资本 1,200")).isTrue();
        assertThat(StudyExampleArithmetic.consistent("借方：银行存款 1,000，库存现金 200；贷方：实收资本 200")).isFalse();
    }
}
