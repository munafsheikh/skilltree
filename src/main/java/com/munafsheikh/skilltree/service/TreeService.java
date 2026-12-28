package com.munafsheikh.skilltree.service;

import com.munafsheikh.skilltree.domain.AppUser;
import com.munafsheikh.skilltree.domain.SkillTree;
import com.munafsheikh.skilltree.domain.TreeShare;
import com.munafsheikh.skilltree.repo.AppUserRepository;
import com.munafsheikh.skilltree.repo.SkillTreeRepository;
import com.munafsheikh.skilltree.repo.TreeShareRepository;
import com.munafsheikh.skilltree.service.Views.ShareView;
import com.munafsheikh.skilltree.service.Views.TreeView;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Trees and who may use them. A tree the caller cannot see is "not found"; one they can see but may not change is
 * "forbidden". Shared trees are addressed as {@code owner~slug}, which neither part can contain.
 */
@Service
public class TreeService {

    private final SkillTreeRepository trees;
    private final AppUserRepository users;
    private final TreeShareRepository shares;

    public TreeService(SkillTreeRepository trees, AppUserRepository users, TreeShareRepository shares) {
        this.trees = trees;
        this.users = users;
        this.shares = shares;
    }

    /** Own trees first, then trees shared with the user. */
    @Transactional(readOnly = true)
    public List<TreeView> list(Long userId) {
        List<TreeView> out = new ArrayList<>(trees.findByOwnerIdOrderByNameAsc(userId).stream()
                .map(t -> view(userId, t)).toList());
        out.addAll(shares.findByUserId(userId).stream()
                .map(s -> view(userId, trees.findById(s.getTreeId()).orElseThrow()))
                .sorted(Comparator.comparing(TreeView::handle))
                .toList());
        return out;
    }

    @Transactional(readOnly = true)
    public SkillTree require(Long userId, Long treeId) {
        return require(userId, treeId, Access.READ);
    }

    @Transactional(readOnly = true)
    public SkillTree require(Long userId, Long treeId, Access needed) {
        SkillTree tree = trees.findById(treeId).orElseThrow(() -> new NotFoundException("Tree"));
        check(access(userId, tree), needed);
        return tree;
    }

    @Transactional(readOnly = true)
    public SkillTree requireByHandle(Long userId, String handle) {
        int split = handle.indexOf('~');
        if (split < 0) {
            return trees.findByOwnerIdAndSlug(userId, handle).orElseThrow(() -> new NotFoundException("Tree"));
        }
        AppUser owner = users.findByUsernameIgnoreCase(handle.substring(0, split))
                .orElseThrow(() -> new NotFoundException("Tree"));
        SkillTree tree = trees.findByOwnerIdAndSlug(owner.getId(), handle.substring(split + 1))
                .orElseThrow(() -> new NotFoundException("Tree"));
        check(access(userId, tree), Access.READ);
        return tree;
    }

    @Transactional(readOnly = true)
    public Access access(Long userId, Long treeId) {
        return access(userId, require(userId, treeId));
    }

    @Transactional(readOnly = true)
    public TreeView view(Long userId, Long treeId) {
        return view(userId, require(userId, treeId));
    }

    @Transactional
    public TreeView create(Long ownerId, String name, String description) {
        String clean = Names.tree(name);
        var owner = users.findById(ownerId).orElseThrow(() -> new NotFoundException("User"));
        return view(ownerId, trees.save(new SkillTree(owner, clean, uniqueSlug(ownerId, Names.slug(clean), null),
                trimDescription(description))));
    }

    @Transactional
    public TreeView update(Long userId, Long treeId, String name, String description) {
        SkillTree tree = require(userId, treeId, Access.OWNER);
        if (name != null) {
            String clean = Names.tree(name);
            if (!clean.equals(tree.getName())) {
                tree.setName(clean);
                tree.setSlug(uniqueSlug(userId, Names.slug(clean), tree.getId()));
            }
        }
        if (description != null) {
            tree.setDescription(trimDescription(description));
        }
        return view(userId, tree);
    }

    @Transactional
    public void delete(Long userId, Long treeId) {
        trees.delete(require(userId, treeId, Access.OWNER));
    }

    @Transactional(readOnly = true)
    public List<ShareView> shares(Long userId, Long treeId) {
        require(userId, treeId, Access.OWNER);
        return shares.findByTreeId(treeId).stream()
                .map(s -> new ShareView(users.findById(s.getUserId()).orElseThrow().getUsername(), s.getRole().name()))
                .sorted(Comparator.comparing(ShareView::username))
                .toList();
    }

    @Transactional
    public ShareView share(Long userId, Long treeId, String username, TreeShare.Role role) {
        require(userId, treeId, Access.OWNER);
        AppUser target = users.findByUsernameIgnoreCase(username).orElseThrow(() -> new NotFoundException("User"));
        if (target.getId().equals(userId)) {
            throw new BadRequestException("You already own this tree");
        }
        if (role == null) {
            throw new BadRequestException("role must be READ or WRITE");
        }
        TreeShare share = shares.findByTreeIdAndUserId(treeId, target.getId())
                .orElseGet(() -> new TreeShare(treeId, target.getId()));
        share.setRole(role);
        shares.save(share);
        return new ShareView(target.getUsername(), role.name());
    }

    @Transactional
    public void unshare(Long userId, Long treeId, String username) {
        require(userId, treeId, Access.OWNER);
        AppUser target = users.findByUsernameIgnoreCase(username).orElseThrow(() -> new NotFoundException("User"));
        shares.delete(shares.findByTreeIdAndUserId(treeId, target.getId())
                .orElseThrow(() -> new NotFoundException("Share")));
    }

    private Access access(Long userId, SkillTree tree) {
        if (tree.getOwner().getId().equals(userId)) {
            return Access.OWNER;
        }
        return shares.findByTreeIdAndUserId(tree.getId(), userId)
                .map(s -> Access.valueOf(s.getRole().name()))
                .orElseThrow(() -> new NotFoundException("Tree"));
    }

    private static void check(Access have, Access needed) {
        if (have.compareTo(needed) < 0) {
            throw new ForbiddenException(needed == Access.OWNER
                    ? "Only the owner of this tree can do that"
                    : "You have read-only access to this tree");
        }
    }

    private TreeView view(Long userId, SkillTree t) {
        Access access = access(userId, t);
        String handle = access == Access.OWNER ? t.getSlug() : t.getOwner().getUsername() + "~" + t.getSlug();
        return new TreeView(t.getId(), t.getName(), handle, t.getDescription(), t.getUpdatedAt(), access,
                t.getOwner().getUsername());
    }

    private String uniqueSlug(Long ownerId, String base, Long selfId) {
        String slug = base;
        for (int i = 2; ; i++) {
            var existing = trees.findByOwnerIdAndSlug(ownerId, slug);
            if (existing.isEmpty() || existing.get().getId().equals(selfId)) {
                return slug;
            }
            slug = base + "-" + i;
        }
    }

    private static String trimDescription(String description) {
        if (description == null || description.isBlank()) {
            return null;
        }
        String d = description.strip();
        if (d.length() > 500) {
            throw new BadRequestException("Description must be at most 500 characters");
        }
        return d;
    }
}
