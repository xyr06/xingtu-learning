package com.a3.multi_agent_backend.agent.credential;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 凭据加密：主密钥缺失可诊断、密文绑定账号、掩码不含明文。 */
class CredentialCipherTest {
    private static final String MASTER = "d1-test-master-key-0123456789abcdef";
    private static final String OTHER_MASTER = "d1-other-master-key-0123456789abcdef";
    private static final String SYNTHETIC_KEY = "sk-synthetic-0000000000000000abcd";

    @Test
    void roundTripKeepsPlainTextSecret() {
        CredentialCipher cipher = new CredentialCipher(MASTER);
        assertTrue(cipher.ready());
        String encrypted = cipher.encrypt("user-a", SYNTHETIC_KEY);
        assertNotEquals(SYNTHETIC_KEY, encrypted);
        assertFalse(encrypted.contains(SYNTHETIC_KEY));
        assertFalse(encrypted.contains("synthetic"));
        assertTrue(encrypted.startsWith("v1:"));
        assertEquals(SYNTHETIC_KEY, cipher.decrypt("user-a", encrypted));
    }

    @Test
    void ciphertextIsBoundToTheOwningAccount() {
        CredentialCipher cipher = new CredentialCipher(MASTER);
        String encrypted = cipher.encrypt("user-a", SYNTHETIC_KEY);
        CredentialUnavailableException failure = assertThrows(CredentialUnavailableException.class,
                () -> cipher.decrypt("user-b", encrypted));
        assertEquals("CREDENTIAL_UNREADABLE", failure.code());
    }

    @Test
    void wrongMasterKeyCannotDecrypt() {
        String encrypted = new CredentialCipher(MASTER).encrypt("user-a", SYNTHETIC_KEY);
        CredentialCipher other = new CredentialCipher(OTHER_MASTER);
        assertEquals("CREDENTIAL_UNREADABLE",
                assertThrows(CredentialUnavailableException.class, () -> other.decrypt("user-a", encrypted)).code());
    }

    @Test
    void tamperedCiphertextIsRejected() {
        CredentialCipher cipher = new CredentialCipher(MASTER);
        String encrypted = cipher.encrypt("user-a", SYNTHETIC_KEY);
        String[] parts = encrypted.split(":");
        char last = parts[2].charAt(parts[2].length() - 2);
        String tampered = parts[0] + ":" + parts[1] + ":" + parts[2].substring(0, parts[2].length() - 2)
                + (last == 'A' ? 'B' : 'A') + parts[2].charAt(parts[2].length() - 1);
        assertEquals("CREDENTIAL_UNREADABLE",
                assertThrows(CredentialUnavailableException.class, () -> cipher.decrypt("user-a", tampered)).code());
    }

    @Test
    void missingOrMalformedMasterKeyIsDiagnosable() {
        CredentialCipher missing = new CredentialCipher("");
        assertEquals(CredentialCipher.State.UNAVAILABLE, missing.state());
        assertEquals(CredentialCipher.MISSING, missing.problem());
        assertEquals(CredentialCipher.MISSING, assertThrows(CredentialUnavailableException.class,
                () -> missing.encrypt("user-a", SYNTHETIC_KEY)).code());

        CredentialCipher malformed = new CredentialCipher("short");
        assertEquals(CredentialCipher.MALFORMED, malformed.problem());

        CredentialCipher base64 = new CredentialCipher("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");
        assertTrue(base64.ready());
        CredentialCipher hex = new CredentialCipher("00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff");
        assertTrue(hex.ready());
    }

    @Test
    void maskedKeyNeverRevealsTheWholeSecret() {
        String masked = CredentialCipher.mask(SYNTHETIC_KEY);
        assertNotNull(masked);
        assertFalse(masked.contains("synthetic"));
        assertTrue(masked.startsWith("sk-"));
        assertTrue(masked.endsWith("abcd"));
        assertEquals("****", CredentialCipher.mask("short"));
        assertNull(CredentialCipher.mask("  "));
    }

    @Test
    void credentialContextMasksItsOwnKey() {
        AgentCredentialContext context = new AgentCredentialContext(AgentCredentialContext.ACCOUNT, "deepseek",
                "deepseek-chat", "https://api.deepseek.com", SYNTHETIC_KEY, null);
        assertTrue(context.configured());
        assertFalse(context.toString().contains(SYNTHETIC_KEY));
        assertTrue(context.toString().contains("sk-****abcd"));
    }
}
