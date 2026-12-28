package com.munafsheikh.skilltree.security;

import com.munafsheikh.skilltree.config.OidcProperties;
import com.munafsheikh.skilltree.domain.AppUser;
import com.munafsheikh.skilltree.service.ConflictException;
import com.munafsheikh.skilltree.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Component;

/**
 * Swaps the provider's identity for the local account linked to its issuer and subject. Accounts are never matched by
 * name or e-mail: an existing user links their identity from Settings while signed in.
 */
@Component
public class OidcLoginSuccessHandler implements AuthenticationSuccessHandler {

    /** Session attribute holding the id of the signed-in user who asked to link an identity. */
    public static final String LINK_USER = "skilltree.oidc.link";

    private final UserService users;
    private final OidcProperties oidc;

    public OidcLoginSuccessHandler(UserService users, OidcProperties oidc) {
        this.users = users;
        this.oidc = oidc;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        OidcUser identity = (OidcUser) authentication.getPrincipal();
        String issuer = identity.getIssuer().toString();
        Long linking = (Long) request.getSession().getAttribute(LINK_USER);
        request.getSession().removeAttribute(LINK_USER);
        AppUser user;
        if (linking != null) {
            try {
                users.linkOidc(linking, issuer, identity.getSubject());
                user = users.require(linking);
            } catch (ConflictException e) {
                reject(request, response);
                return;
            }
        } else {
            String name = identity.getPreferredUsername() != null ? identity.getPreferredUsername()
                    : identity.getEmail() == null ? null : identity.getEmail().split("@")[0];
            user = users.forOidc(issuer, identity.getSubject(), name, oidc.autoCreate());
        }
        if (user == null || !user.isEnabled()) {
            reject(request, response);
            return;
        }
        SkilltreeUser principal = SkilltreeUser.forToken(user);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null,
                principal.getAuthorities()));
        SecurityContextHolder.setContext(context);
        new HttpSessionSecurityContextRepository().saveContext(context, request, response);
        response.sendRedirect(request.getContextPath() + (linking != null ? "/settings" : "/"));
    }

    private static void reject(HttpServletRequest request, HttpServletResponse response) throws IOException {
        SecurityContextHolder.clearContext();
        request.getSession().invalidate();
        response.sendRedirect(request.getContextPath() + "/login?sso_error");
    }
}
