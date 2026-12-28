package com.munafsheikh.skilltree.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "secret_audit")
public class SecretAudit {

    public enum Action { SET, DELETE, READ }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tree_id", nullable = false)
    private Long treeId;

    @Column(nullable = false, length = 64)
    private String username;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private Action action;

    @Column(name = "secret_name", nullable = false, length = 64)
    private String secretName;

    @Column(nullable = false, length = 8)
    private String via;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected SecretAudit() {
    }

    public SecretAudit(Long treeId, String username, Action action, String secretName, String via) {
        this.treeId = treeId;
        this.username = username;
        this.action = action;
        this.secretName = secretName;
        this.via = via;
    }

    public String getUsername() {
        return username;
    }

    public Action getAction() {
        return action;
    }

    public String getSecretName() {
        return secretName;
    }

    public String getVia() {
        return via;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
