package com.munafsheikh.skilltree.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.munafsheikh.skilltree.IntegrationTest;
import com.munafsheikh.skilltree.TestSupport;
import com.munafsheikh.skilltree.crypto.SecretCipher;
import com.munafsheikh.skilltree.domain.ApiToken;
import com.munafsheikh.skilltree.domain.AppUser;
import com.munafsheikh.skilltree.domain.TreeNode;
import com.munafsheikh.skilltree.domain.TreeSecret;
import com.munafsheikh.skilltree.domain.TreeShare;
import com.munafsheikh.skilltree.repo.ApiTokenRepository;
import com.munafsheikh.skilltree.repo.TreeSecretRepository;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
class BacklogTest {

    @Autowired UserService users;
    @Autowired TreeService trees;
    @Autowired NodeService nodes;
    @Autowired SkillService skills;
    @Autowired SecretService secrets;
    @Autowired TransferService transfer;
    @Autowired GitSyncService git;
    @Autowired TokenService tokens;
    @Autowired ApiTokenRepository tokenRows;
    @Autowired TreeSecretRepository secretRows;
    @Autowired SecretCipher cipher;
    @Autowired KeyRotation rotation;
    @Autowired jakarta.persistence.EntityManager entities;

    AppUser owner;
    AppUser friend;
    Long treeId;
    Long skillId;

    @BeforeEach
    void setUp() {
        owner = TestSupport.newUser(users);
        friend = TestSupport.newUser(users);
        treeId = trees.create(owner.getId(), "Shared Ops", null).id();
        skillId = nodes.create(owner.getId(), owner.getUsername(), treeId, null, TreeNode.Kind.SKILL, "deploy",
                "key=${{ secrets.KEY }}").id();
        secrets.put(owner.getId(), treeId, "KEY", "s3cret");
    }

    @Test
    void readersSeePlaceholdersAndCannotChangeAnything() {
        trees.share(owner.getId(), treeId, friend.getUsername(), TreeShare.Role.READ);
        String handle = owner.getUsername() + "~shared-ops";
        assertThat(trees.list(friend.getId())).extracting(Views.TreeView::handle).containsExactly(handle);
        assertThat(trees.requireByHandle(friend.getId(), handle).getId()).isEqualTo(treeId);

        var rendered = secrets.render(friend.getId(), skillId);
        assertThat(rendered.content()).isEqualTo("key=${{ secrets.KEY }}");
        assertThat(rendered.secretsWithheld()).isTrue();
        assertThat(skills.search(friend.getId(), null, "deploy", 5)).hasSize(1);
        assertThatThrownBy(() -> skills.save(friend.getId(), "f", skillId, "x", 0))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> nodes.delete(friend.getId(), skillId)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> secrets.list(friend.getId(), treeId)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void writersEditButNeverReceiveSecretsOrManageTheTree() {
        trees.share(owner.getId(), treeId, friend.getUsername(), TreeShare.Role.WRITE);
        skills.save(friend.getId(), friend.getUsername(), skillId, "edited ${{ secrets.KEY }}", 0);
        assertThat(secrets.render(friend.getId(), skillId).content()).isEqualTo("edited ${{ secrets.KEY }}");
        assertThatThrownBy(() -> secrets.put(friend.getId(), treeId, "KEY", "x")).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> trees.delete(friend.getId(), treeId)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> trees.share(friend.getId(), treeId, owner.getUsername(), TreeShare.Role.READ))
                .isInstanceOf(ForbiddenException.class);

        trees.unshare(owner.getId(), treeId, friend.getUsername());
        assertThatThrownBy(() -> skills.get(friend.getId(), skillId)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void secretUseIsAudited() {
        secrets.render(owner.getId(), skillId);
        secrets.delete(owner.getId(), treeId, "KEY");
        assertThat(secrets.audit(owner.getId(), treeId)).extracting(Views.AuditView::action)
                .containsExactly("DELETE", "READ", "SET");
    }

    @Test
    void rotationReencryptsSecretsFromAPreviousKey() {
        String oldKey = "ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA=";
        SecretCipher old = new SecretCipher(oldKey);
        TreeSecret row = secretRows.findByTreeIdAndName(treeId, "KEY").orElseThrow();
        var sealed = old.encrypt("from-old-key", SecretCipher.aad(treeId, "KEY"));
        row.store(sealed.ciphertext(), sealed.nonce(), sealed.keyId());
        secretRows.flush();

        assertThat(rotation.rotate()).isEqualTo(1);
        assertThat(row.getKeyId()).isEqualTo(cipher.keyId());
        assertThat(secrets.render(owner.getId(), skillId).content()).isEqualTo("key=from-old-key");
    }

    @Test
    void exportThenImportRoundTripsWithoutSecretValues() {
        var folder = nodes.create(owner.getId(), "o", treeId, null, TreeNode.Kind.FOLDER, "empty", null);
        byte[] zip = transfer.export(owner.getId(), treeId);
        assertThat(new String(zip, StandardCharsets.ISO_8859_1)).doesNotContain("s3cret");

        Long copy = trees.create(owner.getId(), "Copy", null).id();
        var result = transfer.importZip(owner.getId(), "o", copy, zip, false);
        assertThat(result.created()).isEqualTo(1);
        assertThat(nodes.list(owner.getId(), copy)).extracting(Views.NodeView::path)
                .containsExactlyInAnyOrder("deploy", folder.path());
        assertThat(transfer.importZip(owner.getId(), "o", copy, zip, false).skipped()).isEqualTo(1);
    }

    @Test
    void importRejectsBadArchivesAndNames() throws Exception {
        assertThatThrownBy(() -> transfer.importZip(owner.getId(), "o", treeId, new byte[] {1, 2, 3}, false))
                .isInstanceOf(BadRequestException.class);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("../x/SKILL.md"));
            zip.write('a');
        }
        assertThatThrownBy(() -> transfer.importZip(owner.getId(), "o", treeId, out.toByteArray(), false))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void restoringARevisionAddsANewOneAndDiffShowsTheChange() {
        skills.save(owner.getId(), "o", skillId, "changed", 0);
        assertThat(skills.diff(owner.getId(), skillId, 0)).extracting(LineDiff.Line::op)
                .containsExactly(LineDiff.Op.REMOVE, LineDiff.Op.ADD);
        var restored = skills.restore(owner.getId(), "o", skillId, 0, 1);
        assertThat(restored.version()).isEqualTo(2);
        assertThat(restored.content()).isEqualTo("key=${{ secrets.KEY }}");
    }

    @Test
    void expiredTokensStopWorking() {
        var issued = tokens.issue(owner.getId(), "short", ApiToken.Scope.READ, 1);
        assertThat(tokens.authenticate(issued.plaintext())).isPresent();
        issued.token().restrict(ApiToken.Scope.READ, java.time.Instant.now().minusSeconds(1));
        tokenRows.flush();
        assertThat(tokens.authenticate(issued.plaintext())).isEmpty();
    }

    @Test
    void adminResetRevokesTokensAndDeleteRemovesTheUsersData() {
        var issued = tokens.issue(owner.getId(), "cli");
        users.resetPassword(friend.getId(), owner.getId(), "a-brand-new-password");
        assertThat(tokens.authenticate(issued.plaintext())).isEmpty();
        assertThat(owner.getAuthEpoch()).isEqualTo(1);
        assertThatThrownBy(() -> users.delete(owner.getId(), owner.getId())).isInstanceOf(BadRequestException.class);
        entities.flush();
        entities.clear();
        users.delete(friend.getId(), owner.getId());
        entities.flush();
        entities.clear();
        assertThatThrownBy(() -> trees.require(friend.getId(), treeId)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void singleSignOnNeverTakesOverAnAccountByName() {
        assertThat(users.forOidc("https://idp", "sub-1", owner.getUsername(), false)).isNull();
        AppUser created = users.forOidc("https://idp", "sub-1", owner.getUsername(), true);
        assertThat(created.getId()).isNotEqualTo(owner.getId());
        assertThat(created.getUsername()).isNotEqualTo(owner.getUsername());
        assertThat(users.forOidc("https://idp", "sub-1", "other", false).getId()).isEqualTo(created.getId());
        users.linkOidc(owner.getId(), "https://idp", "sub-2");
        assertThatThrownBy(() -> users.linkOidc(friend.getId(), "https://idp", "sub-2"))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void gitSyncImportsSkillsFromARepository(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("skills/ops/helm"));
        Files.writeString(dir.resolve("skills/ops/helm/SKILL.md"), "helm");
        Files.createSymbolicLink(dir.resolve("skills/ops/link"), Path.of("/etc"));
        try (Git repo = Git.init().setDirectory(new File(dir.toString())).call()) {
            repo.add().addFilepattern(".").call();
            repo.commit().setMessage("skills").setAuthor("t", "t@example.com").setSign(false).call();
        }
        var result = git.sync(owner.getId(), "o", treeId, dir.toUri().toString(), null, "skills", null);
        assertThat(result.created()).isEqualTo(1);
        assertThat(nodes.findByPath(treeId, "ops/helm")).isPresent();
    }

    @Test
    void gitSyncOnlyReachesAllowedHosts() {
        for (String url : new String[] {"http://github.com/a/b", "https://169.254.169.254/x",
                "https://github.com:8443/a", "https://user@github.com/a", "ssh://github.com/a", "/etc"}) {
            assertThatThrownBy(() -> git.checkUrl(url)).isInstanceOf(BadRequestException.class);
        }
        assertThat(git.checkUrl("https://github.com/a/b.git")).isEqualTo("https://github.com/a/b.git");
    }
}
