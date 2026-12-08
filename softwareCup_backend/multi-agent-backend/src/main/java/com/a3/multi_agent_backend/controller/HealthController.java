package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.common.BaseResponse;
import com.a3.multi_agent_backend.common.ResultUtils;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {
    private final ApplicationAvailability availability;
    private final JdbcTemplate jdbc;

    public HealthController(ApplicationAvailability availability, JdbcTemplate jdbc) {
        this.availability = availability;
        this.jdbc = jdbc;
    }

    @GetMapping("/health")
    public BaseResponse<String> health() {
        return ResultUtils.success("系统运行正常");
    }

    @GetMapping("/ready")
    public ResponseEntity<Void> ready() {
        if (availability.getReadinessState() != ReadinessState.ACCEPTING_TRAFFIC) {
            return ResponseEntity.status(503).build();
        }
        try {
            jdbc.queryForObject("SELECT 1 FROM agent_run_admission WHERE lock_id = 1", Integer.class);
            return ResponseEntity.ok().build();
        } catch (DataAccessException unavailable) {
            return ResponseEntity.status(503).build();
        }
    }
}
