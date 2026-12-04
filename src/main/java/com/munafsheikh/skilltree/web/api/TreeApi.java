package com.munafsheikh.skilltree.web.api;

import com.munafsheikh.skilltree.domain.TreeNode;
import com.munafsheikh.skilltree.security.SkilltreeUser;
import com.munafsheikh.skilltree.service.NodeService;
import com.munafsheikh.skilltree.service.SecretService;
import com.munafsheikh.skilltree.service.SkillService;
import com.munafsheikh.skilltree.service.TreeService;
import com.munafsheikh.skilltree.service.Views.NodeView;
import com.munafsheikh.skilltree.service.Views.RenderedSkill;
import com.munafsheikh.skilltree.service.Views.RevisionView;
import com.munafsheikh.skilltree.service.Views.SecretView;
import com.munafsheikh.skilltree.service.Views.SkillView;
import com.munafsheikh.skilltree.service.Views.TreeView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** JSON API for trees, nodes, skills and secrets. Every call is scoped to the authenticated owner. */
@RestController
@RequestMapping(path = "/api", produces = MediaType.APPLICATION_JSON_VALUE)
public class TreeApi {

    private final TreeService trees;
    private final NodeService nodes;
    private final SkillService skills;
    private final SecretService secrets;

    public TreeApi(TreeService trees, NodeService nodes, SkillService skills, SecretService secrets) {
        this.trees = trees;
        this.nodes = nodes;
        this.skills = skills;
        this.secrets = secrets;
    }

    public record TreeRequest(String name, String description) {
    }

    public record NodeRequest(Long parentId, @NotNull TreeNode.Kind kind, String name, String content) {
    }

    public record RenameRequest(String name) {
    }

    public record MoveRequest(Long parentId, Integer position) {
    }

    public record SaveRequest(String content, @NotNull Long version) {
    }

    public record SecretRequest(String value) {
    }

    // ---- trees

    @GetMapping("/trees")
    List<TreeView> trees(@AuthenticationPrincipal SkilltreeUser user) {
        return trees.list(user.id()).stream().map(TreeView::of).toList();
    }

    @PostMapping("/trees")
    @ResponseStatus(HttpStatus.CREATED)
    TreeView createTree(@AuthenticationPrincipal SkilltreeUser user, @RequestBody TreeRequest req) {
        return TreeView.of(trees.create(user.id(), req.name(), req.description()));
    }

    @PatchMapping("/trees/{treeId}")
    TreeView updateTree(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId,
                        @RequestBody TreeRequest req) {
        return TreeView.of(trees.update(user.id(), treeId, req.name(), req.description()));
    }

    @DeleteMapping("/trees/{treeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteTree(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId) {
        trees.delete(user.id(), treeId);
    }

    // ---- nodes

    @GetMapping("/trees/{treeId}/nodes")
    List<NodeView> nodes(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId) {
        return nodes.list(user.id(), treeId);
    }

    @PostMapping("/trees/{treeId}/nodes")
    @ResponseStatus(HttpStatus.CREATED)
    NodeView createNode(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId,
                        @Valid @RequestBody NodeRequest req) {
        return nodes.create(user.id(), user.getUsername(), treeId, req.parentId(), req.kind(), req.name(),
                req.content());
    }

    @PatchMapping("/nodes/{nodeId}")
    NodeView rename(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long nodeId,
                    @RequestBody RenameRequest req) {
        return nodes.rename(user.id(), nodeId, req.name());
    }

    @PostMapping("/nodes/{nodeId}/move")
    NodeView move(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long nodeId,
                  @RequestBody MoveRequest req) {
        return nodes.move(user.id(), nodeId, req.parentId(), req.position());
    }

    @DeleteMapping("/nodes/{nodeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteNode(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long nodeId) {
        nodes.delete(user.id(), nodeId);
    }

    // ---- skills

    @GetMapping("/skills/{skillId}")
    SkillView skill(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long skillId) {
        return skills.get(user.id(), skillId);
    }

    @PutMapping("/skills/{skillId}")
    SkillView save(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long skillId,
                   @Valid @RequestBody SaveRequest req) {
        return skills.save(user.id(), user.getUsername(), skillId, req.content(), req.version());
    }

    @GetMapping("/skills/{skillId}/revisions")
    List<RevisionView> revisions(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long skillId) {
        return skills.revisions(user.id(), skillId);
    }

    @GetMapping("/skills/{skillId}/revisions/{revision}")
    Map<String, Object> revision(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long skillId,
                                 @PathVariable int revision) {
        return Map.of("revision", revision, "content", skills.revisionContent(user.id(), skillId, revision));
    }

    /** Skill content with secrets substituted. For API/MCP consumers; the web editor never calls this. */
    @GetMapping("/skills/{skillId}/rendered")
    RenderedSkill rendered(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long skillId) {
        return secrets.render(user.id(), skillId);
    }

    @GetMapping("/search")
    List<SkillView> search(@AuthenticationPrincipal SkilltreeUser user, @RequestParam String q,
                           @RequestParam(required = false) Long treeId,
                           @RequestParam(defaultValue = "20") int limit) {
        return skills.search(user.id(), treeId, q, limit);
    }

    // ---- secrets (values are write-only)

    @GetMapping("/trees/{treeId}/secrets")
    List<SecretView> secrets(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId) {
        return secrets.list(user.id(), treeId);
    }

    @PutMapping("/trees/{treeId}/secrets/{name}")
    SecretView putSecret(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId,
                         @PathVariable String name, @RequestBody SecretRequest req) {
        return secrets.put(user.id(), treeId, name, req.value());
    }

    @DeleteMapping("/trees/{treeId}/secrets/{name}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteSecret(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId,
                      @PathVariable String name) {
        secrets.delete(user.id(), treeId, name);
    }
}
