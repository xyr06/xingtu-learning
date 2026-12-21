package com.a3.multi_agent_backend.utils;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtUtilTest {

    @Test
    void rejectsEmptySecret() {
        assertThrows(IllegalStateException.class, () -> new JwtUtil(" ", 60_000));
    }

    @Test
    void signsAndVerifiesTokenWithInjectedSecret() {
        JwtUtil jwtUtil = new JwtUtil("x".repeat(32), 60_000);
        String token = jwtUtil.genToken(Map.of("id", "user-1"));

        assertEquals("user-1", jwtUtil.parseToken(token).get("id"));
    }
}
