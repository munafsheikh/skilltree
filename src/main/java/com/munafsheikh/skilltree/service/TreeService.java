package com.munafsheikh.skilltree.service;

import com.munafsheikh.skilltree.domain.SkillTree;
import com.munafsheikh.skilltree.repo.AppUserRepository;
import com.munafsheikh.skilltree.repo.SkillTreeRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TreeService {

    private final SkillTreeRepository trees;
    private final AppUserRepository users;

    public TreeService(SkillTreeRepository trees, AppUserRepository users) {
        this.trees = trees;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<SkillTree> list(Long ownerId) {
        return trees.findByOwnerIdOrderByNameAsc(ownerId);
    }

    @Transactional(readOnly = true)
    public SkillTree require(Long ownerId, Long treeId) {
        return trees.findByIdAndOwnerId(treeId, ownerId).orElseThrow(() -> new NotFoundException("Tree"));
    }

    @Transactional(readOnly = true)
    public SkillTree requireBySlug(Long ownerId, String slug) {
        return trees.findByOwnerIdAndSlug(ownerId, slug).orElseThrow(() -> new NotFoundException("Tree"));
    }

    @Transactional
    public SkillTree create(Long ownerId, String name, String description) {
        String clean = Names.tree(name);
        var owner = users.findById(ownerId).orElseThrow(() -> new NotFoundException("User"));
        return trees.save(new SkillTree(owner, clean, uniqueSlug(ownerId, Names.slug(clean), null),
                trimDescription(description)));
    }

    @Transactional
    public SkillTree update(Long ownerId, Long treeId, String name, String description) {
        SkillTree tree = require(ownerId, treeId);
        if (name != null) {
            String clean = Names.tree(name);
            if (!clean.equals(tree.getName())) {
                tree.setName(clean);
                tree.setSlug(uniqueSlug(ownerId, Names.slug(clean), tree.getId()));
            }
        }
        if (description != null) {
            tree.setDescription(trimDescription(description));
        }
        return tree;
    }

    @Transactional
    public void delete(Long ownerId, Long treeId) {
        trees.delete(require(ownerId, treeId));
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
