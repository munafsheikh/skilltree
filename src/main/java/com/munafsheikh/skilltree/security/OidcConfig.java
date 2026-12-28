package com.munafsheikh.skilltree.security;

import com.munafsheikh.skilltree.config.OidcProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.ClientRegistrations;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;

/** Single sign-on is off unless an issuer is configured. The provider is discovered at startup. */
@Configuration
@ConditionalOnExpression("'${skilltree.oidc.issuer:}' != ''")
public class OidcConfig {

    public static final String REGISTRATION = "sso";

    @Bean
    ClientRegistrationRepository clientRegistrations(OidcProperties oidc) {
        return new InMemoryClientRegistrationRepository(ClientRegistrations.fromIssuerLocation(oidc.issuer())
                .registrationId(REGISTRATION)
                .clientId(oidc.clientId())
                .clientSecret(oidc.clientSecret())
                .scope("openid", "profile", "email")
                .build());
    }
}
