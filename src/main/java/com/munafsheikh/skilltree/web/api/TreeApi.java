package com.munafsheikh.skilltree.web.api;

import com.munafsheikh.skilltree.domain.TreeNode;
import com.munafsheikh.skilltree.domain.TreeShare;
import com.munafsheikh.skilltree.security.SkilltreeUser;
import com.munafsheikh.skilltree.service.Access;
import com.munafsheikh.skilltree.service.BadRequestException;
import com.munafsheikh.skilltree.service.BuiltInSkillImporter;
import com.munafsheikh.skilltree.service.GitSyncService;
import com.munafsheikh.skilltree.service.LineDiff;
import com.munafsheikh.skilltree.service.Names;
import com.munafsheikh.skilltree.service.TransferService;
import com.munafsheikh.skilltree.service.Views.AuditView;
import com.munafsheikh.skilltree.service.Views.ImportResult;
import com.munafsheikh.skilltree.service.Views.ShareView;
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
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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

    private static final int MAX_UPLOAD = 10 * 1024 * 1024;

    private final TransferService transfer;
    private final BuiltInSkillImporter builtIns;
    private final GitSyncService git;

    public TreeApi(TreeService trees, NodeService nodes, SkillService skills, SecretService secrets,
                   TransferService transfer, BuiltInSkillImporter builtIns, GitSyncService git) {
        this.transfer = transfer;
        this.builtIns = builtIns;
        this.git = git;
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
        return trees.list(user.id());
    }

    @PostMapping("/trees")
    @ResponseStatus(HttpStatus.CREATED)
    TreeView createTree(@AuthenticationPrincipal SkilltreeUser user, @RequestBody TreeRequest req) {
        return trees.create(user.id(), req.name(), req.description());
    }

    @PatchMapping("/trees/{treeId}")
    TreeView updateTree(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId,
                        @RequestBody TreeRequest req) {
        return trees.update(user.id(), treeId, req.name(), req.description());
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

    public record RestoreRequest(@NotNull Long version) {
    }

    @PostMapping("/skills/{skillId}/revisions/{revision}/restore")
    SkillView restore(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long skillId,
                      @PathVariable int revision, @Valid @RequestBody RestoreRequest req) {
        return skills.restore(user.id(), user.getUsername(), skillId, revision, req.version());
    }

    @GetMapping("/skills/{skillId}/revisions/{revision}/diff")
    List<LineDiff.Line> diff(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long skillId,
                             @PathVariable int revision) {
        return skills.diff(user.id(), skillId, revision);
    }

    // ---- sharing

    public record ShareRequest(TreeShare.Role role) {
    }

    @GetMapping("/trees/{treeId}/shares")
    List<ShareView> shares(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId) {
        return trees.shares(user.id(), treeId);
    }

    @PutMapping("/trees/{treeId}/shares/{username}")
    ShareView share(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId,
                    @PathVariable String username, @RequestBody ShareRequest req) {
        return trees.share(user.id(), treeId, username, req.role());
    }

    @DeleteMapping("/trees/{treeId}/shares/{username}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unshare(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId,
                 @PathVariable String username) {
        trees.unshare(user.id(), treeId, username);
    }

    // ---- import, export and sync

    @GetMapping(path = "/trees/{treeId}/export", produces = "application/zip")
    ResponseEntity<byte[]> export(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId) {
        String file = Names.slug(trees.require(user.id(), treeId).getName()) + ".zip";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file + "\"")
                .body(transfer.export(user.id(), treeId));
    }

    @PostMapping(path = "/trees/{treeId}/import", consumes = "application/zip")
    ImportResult importZip(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId,
                           @RequestParam(defaultValue = "false") boolean overwrite, InputStream body)
            throws IOException {
        trees.require(user.id(), treeId, Access.WRITE);
        byte[] archive = body.readNBytes(MAX_UPLOAD + 1);
        if (archive.length > MAX_UPLOAD) {
            throw new BadRequestException("Uploads are limited to 10 MB");
        }
        return transfer.importZip(user.id(), user.getUsername(), treeId, archive, overwrite);
    }

    @PostMapping("/trees/{treeId}/import-built-ins")
    ImportResult importBuiltIns(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId)
            throws IOException {
        trees.require(user.id(), treeId, Access.WRITE);
        return builtIns.importInto(user.id(), user.getUsername(), treeId);
    }

    public record GitRequest(String url, String branch, String path, String tokenSecret) {
    }

    @PostMapping("/trees/{treeId}/git-sync")
    ImportResult gitSync(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId,
                         @RequestBody GitRequest req) {
        return git.sync(user.id(), user.getUsername(), treeId, req.url(), req.branch(), req.path(), req.tokenSecret());
    }

    @GetMapping("/trees/{treeId}/audit")
    List<AuditView> audit(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId) {
        return secrets.audit(user.id(), treeId);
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
