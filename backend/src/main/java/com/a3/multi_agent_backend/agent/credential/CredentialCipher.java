package com.a3.multi_agent_backend.agent.credential;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * 账号级凭据的整条加密：AES-256-GCM，附加数据绑定 userId，主密钥只来自服务端配置。
 * 主密钥缺失或格式非法时给出可诊断状态，而不是静默降级成明文存储。
 */
@Component
public class CredentialCipher {
    public static final String MISSING = "MASTER_KEY_MISSING";
    public static final String MALFORMED = "MASTER_KEY_MALFORMED";
    private static final String PREFIX = "v1";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final State state;
    private final String problem;
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public CredentialCipher(@Value("${agent.credential.master-key:}") String masterKey) {
        SecretKeySpec parsed = null;
        String detectedProblem = null;
        if (masterKey == null || masterKey.isBlank()) {
            detectedProblem = MISSING;
        } else {
            byte[] material = readKeyMaterial(masterKey.strip());
            if (material == null) {
                detectedProblem = MALFORMED;
            } else {
                parsed = new SecretKeySpec(material, "AES");
            }
        }
        this.key = parsed;
        this.problem = detectedProblem;
        this.state = parsed == null ? State.UNAVAILABLE : State.READY;
    }

    private static byte[] readKeyMaterial(String value) {
        byte[] decoded = decodeBase64(value);
        if (decoded != null && decoded.length == 32) {
            return decoded;
        }
        if (value.length() == 64 && value.matches("[0-9a-fA-F]{64}")) {
            return HexFormat.of().parseHex(value);
        }
        if (value.length() >= 16) {
            try {
                return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            } catch (java.security.NoSuchAlgorithmException impossible) {
                return null;
            }
        }
        return null;
    }

    private static byte[] decodeBase64(String value) {
        try {
            return Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException notBase64) {
            return null;
        }
    }

    public State state() {
        return state;
    }

    public boolean ready() {
        return state == State.READY;
    }

    public String problem() {
        return problem;
    }

    /** 加密整条 Key；返回 v1:<iv>:<ciphertext> 形式，不含明文字节。 */
    public String encrypt(String userId, String plaintext) {
        requireReady();
        if (plaintext == null || plaintext.isBlank()) {
            throw new IllegalArgumentException("credential must not be blank");
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(aad(userId));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            Base64.Encoder encoder = Base64.getEncoder();
            return PREFIX + ":" + encoder.encodeToString(iv) + ":" + encoder.encodeToString(encrypted);
        } catch (Exception failure) {
            throw new IllegalStateException("credential encryption failed", failure);
        }
    }

    /** 解密；主密钥变更或数据被篡改时抛 {@link CredentialUnavailableException}。 */
    public String decrypt(String userId, String stored) {
        requireReady();
        if (stored == null || stored.isBlank()) {
            throw new CredentialUnavailableException("CREDENTIAL_MISSING", "账号凭据为空");
        }
        String[] parts = stored.split(":");
        if (parts.length != 3 || !PREFIX.equals(parts[0])) {
            throw new CredentialUnavailableException("CREDENTIAL_MALFORMED", "账号凭据格式不合法");
        }
        try {
            byte[] iv = Base64.getDecoder().decode(parts[1]);
            byte[] encrypted = Base64.getDecoder().decode(parts[2]);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(aad(userId));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (AEADBadTagException tampered) {
            throw new CredentialUnavailableException("CREDENTIAL_UNREADABLE",
                    "账号凭据无法用当前主密钥解密，请重新保存 Key");
        } catch (Exception failure) {
            throw new CredentialUnavailableException("CREDENTIAL_UNREADABLE", "账号凭据无法解密，请重新保存 Key");
        }
    }

    private void requireReady() {
        if (!ready()) {
            throw new CredentialUnavailableException(MISSING.equals(problem) ? MISSING : MALFORMED,
                    MISSING.equals(problem)
                            ? "服务端未配置凭据主密钥（agent.credential.master-key），账号级 Key 暂不可用"
                            : "服务端凭据主密钥格式不合法，账号级 Key 暂不可用");
        }
    }

    private static byte[] aad(String userId) {
        return ("agent-model-credential:" + userId).getBytes(StandardCharsets.UTF_8);
    }

    /** 可回显的掩码：只保留首 3 位与末 4 位。 */
    public static String mask(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String value = key.strip();
        if (value.length() <= 12) {
            return "****";
        }
        return value.substring(0, 3) + "****" + value.substring(value.length() - 4);
    }

    public enum State {
        READY, UNAVAILABLE
    }
}
