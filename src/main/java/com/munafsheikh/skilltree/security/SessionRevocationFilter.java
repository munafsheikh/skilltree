package com.munafsheikh.skilltree.security;

import com.munafsheikh.skilltree.repo.AppUserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** Ends a browser session once its user is deleted, disabled or has had the password changed. */
public class SessionRevocationFilter extends OncePerRequestFilter {

    private final AppUserRepository users;

    public SessionRevocationFilter(AppUserRepository users) {
        this.users = users;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof SkilltreeUser user && !RequestPaths.isStatic(request)) {
            boolean current = users.findById(user.id())
                    .map(u -> u.isEnabled() && u.getAuthEpoch() == user.authEpoch())
                    .orElse(false);
            if (!current) {
                SecurityContextHolder.clearContext();
                HttpSession session = request.getSession(false);
                if (session != null) {
                    session.invalidate();
                }
            }
        }
        chain.doFilter(request, response);
    }
}
