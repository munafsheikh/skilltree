package com.munafsheikh.skilltree.service;

import com.munafsheikh.skilltree.config.SkilltreeProperties;
import com.munafsheikh.skilltree.service.Views.ImportResult;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import org.eclipse.jgit.api.FetchCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectLoader;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.util.FileUtils;
import org.springframework.stereotype.Service;

/**
 * One-way pull of the {@code SKILL.md} files in a Git repository into a tree. The server fetches on the user's behalf,
 * so only allow-listed hosts are reachable and redirects are not followed. Blobs are read straight from the object
 * database: nothing is checked out, so symlinks in the repository cannot reach the server's filesystem.
 */
@Service
public class GitSyncService {

    private static final int TIMEOUT_SECONDS = 30;

    private final SkilltreeProperties props;
    private final TreeService trees;
    private final TransferService transfer;
    private final SecretService secrets;

    public GitSyncService(SkilltreeProperties props, TreeService trees, TransferService transfer,
                          SecretService secrets) {
        this.props = props;
        this.trees = trees;
        this.transfer = transfer;
        this.secrets = secrets;
    }

    /** Not transactional: the network fetch must not hold a database connection. */
    public ImportResult sync(Long userId, String username, Long treeId, String url, String branch, String path,
                             String tokenSecret) {
        trees.require(userId, treeId, Access.OWNER);
        String remote = checkUrl(url);
        String ref = branch == null || branch.isBlank() ? "HEAD" : "refs/heads/" + branch.strip();
        if (!"HEAD".equals(ref) && !Repository.isValidRefName(ref)) {
            throw new BadRequestException("Invalid branch name");
        }
        String token = tokenSecret == null || tokenSecret.isBlank()
                ? null
                : secrets.reveal(userId, treeId, tokenSecret);
        return transfer.importFiles(userId, username, treeId, fetch(remote, ref, prefix(path), token), true);
    }

    String checkUrl(String url) {
        try {
            URI uri = new URI(url == null ? "" : url.strip());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
            if ("file".equals(scheme) && props.gitAllowFile()) {
                return uri.toString();
            }
            if (!"https".equals(scheme) || uri.getUserInfo() != null || uri.getPort() != -1
                    || uri.getHost() == null
                    || props.gitAllowedHosts().stream().noneMatch(uri.getHost()::equalsIgnoreCase)) {
                throw new BadRequestException("Use an https URL without credentials on one of: "
                        + String.join(", ", props.gitAllowedHosts()));
            }
            return uri.toString();
        } catch (URISyntaxException e) {
            throw new BadRequestException("Invalid repository URL");
        }
    }

    private static String prefix(String path) {
        String p = path == null ? "" : path.strip().replaceAll("^/+|/+$", "");
        return p.isEmpty() ? "" : p + "/";
    }

    private Map<String, String> fetch(String url, String ref, String prefix, String token) {
        File dir = null;
        try {
            dir = Files.createTempDirectory("skilltree-git").toFile();
            try (Git git = Git.init().setBare(true).setDirectory(dir).call()) {
                Repository repo = git.getRepository();
                repo.getConfig().setString("http", null, "followRedirects", "false");
                repo.getConfig().save();
                FetchCommand fetch = git.fetch().setRemote(url).setDepth(1).setTimeout(TIMEOUT_SECONDS)
                        .setRefSpecs(new RefSpec("+" + ref + ":refs/sync"));
                if (token != null) {
                    fetch.setCredentialsProvider(new UsernamePasswordCredentialsProvider("x-access-token", token));
                }
                fetch.call();
                return read(repo, prefix);
            }
        } catch (GitAPIException | IOException e) {
            // Transport messages can echo the URL; keep the response generic.
            throw new BadRequestException("Could not fetch that repository and branch");
        } finally {
            if (dir != null) {
                try {
                    FileUtils.delete(dir, FileUtils.RECURSIVE | FileUtils.IGNORE_ERRORS);
                } catch (IOException ignored) {
                    // best effort
                }
            }
        }
    }

    private static Map<String, String> read(Repository repo, String prefix) throws IOException {
        ObjectId head = repo.resolve("refs/sync");
        if (head == null) {
            throw new BadRequestException("Branch not found");
        }
        Map<String, String> files = new LinkedHashMap<>();
        int total = 0;
        try (RevWalk revs = new RevWalk(repo); TreeWalk walk = new TreeWalk(repo)) {
            walk.addTree(revs.parseCommit(head).getTree());
            walk.setRecursive(true);
            while (walk.next()) {
                String file = walk.getPathString();
                if (!file.startsWith(prefix) || !file.endsWith("/SKILL.md")
                        || !FileMode.REGULAR_FILE.equals(walk.getRawMode(0))
                        && !FileMode.EXECUTABLE_FILE.equals(walk.getRawMode(0))
                        || file.length() <= prefix.length() + "SKILL.md".length()) {
                    continue;
                }
                ObjectLoader blob = repo.open(walk.getObjectId(0));
                total += (int) Math.min(blob.getSize(), TransferService.MAX_TOTAL_BYTES + 1L);
                if (total > TransferService.MAX_TOTAL_BYTES || files.size() >= TransferService.MAX_FILES) {
                    throw new BadRequestException("That repository has too many skill files");
                }
                files.put(file.substring(prefix.length(), file.length() - "/SKILL.md".length()),
                        new String(blob.getBytes(), StandardCharsets.UTF_8));
            }
        }
        if (files.isEmpty()) {
            throw new BadRequestException("No SKILL.md files found there");
        }
        return files;
    }
}
