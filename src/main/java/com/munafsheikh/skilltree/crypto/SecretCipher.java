package com.munafsheikh.skilltree.crypto;

import com.munafsheikh.skilltree.config.SkilltreeProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * AES-256-GCM envelope for tree secrets. Each value gets a fresh 96-bit nonce, and the associated data binds the
 * ciphertext to its tree and secret name, so a row copied to another tree or renamed fails to decrypt.
 */
@Component
public class SecretCipher {

    private static final String TRANSFORM = "AES/GCM/NoPadding";
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKey key;
    private final String keyId;
    private final SecureRandom random = new SecureRandom();

    private final Map<String, SecretKey> previous = new HashMap<>();

    @Autowired
    public SecretCipher(SkilltreeProperties props) {
        this(props.masterKey());
        for (String old : props.previousMasterKeys()) {
            if (!old.isBlank()) {
                SecretCipher cipher = new SecretCipher(old);
                previous.put(cipher.keyId, cipher.key);
            }
        }
    }

    public SecretCipher(String base64Key) {
        if (base64Key == null || base64Key.isBlank()) {
            throw new IllegalStateException(
                    "skilltree.master-key (env SKILLTREE_MASTER_KEY) is required: a base64-encoded 32-byte key. "
                            + "Generate one with: openssl rand -base64 32");
        }
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(base64Key.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("skilltree.master-key is not valid base64", e);
        }
        if (raw.length != 32) {
            throw new IllegalStateException("skilltree.master-key must decode to 32 bytes, got " + raw.length);
        }
        this.key = new SecretKeySpec(raw, "AES");
        this.keyId = fingerprint(raw);
    }

    public record Sealed(byte[] ciphertext, byte[] nonce, String keyId) {
    }

    public Sealed encrypt(String plaintext, String aad) {
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORM);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
            return new Sealed(cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8)), nonce, keyId);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Secret encryption failed", e);
        }
    }

    public String decrypt(byte[] ciphertext, byte[] nonce, String aad) {
        return decrypt(key, ciphertext, nonce, aad);
    }

    /** Decrypts with whichever configured key produced the row. */
    public String decrypt(byte[] ciphertext, byte[] nonce, String aad, String rowKeyId) {
        return decrypt(previous.getOrDefault(rowKeyId, key), ciphertext, nonce, aad);
    }

    private static String decrypt(SecretKey key, byte[] ciphertext, byte[] nonce, String aad) {
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORM);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new SecretDecryptionException(e);
        }
    }

    /** Short, non-reversible id of the active key, stored per row to detect key rotation. */
    public String keyId() {
        return keyId;
    }

    public static String aad(Long treeId, String name) {
        return "skilltree:tree:" + treeId + ":secret:" + name;
    }

    private static String fingerprint(byte[] raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw);
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static class SecretDecryptionException extends RuntimeException {
        SecretDecryptionException(Throwable cause) {
            super("Secret could not be decrypted (wrong master key or tampered data)", cause);
        }
    }
}
