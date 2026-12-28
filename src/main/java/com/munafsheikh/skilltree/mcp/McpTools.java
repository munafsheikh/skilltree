package com.munafsheikh.skilltree.mcp;

import com.munafsheikh.skilltree.domain.SkillTree;
import com.munafsheikh.skilltree.domain.TreeNode;
import com.munafsheikh.skilltree.security.SkilltreeUser;
import com.munafsheikh.skilltree.service.BadRequestException;
import com.munafsheikh.skilltree.service.ConflictException;
import com.munafsheikh.skilltree.service.ForbiddenException;
import com.munafsheikh.skilltree.service.TransferService;
import com.munafsheikh.skilltree.service.NodeService;
import com.munafsheikh.skilltree.service.NotFoundException;
import com.munafsheikh.skilltree.service.SecretService;
import com.munafsheikh.skilltree.service.SkillService;
import com.munafsheikh.skilltree.service.TreeService;
import com.munafsheikh.skilltree.service.Views.NodeView;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/** The MCP tools and resources, each scoped to the calling user's trees. */
@Component
public class McpTools {

    static final String SCHEME = "skilltree://";

    static final List<Map<String, Object>> DEFINITIONS = List.of(
            tool("list_trees", "List your skill trees (slug, name, description).", Map.of(), List.of()),
            tool("list_skills", "List every skill in a tree with its path and description.",
                    Map.of("tree", prop("string", "Tree slug from list_trees")), List.of("tree")),
            tool("search_skills", "Full-text search across skill names and content.",
                    Map.of("query", prop("string", "Words to search for"),
                            "tree", prop("string", "Optional tree slug to limit the search")),
                    List.of("query")),
            tool("get_skill", "Read a skill file. Secrets referenced as ${{ secrets.NAME }} are filled in.",
                    Map.of("tree", prop("string", "Tree slug"),
                            "path", prop("string", "Skill path from list_skills, e.g. devops/docker")),
                    List.of("tree", "path")));

    static final List<Map<String, Object>> WRITE_DEFINITIONS = List.of(
            tool("create_skill", "Create a skill; missing folders in the path are created.",
                    Map.of("tree", prop("string", "Tree slug"),
                            "path", prop("string", "New skill path, e.g. devops/helm"),
                            "content", prop("string", "Full SKILL.md text")),
                    List.of("tree", "path", "content")),
            tool("update_skill", "Replace a skill's SKILL.md. Send secret references, never secret values.",
                    Map.of("tree", prop("string", "Tree slug"),
                            "path", prop("string", "Skill path from list_skills"),
                            "content", prop("string", "Full SKILL.md text"),
                            "version", prop("integer", "Optional version you read; a stale one is rejected")),
                    List.of("tree", "path", "content")));

    static List<Map<String, Object>> definitions(SkilltreeUser user) {
        if (!user.mayWriteViaMcp()) {
            return DEFINITIONS;
        }
        return Stream.concat(DEFINITIONS.stream(), WRITE_DEFINITIONS.stream()).toList();
    }

    private final TreeService trees;
    private final TransferService transfer;
    private final NodeService nodes;
    private final SkillService skills;
    private final SecretService secrets;

    public McpTools(TreeService trees, NodeService nodes, SkillService skills, SecretService secrets,
                    TransferService transfer) {
        this.transfer = transfer;
        this.trees = trees;
        this.nodes = nodes;
        this.skills = skills;
        this.secrets = secrets;
    }

    Map<String, Object> call(SkilltreeUser user, String name, JsonNode args) {
        try {
            return Map.of("content", List.of(Map.of("type", "text", "text", run(user, name, args))), "isError", false);
        } catch (NotFoundException | BadRequestException | ForbiddenException | ConflictException e) {
            return Map.of("content", List.of(Map.of("type", "text", "text", e.getMessage())), "isError", true);
        }
    }

    private String run(SkilltreeUser user, String name, JsonNode args) {
        return switch (name) {
            case "list_trees" -> trees.list(user.id()).stream()
                    .map(t -> "- " + t.handle() + " — " + t.name()
                            + (t.description() == null ? "" : ": " + t.description()))
                    .collect(Collectors.joining("\n", "", "\n"));
            case "list_skills" -> {
                SkillTree tree = trees.requireByHandle(user.id(), required(args, "tree"));
                yield nodes.list(user.id(), tree.getId()).stream()
                        .filter(n -> "SKILL".equals(n.kind()))
                        .sorted(Comparator.comparing(NodeView::path, String.CASE_INSENSITIVE_ORDER))
                        .map(n -> "- " + n.path() + (n.description() == null ? "" : " — " + n.description()))
                        .collect(Collectors.joining("\n", "", "\n"));
            }
            case "search_skills" -> {
                String slug = args.path("tree").asString("");
                Long treeId = slug.isBlank() ? null : trees.requireByHandle(user.id(), slug).getId();
                var hits = skills.search(user.id(), treeId, required(args, "query"), 20);
                yield hits.isEmpty() ? "No matching skills.\n" : hits.stream()
                        .map(s -> "- " + treeSlug(user, s.treeId()) + " " + s.path()
                                + (s.frontmatter().description() == null ? "" : " — " + s.frontmatter().description()))
                        .collect(Collectors.joining("\n", "", "\n"));
            }
            case "get_skill" -> {
                SkillTree tree = trees.requireByHandle(user.id(), required(args, "tree"));
                TreeNode skill = skillAt(tree, required(args, "path"));
                yield secrets.render(user.id(), skill.getId()).content();
            }
            case "create_skill", "update_skill" -> write(user, name, args);
            default -> throw new BadRequestException("Unknown tool: " + name);
        };
    }

    private String write(SkilltreeUser user, String tool, JsonNode args) {
        if (!user.mayWriteViaMcp()) {
            throw new ForbiddenException("This token may not write skills; create one with agent write access");
        }
        SkillTree tree = trees.requireByHandle(user.id(), required(args, "tree"));
        String path = required(args, "path").strip().replaceAll("^/+|/+$", "");
        String content = required(args, "content");
        if ("create_skill".equals(tool)) {
            if (nodes.findByPath(tree.getId(), path).isPresent()) {
                throw new ConflictException("Something already exists at " + path);
            }
            transfer.importFiles(user.id(), user.getUsername(), tree.getId(), Map.of(path, content), false);
            return "Created " + path;
        }
        TreeNode skill = skillAt(tree, path);
        long version = args.path("version").asLong(skill.getVersion());
        return "Saved " + path + " as version "
                + skills.save(user.id(), user.getUsername(), skill.getId(), content, version).version();
    }

    List<Map<String, Object>> resources(SkilltreeUser user) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (var tree : trees.list(user.id())) {
            String handle = tree.handle();
            for (NodeView n : nodes.list(user.id(), tree.id()).stream()
                    .sorted(Comparator.comparing(NodeView::path, String.CASE_INSENSITIVE_ORDER)).toList()) {
                if ("SKILL".equals(n.kind())) {
                    Map<String, Object> r = new LinkedHashMap<>();
                    r.put("uri", uri(handle, n.path()));
                    r.put("name", handle + "/" + n.path());
                    if (n.description() != null) {
                        r.put("description", n.description());
                    }
                    r.put("mimeType", "text/markdown");
                    out.add(r);
                }
            }
        }
        return out;
    }

    Map<String, Object> read(SkilltreeUser user, String uri) {
        if (!uri.startsWith(SCHEME) || uri.indexOf('/', SCHEME.length()) < 0) {
            throw new BadRequestException("Expected a URI like skilltree://<tree>/<path>");
        }
        String rest = uri.substring(SCHEME.length());
        int slash = rest.indexOf('/');
        SkillTree tree = trees.requireByHandle(user.id(), rest.substring(0, slash));
        String path = Arrays.stream(rest.substring(slash + 1).split("/"))
                .map(p -> URLDecoder.decode(p, StandardCharsets.UTF_8))
                .collect(Collectors.joining("/"));
        TreeNode skill = skillAt(tree, path);
        return Map.of("uri", uri, "mimeType", "text/markdown",
                "text", secrets.render(user.id(), skill.getId()).content());
    }

    static String uri(String slug, String path) {
        return SCHEME + slug + "/" + Arrays.stream(path.split("/"))
                .map(p -> URLEncoder.encode(p, StandardCharsets.UTF_8).replace("+", "%20"))
                .collect(Collectors.joining("/"));
    }

    private TreeNode skillAt(SkillTree tree, String path) {
        return nodes.findByPath(tree.getId(), path)
                .filter(TreeNode::isSkill)
                .orElseThrow(() -> new NotFoundException("Skill '" + path + "'"));
    }

    private String treeSlug(SkilltreeUser user, Long treeId) {
        return trees.view(user.id(), treeId).handle();
    }

    private static String required(JsonNode args, String field) {
        String value = args == null ? "" : args.path(field).asString("");
        if (value.isBlank()) {
            throw new BadRequestException("Missing argument: " + field);
        }
        return value;
    }

    private static Map<String, Object> tool(String name, String description, Map<String, Object> props,
                                            List<String> required) {
        return Map.of("name", name, "description", description,
                "inputSchema", Map.of("type", "object", "properties", props, "required", required));
    }

    private static Map<String, Object> prop(String type, String description) {
        return Map.of("type", type, "description", description);
    }
}
