package com.munafsheikh.skilltree.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;

/** A folder or a skill within a tree. Skills hold markdown content; folders hold children. */
@Entity
@Table(name = "tree_nodes")
public class TreeNode {

    public enum Kind { FOLDER, SKILL }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tree_id")
    private SkillTree tree;

    @Column(name = "parent_id")
    private Long parentId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private Kind kind;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false)
    private int position;

    @Column(columnDefinition = "text")
    private String content;

    /** Content version; bumped only by content saves (compare-and-set in the repository). */
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected TreeNode() {
    }

    public TreeNode(SkillTree tree, Long parentId, Kind kind, String name, int position, String content) {
        this.tree = tree;
        this.parentId = parentId;
        this.kind = kind;
        this.name = name;
        this.position = position;
        this.content = kind == Kind.SKILL ? (content == null ? "" : content) : null;
    }

    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }

    public boolean isSkill() {
        return kind == Kind.SKILL;
    }

    public Long getId() {
        return id;
    }

    public SkillTree getTree() {
        return tree;
    }

    public Long getParentId() {
        return parentId;
    }

    public void setParentId(Long parentId) {
        this.parentId = parentId;
    }

    public Kind getKind() {
        return kind;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public int getPosition() {
        return position;
    }

    public void setPosition(int position) {
        this.position = position;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
