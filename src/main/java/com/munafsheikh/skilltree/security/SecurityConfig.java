package com.munafsheikh.skilltree.security;

import com.munafsheikh.skilltree.repo.AppUserRepository;
import com.munafsheikh.skilltree.service.TokenService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Two chains. Token chain: {@code /mcp} and any {@code /api} call with a bearer token, stateless and CSRF-free.
 * Browser chain: everything else, form login + session + CSRF, and {@code /api} answers 401 rather than redirecting.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    static final String CSP = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
            + "img-src 'self' data:; font-src 'self'; connect-src 'self'; object-src 'none'; "
            + "base-uri 'self'; form-action 'self'; frame-ancestors 'none'";

    private static final HttpStatusEntryPoint API_ENTRY_POINT = new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED);
    private static final LoginUrlAuthenticationEntryPoint LOGIN_ENTRY_POINT =
            new LoginUrlAuthenticationEntryPoint("/login");

    private static boolean isApi(HttpServletRequest request) {
        return RequestPaths.of(request).startsWith("/api/");
    }

    /** Only remember page navigations for the post-login redirect, never API calls. */
    private static HttpSessionRequestCache pageRequestCache() {
        HttpSessionRequestCache cache = new HttpSessionRequestCache();
        cache.setRequestMatcher(request -> "GET".equals(request.getMethod()) && !isApi(request)
                && !RequestPaths.of(request).startsWith("/webjars/"));
        return cache;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    @Order(1)
    SecurityFilterChain tokenChain(HttpSecurity http, TokenService tokens) throws Exception {
        RequestMatcher tokenRequests = request -> {
            String path = RequestPaths.of(request);
            return path.equals("/mcp") || path.startsWith("/mcp/")
                    || (path.startsWith("/api/") && ApiTokenAuthenticationFilter.hasBearer(request));
        };
        http.securityMatcher(tokenRequests)
                .authorizeHttpRequests(a -> a
                        // A read-only token may call MCP (POST), where write tools check the scope themselves.
                        .requestMatchers(request -> RequestPaths.of(request).startsWith("/api/")
                                && !"GET".equals(request.getMethod()) && !"HEAD".equals(request.getMethod()))
                        .hasAnyAuthority("SCOPE_WRITE", "SCOPE_AGENT_WRITE")
                        .anyRequest().authenticated())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Never read the browser session here: only a bearer token authenticates /mcp.
                .securityContext(c -> c.securityContextRepository(new RequestAttributeSecurityContextRepository()))
                .csrf(c -> c.disable())
                .requestCache(c -> c.disable())
                .addFilterBefore(new ApiTokenAuthenticationFilter(tokens), BasicAuthenticationFilter.class)
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .headers(h -> h.contentSecurityPolicy(c -> c.policyDirectives("default-src 'none'")));
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain browserChain(HttpSecurity http, LoginThrottle throttle, AppUserRepository users,
                                     ObjectProvider<ClientRegistrationRepository> sso,
                                     OidcLoginSuccessHandler ssoSuccess) throws Exception {
        if (sso.getIfAvailable() != null) {
            http.oauth2Login(o -> o.loginPage("/login").successHandler(ssoSuccess).failureUrl("/login?sso_error"));
        }
        http.addFilterAfter(new SessionRevocationFilter(users), SecurityContextHolderFilter.class);
        http.authorizeHttpRequests(a -> a
                        .requestMatchers("/login", "/css/**", "/js/**", "/webjars/**", "/favicon.svg",
                                "/actuator/health", "/error").permitAll()
                        .requestMatchers("/admin/**", "/api/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .formLogin(f -> f.loginPage("/login").defaultSuccessUrl("/", false).permitAll())
                .logout(l -> l.logoutUrl("/logout").logoutSuccessUrl("/login?logout").deleteCookies("JSESSIONID"))
                .sessionManagement(s -> s.sessionFixation(f -> f.changeSessionId()))
                .addFilterBefore(new LoginThrottleFilter(throttle), UsernamePasswordAuthenticationFilter.class)
                .requestCache(c -> c.requestCache(pageRequestCache()))
                .exceptionHandling(e -> e.authenticationEntryPoint((request, response, ex) -> {
                    if (isApi(request)) {
                        API_ENTRY_POINT.commence(request, response, ex);
                    } else {
                        LOGIN_ENTRY_POINT.commence(request, response, ex);
                    }
                }))
                .headers(h -> h
                        .contentSecurityPolicy(c -> c.policyDirectives(CSP))
                        .frameOptions(f -> f.deny())
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.SAME_ORIGIN)));
        return http.build();
    }
}
