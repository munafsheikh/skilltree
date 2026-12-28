package com.munafsheikh.skilltree.service;

import com.munafsheikh.skilltree.service.Views.ImportResult;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;

/** Copies the bundled {@code built-in-skills/**}/SKILL.md files into a tree; skills already there are left alone. */
@Service
public class BuiltInSkillImporter {

    private static final String ROOT = "built-in-skills/";

    private final TransferService transfer;

    public BuiltInSkillImporter(TransferService transfer) {
        this.transfer = transfer;
    }

    public ImportResult importInto(Long userId, String username, Long treeId) throws IOException {
        Map<String, String> files = new LinkedHashMap<>();
        for (Resource r : new PathMatchingResourcePatternResolver()
                .getResources("classpath*:" + ROOT + "**/SKILL.md")) {
            String url = r.getURL().toString();
            String path = url.substring(url.lastIndexOf(ROOT) + ROOT.length(), url.lastIndexOf('/'));
            try (InputStream in = r.getInputStream()) {
                files.put(path, new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return transfer.importFiles(userId, username, treeId, files, false);
    }
}
