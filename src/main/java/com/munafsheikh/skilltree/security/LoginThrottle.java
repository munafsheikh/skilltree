package com.munafsheikh.skilltree.security;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.stereotype.Component;

/**
 * Locks a username for {@link #LOCKOUT} after {@link #MAX_FAILURES} failed logins within the same window. Kept in the
 * database so that every instance sees the same count and a restart does not clear it.
 */
@Component
public class LoginThrottle {

    static final int MAX_FAILURES = 5;
    static final Duration LOCKOUT = Duration.ofMinutes(15);

    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Autowired
    public LoginThrottle(JdbcTemplate jdbc) {
        this(jdbc, Clock.systemUTC());
    }

    LoginThrottle(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public boolean isLocked(String username) {
        return !jdbc.queryForList(
                "select 1 from login_failures where username = ? and failures >= ? and window_start > ?",
                key(username), MAX_FAILURES, Timestamp.from(clock.instant().minus(LOCKOUT))).isEmpty();
    }

    @EventListener
    public void onFailure(AbstractAuthenticationFailureEvent event) {
        Instant now = clock.instant();
        Timestamp expired = Timestamp.from(now.minus(LOCKOUT));
        jdbc.update("""
                insert into login_failures (username, failures, window_start) values (?, 1, ?)
                on conflict (username) do update set
                    failures = case when login_failures.window_start <= ? then 1 else login_failures.failures + 1 end,
                    window_start = case when login_failures.window_start <= ?
                                        then excluded.window_start else login_failures.window_start end""",
                key(event.getAuthentication().getName()), Timestamp.from(now), expired, expired);
    }

    @EventListener
    public void onSuccess(AuthenticationSuccessEvent event) {
        jdbc.update("delete from login_failures where username = ?", key(event.getAuthentication().getName()));
    }

    private static String key(String username) {
        String k = username == null ? "" : username.strip().toLowerCase(Locale.ROOT);
        return k.length() > 255 ? k.substring(0, 255) : k;
    }
}
