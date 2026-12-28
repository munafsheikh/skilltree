package com.munafsheikh.skilltree.service;

import com.munafsheikh.skilltree.config.SkilltreeProperties;
import com.munafsheikh.skilltree.domain.AppUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Creates the first admin from configuration when the database has no users. */
@Component
public class Bootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(Bootstrap.class);

    private final SkilltreeProperties props;
    private final UserService users;
    private final TreeService trees;
    private final BuiltInSkillImporter importer;

    public Bootstrap(SkilltreeProperties props, UserService users, TreeService trees, BuiltInSkillImporter importer) {
        this.props = props;
        this.users = users;
        this.trees = trees;
        this.importer = importer;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (users.count() > 0) {
            return;
        }
        if (isBlank(props.adminUsername()) || isBlank(props.adminPassword())) {
            log.warn("No users exist. Set SKILLTREE_ADMIN_USERNAME and SKILLTREE_ADMIN_PASSWORD and restart "
                    + "to create the first admin.");
            return;
        }
        AppUser admin = users.create(props.adminUsername(), props.adminPassword(), AppUser.Role.ADMIN);
        log.info("Created admin user '{}'", admin.getUsername());
        if (props.seedBuiltIns()) {
            var tree = trees.create(admin.getId(), "Built-in skills", "Skills bundled with skilltree");
            int count = importer.importInto(admin.getId(), admin.getUsername(), tree.id()).created();
            log.info("Imported {} built-in skills into '{}'", count, tree.name());
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
