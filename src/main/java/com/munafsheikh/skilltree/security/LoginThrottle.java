package com.munafsheikh.skilltree.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.stereotype.Component;

/**
 * Locks a username for {@link #LOCKOUT} after {@link #MAX_FAILURES} failed logins within the same window. In-memory:
 * enough for a single instance; a restart clears it.
 */
@Component
public class LoginThrottle {

    static final int MAX_FAILURES = 5;
    static final Duration LOCKOUT = Duration.ofMinutes(15);

    private record Attempts(int failures, Instant windowStart) {
    }

    private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();
    private final Clock clock;

    public LoginThrottle() {
        this(Clock.systemUTC());
    }

    LoginThrottle(Clock clock) {
        this.clock = clock;
    }

    public boolean isLocked(String username) {
        Attempts a = attempts.get(key(username));
        if (a == null) {
            return false;
        }
        if (a.windowStart().plus(LOCKOUT).isBefore(clock.instant())) {
            attempts.remove(key(username));
            return false;
        }
        return a.failures() >= MAX_FAILURES;
    }

    @EventListener
    public void onFailure(AbstractAuthenticationFailureEvent event) {
        Instant now = clock.instant();
        attempts.compute(key(event.getAuthentication().getName()), (k, a) ->
                a == null || a.windowStart().plus(LOCKOUT).isBefore(now)
                        ? new Attempts(1, now)
                        : new Attempts(a.failures() + 1, a.windowStart()));
    }

    @EventListener
    public void onSuccess(AuthenticationSuccessEvent event) {
        attempts.remove(key(event.getAuthentication().getName()));
    }

    private static String key(String username) {
        return username == null ? "" : username.strip().toLowerCase(Locale.ROOT);
    }
}
