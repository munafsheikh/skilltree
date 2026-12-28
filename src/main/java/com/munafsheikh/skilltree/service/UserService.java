package com.munafsheikh.skilltree.service;

import com.munafsheikh.skilltree.domain.ApiToken;
import com.munafsheikh.skilltree.domain.AppUser;
import com.munafsheikh.skilltree.repo.ApiTokenRepository;
import com.munafsheikh.skilltree.repo.AppUserRepository;
import com.munafsheikh.skilltree.security.SkilltreeUser;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService implements UserDetailsService {

    public static final int MIN_PASSWORD_LENGTH = 12;
    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9._-]{3,64}$");

    private final AppUserRepository users;
    private final PasswordEncoder encoder;

    private final ApiTokenRepository tokens;

    public UserService(AppUserRepository users, PasswordEncoder encoder, ApiTokenRepository tokens) {
        this.tokens = tokens;
        this.users = users;
        this.encoder = encoder;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) {
        return users.findByUsernameIgnoreCase(username)
                .map(SkilltreeUser::forLogin)
                .orElseThrow(() -> new UsernameNotFoundException("Unknown user"));
    }

    @Transactional
    public AppUser create(String username, String password, AppUser.Role role) {
        String name = username == null ? "" : username.strip();
        if (!USERNAME.matcher(name).matches()) {
            throw new BadRequestException("Username must be 3-64 characters: letters, digits, '.', '_' or '-'");
        }
        checkPassword(password);
        if (users.existsByUsernameIgnoreCase(name)) {
            throw new ConflictException("That username is taken");
        }
        return users.save(new AppUser(name, encoder.encode(password), role));
    }

    @Transactional
    public void changePassword(Long userId, String current, String next) {
        AppUser user = users.findById(userId).orElseThrow(() -> new NotFoundException("User"));
        if (current == null || !encoder.matches(current, user.getPasswordHash())) {
            throw new BadRequestException("Current password is incorrect");
        }
        checkPassword(next);
        user.setPasswordHash(encoder.encode(next));
        user.endSessions();
    }

    /** Admin reset: sets a new password, ends the user's sessions and revokes their API tokens. */
    @Transactional
    public void resetPassword(Long actingUserId, Long userId, String next) {
        if (actingUserId.equals(userId)) {
            throw new BadRequestException("Change your own password under Settings");
        }
        AppUser user = users.findById(userId).orElseThrow(() -> new NotFoundException("User"));
        checkPassword(next);
        user.setPasswordHash(encoder.encode(next));
        user.endSessions();
        tokens.findByUserIdAndRevokedFalseOrderByCreatedAtDesc(userId).forEach(ApiToken::revoke);
    }

    /** Deletes a user with their trees, secrets and tokens. */
    @Transactional
    public void delete(Long actingUserId, Long userId) {
        if (actingUserId.equals(userId)) {
            throw new BadRequestException("You cannot delete your own account");
        }
        users.delete(users.findById(userId).orElseThrow(() -> new NotFoundException("User")));
    }

    /** The account linked to an external identity, creating a USER account for it if allowed. */
    @Transactional
    public AppUser forOidc(String issuer, String subject, String preferredName, boolean autoCreate) {
        var linked = users.findByOidcIssuerAndOidcSubject(issuer, subject);
        if (linked.isPresent() || !autoCreate) {
            return linked.orElse(null);
        }
        String base = preferredName == null ? "" : preferredName.replaceAll("[^A-Za-z0-9._-]", "");
        base = base.length() < 3 ? "sso-user" : base.substring(0, Math.min(base.length(), 56));
        String name = base;
        for (int i = 2; users.existsByUsernameIgnoreCase(name); i++) {
            name = base + "-" + i;
        }
        // The random password is never disclosed, so this account signs in only through the provider.
        AppUser user = new AppUser(name, encoder.encode(UUID.randomUUID().toString()), AppUser.Role.USER);
        user.linkOidc(issuer, subject);
        return users.save(user);
    }

    @Transactional
    public void linkOidc(Long userId, String issuer, String subject) {
        var other = users.findByOidcIssuerAndOidcSubject(issuer, subject);
        if (other.isPresent() && !other.get().getId().equals(userId)) {
            throw new ConflictException("That identity is already linked to another account");
        }
        users.findById(userId).orElseThrow(() -> new NotFoundException("User")).linkOidc(issuer, subject);
    }

    @Transactional
    public void setEnabled(Long actingUserId, Long userId, boolean enabled) {
        if (actingUserId.equals(userId) && !enabled) {
            throw new BadRequestException("You cannot disable your own account");
        }
        users.findById(userId).orElseThrow(() -> new NotFoundException("User")).setEnabled(enabled);
    }

    @Transactional(readOnly = true)
    public List<AppUser> all() {
        return users.findAllByOrderByUsernameAsc();
    }

    @Transactional(readOnly = true)
    public long count() {
        return users.count();
    }

    @Transactional(readOnly = true)
    public AppUser require(Long id) {
        return users.findById(id).orElseThrow(() -> new NotFoundException("User"));
    }

    private static void checkPassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH || password.length() > 128) {
            throw new BadRequestException("Password must be " + MIN_PASSWORD_LENGTH + "-128 characters");
        }
    }
}
