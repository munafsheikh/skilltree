package com.munafsheikh.skilltree.security;

import com.munafsheikh.skilltree.domain.AppUser;
import java.util.Collection;
import java.util.List;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/** Authenticated principal for both session and token logins. Holds no password once authenticated. */
public final class SkilltreeUser implements UserDetails, CredentialsContainer {

    private final Long id;
    private final String username;
    private final String role;
    private final boolean enabled;
    private transient String passwordHash;

    private SkilltreeUser(Long id, String username, String role, boolean enabled, String passwordHash) {
        this.id = id;
        this.username = username;
        this.role = role;
        this.enabled = enabled;
        this.passwordHash = passwordHash;
    }

    public static SkilltreeUser forLogin(AppUser user) {
        return new SkilltreeUser(user.getId(), user.getUsername(), user.getRole().name(), user.isEnabled(),
                user.getPasswordHash());
    }

    public static SkilltreeUser forToken(AppUser user) {
        return new SkilltreeUser(user.getId(), user.getUsername(), user.getRole().name(), user.isEnabled(), null);
    }

    public Long id() {
        return id;
    }

    public boolean isAdmin() {
        return "ADMIN".equals(role);
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public void eraseCredentials() {
        passwordHash = null;
    }
}
