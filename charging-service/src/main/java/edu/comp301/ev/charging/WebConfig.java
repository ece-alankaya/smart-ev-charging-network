package edu.comp301.ev.charging;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;

@io.swagger.v3.oas.annotations.security.SecurityScheme(
        name = "gatewayJwt", type = io.swagger.v3.oas.annotations.enums.SecuritySchemeType.HTTP,
        scheme = "bearer", bearerFormat = "JWT")
@Configuration
class WebConfig {
    @Bean
    Clock utcClock() {
        return Clock.systemUTC();
    }

    @Bean
    JwtDecoder jwtDecoder(@Value("${JWT_PUBLIC_KEY_FILE}") String keyLocation,
                          org.springframework.core.io.ResourceLoader resources,
                          @Value("${JWT_ISSUER:comp301-gateway}") String issuer,
                          @Value("${JWT_AUDIENCE:comp301-api}") String audience) throws IOException {
        Resource key = resources.getResource(keyLocation.startsWith("file:") ? keyLocation : "file:" + keyLocation);
        try (InputStream input = key.getInputStream()) {
            var decoder = NimbusJwtDecoder.withPublicKey(RsaKeyConverters.x509().convert(input)).build();
            var standard = JwtValidators.createDefaultWithIssuer(issuer);
            decoder.setJwtValidator(jwt -> {
                var result = standard.validate(jwt);
                if (result.hasErrors()) {
                    return result;
                }
                var issued = jwt.getIssuedAt();
                var expires = jwt.getExpiresAt();
                if (jwt.getAudience() != null && jwt.getAudience().contains(audience)
                        && issued != null && expires != null && expires.isAfter(issued)
                        && !issued.isAfter(java.time.Instant.now().plusSeconds(60))
                        && Duration.between(issued, expires).compareTo(Duration.ofHours(1)) <= 0
                        && jwt.getClaimAsString("role") != null
                        && Set.of("USER", "ADMIN").contains(jwt.getClaimAsString("role"))) {
                    try {
                        if (Long.parseLong(jwt.getSubject()) > 0) {
                            return OAuth2TokenValidatorResult.success();
                        }
                    } catch (NumberFormatException ignored) {
                        // The gateway uses a positive numeric user ID.
                    }
                }
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
            });
            return decoder;
        }
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, JsonMapper json, Clock clock) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> {}).authenticationEntryPoint((req, res, error) -> {
                    res.setHeader("WWW-Authenticate", "Bearer");
                    res.setStatus(401);
                    res.setContentType("application/json");
                    json.writeValue(res.getOutputStream(),
                            ApiFailure.body(clock, req, 401, "UNAUTHENTICATED"));
                }))
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers("/actuator/health", "/actuator/health/readiness", "/actuator/health/liveness",
                                "/swagger-ui/**", "/swagger-ui.html",
                                "/v3/api-docs/**", "/v3/api-docs.yaml").permitAll()
                        .anyRequest().authenticated())
                .build();
    }
}
