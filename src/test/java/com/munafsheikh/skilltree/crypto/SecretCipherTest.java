package com.munafsheikh.skilltree.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class SecretCipherTest {

    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);
    private final SecretCipher cipher = new SecretCipher(KEY);

    @Test
    void roundTrips() {
        var sealed = cipher.encrypt("hunter2", SecretCipher.aad(1L, "API_KEY"));
        assertThat(cipher.decrypt(sealed.ciphertext(), sealed.nonce(), SecretCipher.aad(1L, "API_KEY")))
                .isEqualTo("hunter2");
        assertThat(new String(sealed.ciphertext(), StandardCharsets.UTF_8)).doesNotContain("hunter2");
        assertThat(sealed.keyId()).hasSize(16);
    }

    @Test
    void usesAFreshNoncePerEncryption() {
        var a = cipher.encrypt("same", "aad");
        var b = cipher.encrypt("same", "aad");
        assertThat(a.nonce()).isNotEqualTo(b.nonce());
        assertThat(a.ciphertext()).isNotEqualTo(b.ciphertext());
    }

    @Test
    void rejectsCiphertextMovedToAnotherTreeOrName() {
        var sealed = cipher.encrypt("v", SecretCipher.aad(1L, "A"));
        assertThatThrownBy(() -> cipher.decrypt(sealed.ciphertext(), sealed.nonce(), SecretCipher.aad(2L, "A")))
                .isInstanceOf(SecretCipher.SecretDecryptionException.class);
        assertThatThrownBy(() -> cipher.decrypt(sealed.ciphertext(), sealed.nonce(), SecretCipher.aad(1L, "B")))
                .isInstanceOf(SecretCipher.SecretDecryptionException.class);
    }

    @Test
    void rejectsTamperedCiphertext() {
        var sealed = cipher.encrypt("value", "aad");
        sealed.ciphertext()[0] ^= 1;
        assertThatThrownBy(() -> cipher.decrypt(sealed.ciphertext(), sealed.nonce(), "aad"))
                .isInstanceOf(SecretCipher.SecretDecryptionException.class);
    }

    @Test
    void rejectsADifferentKey() {
        var sealed = cipher.encrypt("value", "aad");
        byte[] other = new byte[32];
        other[0] = 1;
        var wrong = new SecretCipher(Base64.getEncoder().encodeToString(other));
        assertThatThrownBy(() -> wrong.decrypt(sealed.ciphertext(), sealed.nonce(), "aad"))
                .isInstanceOf(SecretCipher.SecretDecryptionException.class);
    }

    @Test
    void refusesMissingOrShortKeys() {
        assertThatThrownBy(() -> new SecretCipher("")).hasMessageContaining("required");
        assertThatThrownBy(() -> new SecretCipher("not base64!")).hasMessageContaining("base64");
        assertThatThrownBy(() -> new SecretCipher(Base64.getEncoder().encodeToString(new byte[16])))
                .hasMessageContaining("32 bytes");
    }
}
