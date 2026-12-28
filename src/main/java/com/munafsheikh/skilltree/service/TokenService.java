package com.munafsheikh.skilltree.service;

import com.munafsheikh.skilltree.domain.ApiToken;
import com.munafsheikh.skilltree.domain.AppUser;
import com.munafsheikh.skilltree.repo.ApiTokenRepository;
import com.munafsheikh.skilltree.repo.AppUserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Personal API tokens for the REST API and MCP endpoint. Only SHA-256 digests are stored. */
@Service
public class TokenService {

    public static final String PREFIX = "st_";
    private static final Duration LAST_USED_GRANULARITY = Duration.ofMinutes(1);

    private final ApiTokenRepository tokens;
    private final AppUserRepository users;
    private final SecureRandom random = new SecureRandom();

    public TokenService(ApiTokenRepository tokens, AppUserRepository users) {
        this.tokens = tokens;
        this.users = users;
    }

    public record Authenticated(AppUser user, ApiToken.Scope scope) {
    }

    public record Issued(ApiToken token, String plaintext) {
    }

    @Transactional
    public Issued issue(Long userId, String name) {
        return issue(userId, name, ApiToken.Scope.WRITE, null);
    }

    @Transactional
    public Issued issue(Long userId, String name, ApiToken.Scope scope, Integer expiresInDays) {
        if (expiresInDays != null && (expiresInDays < 1 || expiresInDays > 3650)) {
            throw new BadRequestException("Expiry must be between 1 and 3650 days");
        }
        String label = name == null ? "" : name.strip();
        if (label.isEmpty() || label.length() > 64) {
            throw new BadRequestException("Token name must be 1-64 characters");
        }
        AppUser user = users.findById(userId).orElseThrow(() -> new NotFoundException("User"));
        byte[] raw = new byte[32];
        random.nextBytes(raw);
        String plaintext = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        ApiToken token = tokens.save(new ApiToken(user, label, hash(plaintext), plaintext.substring(0, 10)));
        token.restrict(scope, expiresInDays == null ? null : Instant.now().plus(Duration.ofDays(expiresInDays)));
        return new Issued(token, plaintext);
    }

    @Transactional
    public Optional<Authenticated> authenticate(String plaintext) {
        if (plaintext == null || !plaintext.startsWith(PREFIX) || plaintext.length() > 100) {
            return Optional.empty();
        }
        return tokens.findByTokenHashAndRevokedFalse(hash(plaintext))
                .filter(t -> t.getUser().isEnabled())
                .filter(t -> t.getExpiresAt() == null || t.getExpiresAt().isAfter(Instant.now()))
                .map(t -> {
                    Instant now = Instant.now();
                    if (t.getLastUsedAt() == null || t.getLastUsedAt().plus(LAST_USED_GRANULARITY).isBefore(now)) {
                        t.setLastUsedAt(now);
                    }
                    return new Authenticated(t.getUser(), t.getScope());
                });
    }

    @Transactional(readOnly = true)
    public List<ApiToken> active(Long userId) {
        return tokens.findByUserIdAndRevokedFalseOrderByCreatedAtDesc(userId);
    }

    @Transactional
    public void revoke(Long userId, Long tokenId) {
        tokens.findByIdAndUserId(tokenId, userId).orElseThrow(() -> new NotFoundException("Token")).revoke();
    }

    static String hash(String plaintext) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(plaintext.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
