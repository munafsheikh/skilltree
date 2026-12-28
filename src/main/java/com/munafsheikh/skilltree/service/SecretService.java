package com.munafsheikh.skilltree.service;

import com.munafsheikh.skilltree.crypto.SecretCipher;
import com.munafsheikh.skilltree.domain.AppUser;
import com.munafsheikh.skilltree.domain.SecretAudit;
import com.munafsheikh.skilltree.domain.TreeNode;
import com.munafsheikh.skilltree.domain.TreeSecret;
import com.munafsheikh.skilltree.repo.AppUserRepository;
import com.munafsheikh.skilltree.repo.SecretAuditRepository;
import com.munafsheikh.skilltree.repo.TreeNodeRepository;
import com.munafsheikh.skilltree.repo.TreeSecretRepository;
import com.munafsheikh.skilltree.service.Views.AuditView;
import com.munafsheikh.skilltree.service.Views.RenderedSkill;
import com.munafsheikh.skilltree.service.Views.SecretView;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Per-tree secrets. Values are write-only through the API: they are encrypted on the way in and only decrypted to
 * render a skill for its owner. Listing returns names and which skills reference them.
 */
@Service
public class SecretService {

    private static final Logger log = LoggerFactory.getLogger(SecretService.class);
    static final int MAX_VALUE = 16 * 1024;

    private final TreeSecretRepository secrets;
    private final TreeNodeRepository nodes;
    private final TreeService trees;
    private final SkillService skills;
    private final SecretCipher cipher;
    private final SecretAuditRepository audit;
    private final AppUserRepository users;

    public SecretService(TreeSecretRepository secrets, TreeNodeRepository nodes, TreeService trees,
                         SkillService skills, SecretCipher cipher, SecretAuditRepository audit,
                         AppUserRepository users) {
        this.audit = audit;
        this.users = users;
        this.secrets = secrets;
        this.nodes = nodes;
        this.trees = trees;
        this.skills = skills;
        this.cipher = cipher;
    }

    @Transactional(readOnly = true)
    public List<SecretView> list(Long ownerId, Long treeId) {
        trees.require(ownerId, treeId, Access.OWNER);
        List<TreeNode> skillNodes = nodes.findByTree(treeId).stream().filter(TreeNode::isSkill).toList();
        return secrets.findByTreeIdOrderByNameAsc(treeId).stream()
                .map(s -> SecretView.of(s, skillNodes.stream()
                        .filter(n -> SecretPlaceholders.referenced(n.getContent()).contains(s.getName()))
                        .map(TreeNode::getName)
                        .toList()))
                .toList();
    }

    /** Creates or replaces a secret. */
    @Transactional
    public SecretView put(Long ownerId, Long treeId, String name, String value) {
        trees.require(ownerId, treeId, Access.OWNER);
        String clean = Names.secret(name);
        if (value == null || value.isEmpty()) {
            throw new BadRequestException("Secret value cannot be empty");
        }
        if (value.length() > MAX_VALUE) {
            throw new BadRequestException("Secret values are limited to 16 KB");
        }
        TreeSecret secret = secrets.findByTreeIdAndName(treeId, clean).orElseGet(() -> new TreeSecret(treeId, clean));
        SecretCipher.Sealed sealed = cipher.encrypt(value, SecretCipher.aad(treeId, clean));
        secret.store(sealed.ciphertext(), sealed.nonce(), sealed.keyId());
        secret = secrets.save(secret);
        record(ownerId, treeId, SecretAudit.Action.SET, clean);
        log.info("Secret {} stored for tree {}", clean, treeId);
        return SecretView.of(secret, List.of());
    }

    @Transactional
    public void delete(Long ownerId, Long treeId, String name) {
        trees.require(ownerId, treeId, Access.OWNER);
        secrets.delete(secrets.findByTreeIdAndName(treeId, name).orElseThrow(() -> new NotFoundException("Secret")));
        record(ownerId, treeId, SecretAudit.Action.DELETE, name);
        log.info("Secret {} deleted from tree {}", name, treeId);
    }

    /**
     * Skill content with {@code ${{ secrets.NAME }}} references replaced by decrypted values. Only the tree's owner
     * gets values: anyone the tree is shared with receives the placeholders unchanged.
     */
    @Transactional
    public RenderedSkill render(Long userId, Long skillId) {
        TreeNode skill = skills.requireSkill(userId, skillId);
        Long treeId = skill.getTree().getId();
        boolean owner = trees.access(userId, treeId) == Access.OWNER;
        Map<String, String> values = new HashMap<>();
        if (owner) {
            for (String name : SecretPlaceholders.referenced(skill.getContent())) {
                secrets.findByTreeIdAndName(treeId, name).ifPresent(s -> {
                    values.put(name, decrypt(s));
                    record(userId, treeId, SecretAudit.Action.READ, name);
                });
            }
        }
        SecretPlaceholders.Rendered rendered = SecretPlaceholders.render(skill.getContent(), values);
        return new RenderedSkill(skill.getId(), skills.view(skill).path(), rendered.content(), rendered.missing(),
                !owner && !rendered.missing().isEmpty());
    }

    /** Plaintext of one secret for server-side use (never returned to a client). */
    @Transactional
    public String reveal(Long userId, Long treeId, String name) {
        trees.require(userId, treeId, Access.OWNER);
        TreeSecret secret = secrets.findByTreeIdAndName(treeId, name)
                .orElseThrow(() -> new NotFoundException("Secret"));
        record(userId, treeId, SecretAudit.Action.READ, name);
        return decrypt(secret);
    }

    @Transactional(readOnly = true)
    public List<AuditView> audit(Long userId, Long treeId) {
        trees.require(userId, treeId, Access.OWNER);
        return audit.findTop200ByTreeIdOrderByIdDesc(treeId).stream().map(AuditView::of).toList();
    }

    private String decrypt(TreeSecret s) {
        return cipher.decrypt(s.getCiphertext(), s.getNonce(), SecretCipher.aad(s.getTreeId(), s.getName()),
                s.getKeyId());
    }

    private void record(Long userId, Long treeId, SecretAudit.Action action, String name) {
        String username = users.findById(userId).map(AppUser::getUsername).orElse("#" + userId);
        audit.save(new SecretAudit(treeId, username, action, name, via()));
    }

    private static String via() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes web)) {
            return "SERVER";
        }
        var request = web.getRequest();
        if (request.getRequestURI().endsWith("/mcp")) {
            return "MCP";
        }
        return request.getHeader("Authorization") != null ? "API" : "WEB";
    }
}
