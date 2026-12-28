package com.munafsheikh.skilltree.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param issuer       OIDC issuer URL; blank disables single sign-on
 * @param autoCreate   create a USER account on first sign-in from an identity that is not linked yet
 */
@ConfigurationProperties(prefix = "skilltree.oidc")
public record OidcProperties(String issuer, String clientId, String clientSecret, boolean autoCreate) {
}
