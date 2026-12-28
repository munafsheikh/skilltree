package com.munafsheikh.skilltree.service;

import com.munafsheikh.skilltree.crypto.SecretCipher;
import com.munafsheikh.skilltree.domain.TreeSecret;
import com.munafsheikh.skilltree.repo.TreeSecretRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** At startup, re-encrypts secrets that were sealed with a previous master key. */
@Component
public class KeyRotation implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(KeyRotation.class);

    private final TreeSecretRepository secrets;
    private final SecretCipher cipher;

    public KeyRotation(TreeSecretRepository secrets, SecretCipher cipher) {
        this.secrets = secrets;
        this.cipher = cipher;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        rotate();
    }

    @Transactional
    public int rotate() {
        int rotated = 0;
        for (TreeSecret s : secrets.findByKeyIdNot(cipher.keyId())) {
            String aad = SecretCipher.aad(s.getTreeId(), s.getName());
            try {
                var sealed = cipher.encrypt(cipher.decrypt(s.getCiphertext(), s.getNonce(), aad, s.getKeyId()), aad);
                s.store(sealed.ciphertext(), sealed.nonce(), sealed.keyId());
                rotated++;
            } catch (SecretCipher.SecretDecryptionException e) {
                log.warn("Secret {} of tree {} cannot be decrypted with any configured key", s.getName(),
                        s.getTreeId());
            }
        }
        if (rotated > 0) {
            log.info("Re-encrypted {} secret(s) with the current master key", rotated);
        }
        return rotated;
    }
}
