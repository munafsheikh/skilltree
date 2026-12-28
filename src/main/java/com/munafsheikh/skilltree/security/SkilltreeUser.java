package com.munafsheikh.skilltree.security;

import com.munafsheikh.skilltree.domain.ApiToken;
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
    private final int authEpoch;
    private final ApiToken.Scope scope;

    private SkilltreeUser(Long id, String username, String role, boolean enabled, String passwordHash,
                          int authEpoch, ApiToken.Scope scope) {
        this.authEpoch = authEpoch;
        this.scope = scope;
        this.id = id;
        this.username = username;
        this.role = role;
        this.enabled = enabled;
        this.passwordHash = passwordHash;
    }

    public static SkilltreeUser forLogin(AppUser user) {
        return new SkilltreeUser(user.getId(), user.getUsername(), user.getRole().name(), user.isEnabled(),
                user.getPasswordHash(), user.getAuthEpoch(), null);
    }

    public static SkilltreeUser forToken(AppUser user) {
        return forToken(user, null);
    }

    public static SkilltreeUser forToken(AppUser user, ApiToken.Scope scope) {
        return new SkilltreeUser(user.getId(), user.getUsername(), user.getRole().name(), user.isEnabled(), null,
                user.getAuthEpoch(), scope);
    }

    public int authEpoch() {
        return authEpoch;
    }

    /** True only for tokens issued for agent writes; browser sessions never reach the MCP endpoint. */
    public boolean mayWriteViaMcp() {
        return scope == ApiToken.Scope.AGENT_WRITE;
    }

    public Long id() {
        return id;
    }

    public boolean isAdmin() {
        return "ADMIN".equals(role);
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        var roleAuthority = new SimpleGrantedAuthority("ROLE_" + role);
        return scope == null
                ? List.of(roleAuthority)
                : List.of(roleAuthority, new SimpleGrantedAuthority("SCOPE_" + scope.name()));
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
