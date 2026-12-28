package com.munafsheikh.skilltree.service;

import com.munafsheikh.skilltree.domain.SkillRevision;
import com.munafsheikh.skilltree.domain.SecretAudit;
import com.munafsheikh.skilltree.domain.TreeNode;
import com.munafsheikh.skilltree.domain.TreeSecret;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/** Read models returned by services and serialised by the API. None of them carries a secret value. */
public final class Views {

    private Views() {
    }

    public record TreeView(Long id, String name, String handle, String description, Instant updatedAt,
                           Access access, String owner) {
        /** The name used in MCP calls: the slug, or {@code owner~slug} for a shared tree. */
        @com.fasterxml.jackson.annotation.JsonProperty("slug")
        public String slug() {
            return handle;
        }
    }

    public record ShareView(String username, String role) {
    }

    public record ImportResult(int created, int updated, int skipped) {
    }

    public record AuditView(String username, String action, String secretName, String via, Instant createdAt) {
        public static AuditView of(SecretAudit a) {
            return new AuditView(a.getUsername(), a.getAction().name(), a.getSecretName(), a.getVia(),
                    a.getCreatedAt());
        }
    }

    public record NodeView(Long id, Long parentId, String kind, String name, int position, String path,
                           String description) {
    }

    public record SkillView(Long id, Long treeId, String name, String path, String content, long version,
                            Instant updatedAt, Frontmatter frontmatter, Set<String> secretsReferenced) {
    }

    public record RevisionView(int revision, String createdBy, Instant createdAt, int length) {
        public static RevisionView of(SkillRevision r) {
            return new RevisionView(r.getRevision(), r.getCreatedBy(), r.getCreatedAt(), r.getContent().length());
        }
    }

    public record SecretView(String name, Instant createdAt, Instant updatedAt, List<String> usedBy) {
        public static SecretView of(TreeSecret s, List<String> usedBy) {
            return new SecretView(s.getName(), s.getCreatedAt(), s.getUpdatedAt(), usedBy);
        }
    }

    public record RenderedSkill(Long id, String path, String content, Set<String> missingSecrets,
                                boolean secretsWithheld) {
    }

    static NodeView node(TreeNode n, String path) {
        String description = n.isSkill() ? Frontmatter.parse(n.getContent()).description() : null;
        return new NodeView(n.getId(), n.getParentId(), n.getKind().name(), n.getName(), n.getPosition(), path,
                description);
    }
}
