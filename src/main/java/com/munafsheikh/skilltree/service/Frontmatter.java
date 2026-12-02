package com.munafsheikh.skilltree.service;

import java.util.List;
import java.util.Map;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Reads the optional YAML frontmatter block at the top of a SKILL.md. Malformed YAML is treated as absent. */
public record Frontmatter(String name, String description, String version, List<String> tags) {

    private static final Frontmatter EMPTY = new Frontmatter(null, null, null, List.of());

    public static Frontmatter parse(String content) {
        if (content == null || !content.startsWith("---")) {
            return EMPTY;
        }
        int end = content.indexOf("\n---", 3);
        if (end < 0) {
            return EMPTY;
        }
        LoaderOptions options = new LoaderOptions();
        options.setMaxAliasesForCollections(10);
        options.setCodePointLimit(64 * 1024);
        try {
            Object loaded = new Yaml(new SafeConstructor(options)).load(content.substring(3, end));
            if (!(loaded instanceof Map<?, ?> map)) {
                return EMPTY;
            }
            List<String> tags = map.get("tags") instanceof List<?> list
                    ? list.stream().map(String::valueOf).toList()
                    : List.of();
            return new Frontmatter(str(map.get("name")), str(map.get("description")), str(map.get("version")), tags);
        } catch (RuntimeException e) {
            return EMPTY;
        }
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
