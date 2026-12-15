package com.example.demo.config;

import org.springframework.http.HttpMethod;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.web.SecurityFilterChain;
import io.jsonwebtoken.security.Keys;
import com.example.demo.security.JwtProvider;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

@Configuration
public class SecurityConfig {

    // Public signing keys for all Microsoft Entra ID (Azure AD) tenants
    private static final String MICROSOFT_JWK_SET_URI =
            "https://login.microsoftonline.com/common/discovery/v2.0/keys";

    // Multi-tenant app: issuer is https://login.microsoftonline.com/{tenantId}/v2.0
    private static final Pattern MICROSOFT_ISSUER =
            Pattern.compile("^https://login\\.microsoftonline\\.com/[0-9a-fA-F-]{36}/v2\\.0$");

    @Bean
    @Order(1)
    public SecurityFilterChain authSecurityFilterChain(
            HttpSecurity http, @Qualifier("jwtDecoder") JwtDecoder microsoftJwtDecoder) throws Exception {
        http
                .securityMatcher("/v1/auth/**")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.decoder(microsoftJwtDecoder)));
        return http.build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain applicationSecurityFilterChain(
            HttpSecurity http, @Qualifier("plansJwtDecoder") JwtDecoder plansJwtDecoder) throws Exception {
        http
                .securityMatcher("/v1/**")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/v1/staff/**").hasRole("STAFF")
                        .requestMatchers(HttpMethod.GET,
                                "/v1/categories", "/v1/categories/**",
                                "/v1/courses", "/v1/courses/*",
                                "/v1/tracks", "/v1/tracks/**",
                                "/v1/courses/*/reviews")
                        .access((authentication, context) -> {
                            var currentAuthentication = authentication.get();
                            boolean guest = currentAuthentication instanceof AnonymousAuthenticationToken;
                            boolean student = currentAuthentication.getAuthorities().stream()
                                    .anyMatch(authority -> authority.getAuthority().equals("ROLE_STUDENT"));
                            return new AuthorizationDecision(guest || student);
                        })
                        .requestMatchers(HttpMethod.POST, "/v1/categories/**", "/v1/courses")
                        .hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/v1/courses/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/v1/categories/**", "/v1/courses/**")
                        .hasRole("ADMIN")
                        .anyRequest().hasRole("STUDENT"))
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt
                        .decoder(plansJwtDecoder)
                        .jwtAuthenticationConverter(roleJwtAuthenticationConverter())));
        return http.build();
    }

    @Bean
    @Order(3)
    public SecurityFilterChain publicSecurityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health").permitAll()
                        .anyRequest().denyAll());
        return http.build();
    }

    @Bean
    @Qualifier("jwtDecoder")
    public JwtDecoder jwtDecoder(@Value("${azure.client-id}") String clientId) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(MICROSOFT_JWK_SET_URI).build();

        OAuth2TokenValidator<Jwt> audience = jwt ->
                jwt.getAudience() != null && jwt.getAudience().contains(clientId)
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "Token was not issued for this app", null));

        OAuth2TokenValidator<Jwt> issuer = jwt -> {
            String iss = jwt.getClaimAsString(JwtClaimNames.ISS);
            return iss != null && MICROSOFT_ISSUER.matcher(iss).matches()
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("invalid_token", "Token was not issued by Microsoft", null));
        };

        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefault(), audience, issuer));
        return decoder;
    }

    @Bean
    @Qualifier("plansJwtDecoder")
    public JwtDecoder plansJwtDecoder(
            @Value("${app.jwt.secret:MySuperSecretKeyForPlanITCapstone2026MustBeLongEnoughForHS256BitSecurity}") String jwtSecret) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(
                        Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8)))
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(JwtProvider.TOKEN_ISSUER));
        return decoder;
    }

    private JwtAuthenticationConverter roleJwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            String role = jwt.getClaimAsString("role");
            if (role == null || role.isBlank()) {
                return List.of();
            }
            return List.of(new SimpleGrantedAuthority("ROLE_" + role.toUpperCase(Locale.ROOT)));
        });
        return converter;
    }
}
