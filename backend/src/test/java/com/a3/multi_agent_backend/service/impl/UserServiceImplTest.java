package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.service.OssStorageService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

class UserServiceImplTest {

    private final UserServiceImpl userService = new UserServiceImpl(
            mock(OssStorageService.class),
            "target/test-uploads"
    );

    @Test
    void acceptsPresetLearningPreferenceTags() {
        String json = ReflectionTestUtils.invokeMethod(
                userService,
                "toJson",
                List.of("图解学习", "练习巩固")
        );

        assertEquals("[\"图解学习\",\"练习巩固\"]", json);
    }

    @Test
    void rejectsArbitraryLearningPreferenceText() {
        assertThrows(
                BusinessException.class,
                () -> ReflectionTestUtils.invokeMethod(
                        userService,
                        "toJson",
                        List.of("今天不想学习")
                )
        );
    }
}
