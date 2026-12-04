package com.munafsheikh.skilltree.service;

import com.munafsheikh.skilltree.domain.TreeNode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Copies the bundled {@code built-in-skills/**}/SKILL.md files into a tree, mirroring their folder layout. */
@Service
public class BuiltInSkillImporter {

    private static final String ROOT = "built-in-skills/";

    private final NodeService nodes;

    public BuiltInSkillImporter(NodeService nodes) {
        this.nodes = nodes;
    }

    @Transactional
    public int importInto(Long ownerId, String username, Long treeId) throws IOException {
        Resource[] found = new PathMatchingResourcePatternResolver().getResources("classpath*:" + ROOT + "**/SKILL.md");
        List<Map.Entry<String, Resource>> skills = Arrays.stream(found)
                .map(r -> Map.entry(relative(r), r))
                .sorted(Comparator.comparing(Map.Entry::getKey))
                .toList();
        Map<String, Long> folders = new HashMap<>();
        for (var entry : skills) {
            String[] parts = entry.getKey().split("/");
            Long parentId = null;
            StringBuilder key = new StringBuilder();
            for (int i = 0; i < parts.length - 2; i++) {
                key.append('/').append(parts[i]);
                Long current = parentId;
                String folderName = parts[i];
                parentId = folders.computeIfAbsent(key.toString(), k -> nodes.create(ownerId, username, treeId,
                        current, TreeNode.Kind.FOLDER, folderName, null).id());
            }
            try (InputStream in = entry.getValue().getInputStream()) {
                nodes.create(ownerId, username, treeId, parentId, TreeNode.Kind.SKILL, parts[parts.length - 2],
                        new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return skills.size();
    }

    private static String relative(Resource resource) {
        try {
            String url = resource.getURL().toString();
            return url.substring(url.lastIndexOf(ROOT) + ROOT.length());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
