package com.munafsheikh.skilltree.service;

import com.munafsheikh.skilltree.domain.TreeNode;
import com.munafsheikh.skilltree.service.Views.ImportResult;
import com.munafsheikh.skilltree.service.Views.NodeView;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moves skills in and out of trees as folders of {@code SKILL.md} files. Secrets are never exported: files keep their
 * {@code ${{ secrets.NAME }}} references.
 */
@Service
public class TransferService {

    static final int MAX_FILES = 2000;
    static final int MAX_TOTAL_BYTES = 10 * 1024 * 1024;
    private static final String FILE = "SKILL.md";

    private final NodeService nodes;
    private final SkillService skills;

    public TransferService(NodeService nodes, SkillService skills) {
        this.nodes = nodes;
        this.skills = skills;
    }

    @Transactional(readOnly = true)
    public byte[] export(Long userId, Long treeId) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (NodeView n : nodes.list(userId, treeId).stream()
                    .sorted(Comparator.comparing(NodeView::path)).toList()) {
                boolean skill = "SKILL".equals(n.kind());
                zip.putNextEntry(new ZipEntry(n.path() + "/" + (skill ? FILE : "")));
                if (skill) {
                    zip.write(skills.get(userId, n.id()).content().getBytes(StandardCharsets.UTF_8));
                }
                zip.closeEntry();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    @Transactional
    public ImportResult importZip(Long userId, String username, Long treeId, byte[] archive, boolean overwrite) {
        Map<String, String> files = new LinkedHashMap<>();
        int total = 0;
        int entries = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive), StandardCharsets.UTF_8)) {
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                if (++entries > MAX_FILES) {
                    throw new BadRequestException("Archives are limited to " + MAX_FILES + " entries");
                }
                if (e.isDirectory()) {
                    files.putIfAbsent(e.getName().replaceAll("/+$", ""), null);
                } else if (e.getName().endsWith("/" + FILE)) {
                    byte[] data = read(zip, MAX_TOTAL_BYTES - total);
                    total += data.length;
                    files.put(e.getName().substring(0, e.getName().length() - FILE.length() - 1),
                            new String(data, StandardCharsets.UTF_8));
                }
            }
        } catch (ZipException e) {
            throw new BadRequestException("Not a valid zip archive");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("File names in the archive must be UTF-8");
        }
        if (entries == 0) {
            throw new BadRequestException("The archive is empty or not a zip file");
        }
        return importFiles(userId, username, treeId, files, overwrite);
    }

    private static byte[] read(InputStream in, int remaining) throws IOException {
        byte[] data = in.readNBytes(remaining + 1);
        if (data.length > remaining) {
            throw new BadRequestException("Archives are limited to 10 MB of skill files");
        }
        return data;
    }

    /**
     * Creates the folders and skills named by {@code path -> content}; a null content means a folder. Existing skills
     * are replaced (as a new revision) only when {@code overwrite} is set.
     */
    @Transactional
    public ImportResult importFiles(Long userId, String username, Long treeId, Map<String, String> files,
                                    boolean overwrite) {
        Map<String, NodeView> existing = new LinkedHashMap<>();
        nodes.list(userId, treeId).forEach(n -> existing.put(n.path().toLowerCase(), n));
        int created = 0;
        int updated = 0;
        int skipped = 0;
        for (var file : files.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            String[] parts = file.getKey().split("/");
            Long parent = null;
            StringBuilder path = new StringBuilder();
            for (int i = 0; i < parts.length; i++) {
                boolean skill = i == parts.length - 1 && file.getValue() != null;
                path.append(i == 0 ? "" : "/").append(parts[i].strip());
                NodeView node = existing.get(path.toString().toLowerCase());
                if (node == null) {
                    node = nodes.create(userId, username, treeId, parent,
                            skill ? TreeNode.Kind.SKILL : TreeNode.Kind.FOLDER, parts[i],
                            skill ? file.getValue() : null);
                    existing.put(path.toString().toLowerCase(), node);
                    created += skill ? 1 : 0;
                } else if (skill) {
                    var current = "SKILL".equals(node.kind()) ? skills.get(userId, node.id()) : null;
                    if (current == null || !overwrite || current.content().equals(file.getValue())) {
                        skipped++;
                    } else {
                        skills.save(userId, username, node.id(), file.getValue(), current.version());
                        updated++;
                    }
                } else if ("SKILL".equals(node.kind())) {
                    throw new BadRequestException("'" + path + "' is a skill, so nothing can go inside it");
                }
                parent = node.id();
            }
        }
        return new ImportResult(created, updated, skipped);
    }

}
