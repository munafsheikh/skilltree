package com.munafsheikh.skilltree;

import com.munafsheikh.skilltree.domain.AppUser;
import com.munafsheikh.skilltree.service.UserService;
import java.util.UUID;

public final class TestSupport {

    public static final String PASSWORD = "test-password-123";

    private TestSupport() {
    }

    public static AppUser newUser(UserService users) {
        return users.create("u-" + UUID.randomUUID().toString().substring(0, 12), PASSWORD, AppUser.Role.USER);
    }
}
