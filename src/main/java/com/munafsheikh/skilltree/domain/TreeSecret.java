package com.munafsheikh.skilltree.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;

/** An encrypted secret scoped to one tree. The plaintext never leaves the service layer except for rendering. */
@Entity
@Table(name = "tree_secrets")
public class TreeSecret {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tree_id", nullable = false)
    private Long treeId;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(nullable = false)
    private byte[] ciphertext;

    @Column(nullable = false)
    private byte[] nonce;

    @Column(name = "key_id", nullable = false, length = 16)
    private String keyId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected TreeSecret() {
    }

    public TreeSecret(Long treeId, String name) {
        this.treeId = treeId;
        this.name = name;
    }

    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }

    public void store(byte[] ciphertext, byte[] nonce, String keyId) {
        this.ciphertext = ciphertext;
        this.nonce = nonce;
        this.keyId = keyId;
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Long getTreeId() {
        return treeId;
    }

    public String getName() {
        return name;
    }

    public byte[] getCiphertext() {
        return ciphertext;
    }

    public byte[] getNonce() {
        return nonce;
    }

    public String getKeyId() {
        return keyId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
