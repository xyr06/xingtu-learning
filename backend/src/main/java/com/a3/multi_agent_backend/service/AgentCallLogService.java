package com.a3.multi_agent_backend.service;

import com.a3.multi_agent_backend.mapper.AgentCallLogMapper;
import com.a3.multi_agent_backend.model.entity.AgentCallLog;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;

@Service
public class AgentCallLogService {

    private final AgentCallLogMapper agentCallLogMapper;

    public AgentCallLogService(AgentCallLogMapper agentCallLogMapper) {
        this.agentCallLogMapper = agentCallLogMapper;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String requestId, String operation, String input, String output, Outcome outcome, long elapsedMs) {
        AgentCallLog logEntity = new AgentCallLog();
        logEntity.setRequestId(requestId);
        logEntity.setAgentName(operation);
        logEntity.setInputJson(fingerprint(input));
        logEntity.setOutputJson(fingerprint(output));
        logEntity.setStatus(outcome == Outcome.SUCCEEDED ? "success" : "failed");
        if (outcome != Outcome.SUCCEEDED) logEntity.setErrorMessage(outcome.name());
        logEntity.setCostMs(elapsedMs);
        logEntity.setCreatedAt(LocalDateTime.now());
        agentCallLogMapper.insert(logEntity);
    }

    private static String fingerprint(String value) {
        if (value == null) return null;
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            return "{\"sha256\":\"" + HexFormat.of().formatHex(digest) + "\",\"bytes\":" + bytes.length + "}";
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    public enum Outcome {
        SUCCEEDED, EMPTY_OUTPUT, WORKFLOW_REJECTED, HTTP_FAILURE, CONNECTION_FAILURE, INVALID_RESPONSE
    }
}
