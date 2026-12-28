package com.munafsheikh.skilltree.service;

import com.munafsheikh.skilltree.config.SkilltreeProperties;
import com.munafsheikh.skilltree.domain.SkillRevision;
import com.munafsheikh.skilltree.domain.TreeNode;
import com.munafsheikh.skilltree.repo.SkillRevisionRepository;
import com.munafsheikh.skilltree.repo.TreeNodeRepository;
import com.munafsheikh.skilltree.service.Views.RevisionView;
import com.munafsheikh.skilltree.service.Views.SkillView;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Skill file content: optimistic saves, revision history and search. */
@Service
public class SkillService {

    private final TreeNodeRepository nodes;
    private final SkillRevisionRepository revisions;
    private final NodeService nodeService;
    private final int revisionsKept;

    public SkillService(TreeNodeRepository nodes, SkillRevisionRepository revisions, NodeService nodeService,
                        SkilltreeProperties props) {
        this.nodes = nodes;
        this.revisions = revisions;
        this.nodeService = nodeService;
        this.revisionsKept = props.revisionsKept();
    }

    @Transactional(readOnly = true)
    public SkillView get(Long ownerId, Long skillId) {
        return view(requireSkill(ownerId, skillId));
    }

    /**
     * Saves content if {@code expectedVersion} is still current. A stale version raises {@link ConflictException} so
     * the editor can tell the user instead of silently overwriting another tab's work.
     */
    @Transactional
    public SkillView save(Long ownerId, String username, Long skillId, String content, long expectedVersion) {
        TreeNode skill = requireSkill(ownerId, skillId);
        nodeService.require(ownerId, skillId, Access.WRITE);
        String body = content == null ? "" : content;
        NodeService.checkSize(body);
        if (skill.getVersion() == expectedVersion && body.equals(skill.getContent())) {
            return view(skill);
        }
        if (nodes.saveContent(skillId, expectedVersion, body) == 0) {
            throw new ConflictException("This skill was changed elsewhere (now at version "
                    + skill.getVersion() + "). Reload to see the latest, or copy your text first.");
        }
        TreeNode saved = requireSkill(ownerId, skillId);
        int revision = Math.toIntExact(saved.getVersion());
        revisions.save(new SkillRevision(skillId, revision, body, username));
        if (revision > revisionsKept) {
            revisions.deleteUpTo(skillId, revision - revisionsKept);
        }
        return view(saved);
    }

    @Transactional(readOnly = true)
    public List<RevisionView> revisions(Long ownerId, Long skillId) {
        requireSkill(ownerId, skillId);
        return revisions.findTop50ByNodeIdOrderByRevisionDesc(skillId).stream().map(RevisionView::of).toList();
    }

    @Transactional(readOnly = true)
    public String revisionContent(Long ownerId, Long skillId, int revision) {
        requireSkill(ownerId, skillId);
        return revisions.findByNodeIdAndRevision(skillId, revision)
                .map(SkillRevision::getContent)
                .orElseThrow(() -> new NotFoundException("Revision"));
    }

    /** Saves an old revision's content as a new one, so nothing is lost. */
    @Transactional
    public SkillView restore(Long userId, String username, Long skillId, int revision, long expectedVersion) {
        return save(userId, username, skillId, revisionContent(userId, skillId, revision), expectedVersion);
    }

    /** Line diff from {@code revision} to the current content. */
    @Transactional(readOnly = true)
    public List<LineDiff.Line> diff(Long userId, Long skillId, int revision) {
        return LineDiff.diff(revisionContent(userId, skillId, revision), requireSkill(userId, skillId).getContent());
    }

    @Transactional(readOnly = true)
    public List<SkillView> search(Long ownerId, Long treeId, String query, int limit) {
        String q = query == null ? "" : query.strip();
        if (q.isEmpty()) {
            return List.of();
        }
        if (q.length() > 200) {
            q = q.substring(0, 200);
        }
        String like = q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return nodes.search(ownerId, treeId, q, like, Math.clamp(limit, 1, 100)).stream()
                .map(id -> view(requireSkill(ownerId, id)))
                .toList();
    }

    TreeNode requireSkill(Long ownerId, Long skillId) {
        TreeNode node = nodeService.require(ownerId, skillId);
        if (!node.isSkill()) {
            throw new NotFoundException("Skill");
        }
        return node;
    }

    SkillView view(TreeNode n) {
        return new SkillView(n.getId(), n.getTree().getId(), n.getName(), nodeService.pathOf(n), n.getContent(),
                n.getVersion(), n.getUpdatedAt(), Frontmatter.parse(n.getContent()),
                SecretPlaceholders.referenced(n.getContent()));
    }
}
