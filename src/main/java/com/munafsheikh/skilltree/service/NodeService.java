package com.munafsheikh.skilltree.service;

import com.munafsheikh.skilltree.domain.SkillRevision;
import com.munafsheikh.skilltree.domain.SkillTree;
import com.munafsheikh.skilltree.domain.TreeNode;
import com.munafsheikh.skilltree.repo.SkillRevisionRepository;
import com.munafsheikh.skilltree.repo.TreeNodeRepository;
import com.munafsheikh.skilltree.service.Views.NodeView;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Structure of a tree: create, rename, move (with reordering) and delete folders and skills. */
@Service
public class NodeService {

    static final int MAX_CONTENT = 512 * 1024;

    private final TreeNodeRepository nodes;
    private final SkillRevisionRepository revisions;
    private final TreeService trees;

    public NodeService(TreeNodeRepository nodes, SkillRevisionRepository revisions, TreeService trees) {
        this.nodes = nodes;
        this.revisions = revisions;
        this.trees = trees;
    }

    @Transactional(readOnly = true)
    public List<NodeView> list(Long ownerId, Long treeId) {
        trees.require(ownerId, treeId);
        List<TreeNode> all = nodes.findByTree(treeId);
        Map<Long, TreeNode> byId = all.stream().collect(Collectors.toMap(TreeNode::getId, Function.identity()));
        return all.stream().map(n -> Views.node(n, path(n, byId))).toList();
    }

    @Transactional(readOnly = true)
    public TreeNode require(Long ownerId, Long nodeId) {
        return require(ownerId, nodeId, Access.READ);
    }

    @Transactional(readOnly = true)
    public TreeNode require(Long userId, Long nodeId, Access needed) {
        TreeNode node = nodes.findWithTree(nodeId).orElseThrow(() -> new NotFoundException("Node"));
        try {
            trees.require(userId, node.getTree().getId(), needed);
        } catch (NotFoundException e) {
            throw new NotFoundException("Node");
        }
        return node;
    }

    @Transactional
    public NodeView create(Long ownerId, String username, Long treeId, Long parentId, TreeNode.Kind kind,
                           String name, String content) {
        SkillTree tree = trees.require(ownerId, treeId, Access.WRITE);
        String clean = Names.node(name);
        if (kind == null) {
            throw new BadRequestException("kind must be FOLDER or SKILL");
        }
        requireFolderParent(treeId, parentId);
        List<TreeNode> siblings = nodes.findSiblings(treeId, parentId);
        ensureUniqueName(siblings, clean, null);
        String body = kind == TreeNode.Kind.SKILL ? (content == null ? starter(clean) : content) : null;
        checkSize(body);
        int position = siblings.stream().mapToInt(TreeNode::getPosition).max().orElse(-1) + 1;
        TreeNode node = nodes.save(new TreeNode(tree, parentId, kind, clean, position, body));
        if (node.isSkill()) {
            revisions.save(new SkillRevision(node.getId(), 0, node.getContent(), username));
        }
        return Views.node(node, pathOf(node));
    }

    @Transactional
    public NodeView rename(Long ownerId, Long nodeId, String name) {
        TreeNode node = require(ownerId, nodeId, Access.WRITE);
        String clean = Names.node(name);
        ensureUniqueName(nodes.findSiblings(node.getTree().getId(), node.getParentId()), clean, node.getId());
        node.setName(clean);
        return Views.node(node, pathOf(node));
    }

    /**
     * Moves a node under {@code newParentId} (null = root) at {@code position} among its new siblings, then renumbers
     * both sibling lists so positions stay dense.
     */
    @Transactional
    public NodeView move(Long ownerId, Long nodeId, Long newParentId, Integer position) {
        TreeNode node = require(ownerId, nodeId, Access.WRITE);
        Long treeId = node.getTree().getId();
        requireFolderParent(treeId, newParentId);
        Map<Long, TreeNode> byId = nodes.findByTree(treeId).stream()
                .collect(Collectors.toMap(TreeNode::getId, Function.identity()));
        for (Long cursor = newParentId; cursor != null; cursor = byId.get(cursor).getParentId()) {
            if (cursor.equals(nodeId)) {
                throw new BadRequestException("A folder cannot be moved into itself or one of its subfolders");
            }
        }
        Long oldParentId = node.getParentId();
        List<TreeNode> target = new ArrayList<>(nodes.findSiblings(treeId, newParentId));
        target.removeIf(n -> n.getId().equals(nodeId));
        if (!Objects.equals(oldParentId, newParentId)) {
            ensureUniqueName(target, node.getName(), node.getId());
        }
        int index = position == null ? target.size() : Math.clamp(position, 0, target.size());
        target.add(index, node);
        node.setParentId(newParentId);
        renumber(target);
        if (!Objects.equals(oldParentId, newParentId)) {
            List<TreeNode> old = new ArrayList<>(nodes.findSiblings(treeId, oldParentId));
            old.removeIf(n -> n.getId().equals(nodeId));
            renumber(old);
        }
        return Views.node(node, path(node, byId));
    }

    @Transactional
    public void delete(Long ownerId, Long nodeId) {
        TreeNode node = require(ownerId, nodeId, Access.WRITE);
        Long treeId = node.getTree().getId();
        Long parentId = node.getParentId();
        nodes.delete(node);
        nodes.flush();
        renumber(new ArrayList<>(nodes.findSiblings(treeId, parentId)));
    }

    /** Slash-separated path from the tree root, e.g. {@code devops/docker}. */
    @Transactional(readOnly = true)
    public String pathOf(TreeNode node) {
        Map<Long, TreeNode> byId = nodes.findByTree(node.getTree().getId()).stream()
                .collect(Collectors.toMap(TreeNode::getId, Function.identity()));
        byId.put(node.getId(), node);
        return path(node, byId);
    }

    @Transactional(readOnly = true)
    public Optional<TreeNode> findByPath(Long treeId, String path) {
        Map<Long, TreeNode> byId = new HashMap<>();
        nodes.findByTree(treeId).forEach(n -> byId.put(n.getId(), n));
        String wanted = path.strip().replaceAll("^/+|/+$", "");
        return byId.values().stream().filter(n -> path(n, byId).equalsIgnoreCase(wanted)).findFirst();
    }

    static String path(TreeNode node, Map<Long, TreeNode> byId) {
        Deque<String> parts = new ArrayDeque<>();
        for (TreeNode cursor = node; cursor != null;
             cursor = cursor.getParentId() == null ? null : byId.get(cursor.getParentId())) {
            parts.addFirst(cursor.getName());
        }
        return String.join("/", parts);
    }

    static void checkSize(String content) {
        if (content != null && content.length() > MAX_CONTENT) {
            throw new BadRequestException("Skill files are limited to " + (MAX_CONTENT / 1024) + " KB");
        }
    }

    private void requireFolderParent(Long treeId, Long parentId) {
        if (parentId == null) {
            return;
        }
        TreeNode parent = nodes.findById(parentId)
                .filter(p -> p.getTree().getId().equals(treeId))
                .orElseThrow(() -> new NotFoundException("Parent folder"));
        if (parent.isSkill()) {
            throw new BadRequestException("Skills cannot contain other nodes; choose a folder");
        }
    }

    private static void ensureUniqueName(List<TreeNode> siblings, String name, Long selfId) {
        String key = name.toLowerCase(Locale.ROOT);
        boolean clash = siblings.stream()
                .anyMatch(s -> !s.getId().equals(selfId) && s.getName().toLowerCase(Locale.ROOT).equals(key));
        if (clash) {
            throw new ConflictException("Something named '" + name + "' already exists here");
        }
    }

    private static void renumber(List<TreeNode> ordered) {
        for (int i = 0; i < ordered.size(); i++) {
            ordered.get(i).setPosition(i);
        }
    }

    private static String starter(String name) {
        return """
                ---
                name: %s
                description: What this skill does and when to use it.
                version: 1.0.0
                tags: []
                ---

                # %s

                ## Overview

                ## Instructions
                """.formatted(name, name);
    }
}
