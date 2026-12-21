package com.a3.multi_agent_backend.agent.run;

import com.a3.multi_agent_backend.service.DailyPlanProtection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChatPlanningDateTest {
    @ParameterizedTest
    @ValueSource(strings = {"2030/12/20", "2030-12-20", "2030年12月20日", "２０３０／１２／２０？"})
    void keepsCompleteCalendarTokensOutOfArithmetic(String text) {
        assertThat(ChatArithmetic.answer(text)).isNull();
        assertThat(ChatPlanningDate.deadline(text, true)).isEqualTo(LocalDate.of(2030, 12, 20));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2030/02/30", "2030/02-20", "2030/02", "2030.02.20", "2030-02-20 或 2030/02/21", "两周后或三周后"})
    void rejectsInvalidOrConflictingInputs(String text) {
        assertThatThrownBy(() -> ChatPlanningDate.deadline(text, true)).isInstanceOf(ChatPlanningDate.Invalid.class);
    }

    @Test
    void handlesAliasesExplicitCorrectionsAndDivision() {
        assertThat(ChatPlanningDate.deadline("2030/12/20，也就是2030年12月20日", true)).isEqualTo(LocalDate.of(2030, 12, 20));
        assertThat(ChatPlanningDate.deadline("原来2030/12/20，改成三周后", true)).isEqualTo(DailyPlanProtection.today().plusWeeks(3));
        assertThat(ChatArithmetic.answer("计算 2028/12/13")).isEqualTo("13");
        assertThat(ChatArithmetic.answer("12/3")).isEqualTo("4");
    }
}
