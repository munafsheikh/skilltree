package com.munafsheikh.skilltree.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Application settings, bound from {@code skilltree.*}.
 *
 * @param masterKey      base64 AES-256 key that encrypts tree secrets (env SKILLTREE_MASTER_KEY); required
 * @param adminUsername  bootstrap admin created on first start when no users exist
 * @param adminPassword  bootstrap admin password (min 12 chars); only read when no users exist
 * @param seedBuiltIns   import the bundled skills into the bootstrap admin's first tree
 * @param revisionsKept  revisions retained per skill; older ones are pruned on save
 */
@ConfigurationProperties(prefix = "skilltree")
public record SkilltreeProperties(
        String masterKey,
        String adminUsername,
        String adminPassword,
        boolean seedBuiltIns,
        int revisionsKept) {

    public SkilltreeProperties {
        if (revisionsKept <= 0) {
            revisionsKept = 100;
        }
    }
}
