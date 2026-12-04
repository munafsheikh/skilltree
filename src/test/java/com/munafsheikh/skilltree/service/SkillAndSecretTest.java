package com.munafsheikh.skilltree.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.munafsheikh.skilltree.IntegrationTest;
import com.munafsheikh.skilltree.TestSupport;
import com.munafsheikh.skilltree.domain.AppUser;
import com.munafsheikh.skilltree.domain.TreeNode;
import com.munafsheikh.skilltree.repo.TreeSecretRepository;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
class SkillAndSecretTest {

    @Autowired UserService users;
    @Autowired TreeService trees;
    @Autowired NodeService nodes;
    @Autowired SkillService skills;
    @Autowired SecretService secrets;
    @Autowired TreeSecretRepository secretRows;

    AppUser owner;
    Long treeId;
    Long skillId;

    @BeforeEach
    void setUp() {
        owner = TestSupport.newUser(users);
        treeId = trees.create(owner.getId(), "T", null).getId();
        skillId = nodes.create(owner.getId(), owner.getUsername(), treeId, null, TreeNode.Kind.SKILL, "deploy",
                "v0").id();
    }

    @Test
    void savesBumpVersionAndRecordRevisions() {
        var v1 = skills.save(owner.getId(), owner.getUsername(), skillId, "v1", 0);
        assertThat(v1.version()).isEqualTo(1);
        assertThat(skills.revisionContent(owner.getId(), skillId, 0)).isEqualTo("v0");
        assertThat(skills.revisionContent(owner.getId(), skillId, 1)).isEqualTo("v1");
    }

    @Test
    void staleSavesConflictInsteadOfOverwriting() {
        skills.save(owner.getId(), owner.getUsername(), skillId, "tab A", 0);
        assertThatThrownBy(() -> skills.save(owner.getId(), owner.getUsername(), skillId, "tab B", 0))
                .isInstanceOf(ConflictException.class);
        assertThat(skills.get(owner.getId(), skillId).content()).isEqualTo("tab A");
    }

    @Test
    void unchangedSaveIsANoOp() {
        var same = skills.save(owner.getId(), owner.getUsername(), skillId, "v0", 0);
        assertThat(same.version()).isZero();
        assertThat(skills.revisions(owner.getId(), skillId)).hasSize(1);
    }

    @Test
    void prunesRevisionsBeyondTheLimit() {
        for (int v = 0; v < 6; v++) {
            skills.save(owner.getId(), owner.getUsername(), skillId, "content " + (v + 1), v);
        }
        assertThat(skills.revisions(owner.getId(), skillId)).extracting(Views.RevisionView::revision)
                .containsExactly(6, 5, 4);
    }

    @Test
    void secretsAreEncryptedListedByNameAndRenderedIntoSkills() {
        skills.save(owner.getId(), owner.getUsername(), skillId,
                "token=${{ secrets.DEPLOY_TOKEN }} other=${{ secrets.NOPE }}", 0);
        secrets.put(owner.getId(), treeId, "DEPLOY_TOKEN", "tok-123-secret");

        var row = secretRows.findByTreeIdAndName(treeId, "DEPLOY_TOKEN").orElseThrow();
        assertThat(new String(row.getCiphertext(), StandardCharsets.UTF_8)).doesNotContain("tok-123-secret");

        var listed = secrets.list(owner.getId(), treeId);
        assertThat(listed).singleElement().satisfies(s -> {
            assertThat(s.name()).isEqualTo("DEPLOY_TOKEN");
            assertThat(s.usedBy()).containsExactly("deploy");
        });
        assertThat(listed.toString()).doesNotContain("tok-123-secret");

        var rendered = secrets.render(owner.getId(), skillId);
        assertThat(rendered.content()).isEqualTo("token=tok-123-secret other=${{ secrets.NOPE }}");
        assertThat(rendered.missingSecrets()).containsExactly("NOPE");
        assertThat(skills.get(owner.getId(), skillId).content()).doesNotContain("tok-123-secret");
    }

    @Test
    void replacingASecretKeepsOneRow() {
        secrets.put(owner.getId(), treeId, "K", "one");
        secrets.put(owner.getId(), treeId, "K", "two");
        assertThat(secretRows.findByTreeIdOrderByNameAsc(treeId)).hasSize(1);
    }

    @Test
    void secretsAreScopedToTheOwner() {
        AppUser other = TestSupport.newUser(users);
        assertThatThrownBy(() -> secrets.put(other.getId(), treeId, "K", "v")).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> secrets.render(other.getId(), skillId)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void searchFindsSkillsByContent() {
        skills.save(owner.getId(), owner.getUsername(), skillId, "Kubernetes rollout strategies", 0);
        assertThat(skills.search(owner.getId(), null, "rollout", 10)).extracting(Views.SkillView::name)
                .containsExactly("deploy");
        AppUser other = TestSupport.newUser(users);
        assertThat(skills.search(other.getId(), null, "rollout", 10)).isEmpty();
    }
}
