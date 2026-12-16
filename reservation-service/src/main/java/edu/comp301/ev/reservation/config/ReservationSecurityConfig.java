package edu.comp301.ev.reservation.config;

import edu.comp301.ev.reservation.exception.ApiError;
import edu.comp301.ev.reservation.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import java.time.Duration;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;

@Configuration
@EnableScheduling
public class ReservationSecurityConfig {

    @Bean
    JwtDecoder reservationJwtDecoder(@Value("${JWT_PUBLIC_KEY_FILE:}") String publicKeyFile,
                                     @Value("${JWT_ISSUER:comp301-gateway}") String issuer,
                                     @Value("${JWT_AUDIENCE:comp301-api}") String audience,
                                     @Value("${reservation.security.require-credentials:true}") boolean required,
                                     Clock clock) throws IOException {
        if (publicKeyFile.isBlank()) {
            if (required) {
                throw new IllegalStateException("JWT_PUBLIC_KEY_FILE is required.");
            }
            return token -> { throw new BadJwtException("JWT verification key is unavailable."); };
        }
        try (var input = Files.newInputStream(Path.of(publicKeyFile))) {
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(RsaKeyConverters.x509().convert(input)).build();
            var standard = new org.springframework.security.oauth2.jwt.JwtIssuerValidator(issuer);
            var timestamps = new JwtTimestampValidator(Duration.ofSeconds(60));
            timestamps.setClock(clock);
            decoder.setJwtValidator(jwt -> {
                var time = timestamps.validate(jwt);
                if (time.hasErrors()) {
                    return time;
                }
                var result = standard.validate(jwt);
                if (result.hasErrors()) {
                    return result;
                }
                String subject = jwt.getSubject();
                String role = jwt.getClaimAsString("role");
                if (jwt.getAudience() == null || !jwt.getAudience().contains(audience)
                        || jwt.getExpiresAt() == null || jwt.getIssuedAt() == null
                        || jwt.getIssuedAt().isAfter(clock.instant().plusSeconds(60))
                        || !jwt.getExpiresAt().isAfter(jwt.getIssuedAt())
                        || Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt()).compareTo(Duration.ofHours(1)) > 0
                        || !isPositiveId(subject) || !("USER".equals(role) || "ADMIN".equals(role))) {
                    return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
                }
                return OAuth2TokenValidatorResult.success();
            });
            return decoder;
        }
    }

    @Bean
    @Order(1)
    SecurityFilterChain chargingServiceSecurity(HttpSecurity http, JsonMapper json, Clock clock,
                                                @Value("${CHARGING_TO_RESERVATION_KEY:}") String serviceKey,
                                                @Value("${reservation.security.require-credentials:true}") boolean required)
            throws Exception {
        if (required && serviceKey.isBlank()) {
            throw new IllegalStateException("CHARGING_TO_RESERVATION_KEY is required.");
        }
        return stateless(http, json, clock)
                .securityMatcher("/api/reservations/{id}/complete", "/internal/reservations/{id}/start-resolution")
                .authorizeHttpRequests(routes -> routes.anyRequest().access((auth, context) ->
                        new AuthorizationDecision(hasKey(context.getRequest(), serviceKey))))
                .build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain reservationSecurity(HttpSecurity http, JsonMapper json, Clock clock,
                                            @Value("${CHARGING_TO_RESERVATION_KEY:}") String serviceKey)
            throws Exception {
        return stateless(http, json, clock)
                .oauth2ResourceServer(oauth -> oauth.authenticationEntryPoint(bearerEntryPoint(json, clock))
                        .jwt(jwt -> {}))
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/swagger-ui.html", "/swagger-ui/**",
                                "/v3/api-docs", "/v3/api-docs.yaml", "/v3/api-docs/swagger-config").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/swagger-ui.html", "/swagger-ui/**",
                                "/v3/api-docs", "/v3/api-docs.yaml", "/v3/api-docs/swagger-config").permitAll()
                        .requestMatchers("/api/reservations/{id}/validate", "/api/reservations/{id}/start")
                        .access((authentication, context) -> new AuthorizationDecision(
                                authentication.get() instanceof JwtAuthenticationToken
                                        && hasKey(context.getRequest(), serviceKey)))
                        .requestMatchers("/api/reservations", "/api/reservations/availability",
                                "/api/reservations/me", "/api/reservations/{id}",
                                "/api/reservations/{id}/cancel").authenticated()
                        .anyRequest().denyAll())
                .build();
    }

    private static HttpSecurity stateless(HttpSecurity http, JsonMapper json, Clock clock) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(bearerEntryPoint(json, clock))
                        .accessDeniedHandler((request, response, exception) -> writeError(request, response, json,
                                clock, HttpStatus.FORBIDDEN, ErrorCode.FORBIDDEN)));
    }

    private static AuthenticationEntryPoint bearerEntryPoint(JsonMapper json, Clock clock) {
        return (request, response, exception) -> {
            response.setHeader("WWW-Authenticate", "Bearer");
            writeError(request, response, json, clock, HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHENTICATED);
        };
    }

    private static boolean hasKey(HttpServletRequest request, String expected) {
        var headers = request.getHeaders("X-Service-Key");
        if (expected.isBlank() || !headers.hasMoreElements()) {
            return false;
        }
        String supplied = headers.nextElement();
        return !headers.hasMoreElements() && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean isPositiveId(String subject) {
        if (subject == null || !subject.matches("[0-9]+")) {
            return false;
        }
        try {
            return Long.parseLong(subject) > 0;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private static void writeError(HttpServletRequest request, HttpServletResponse response, JsonMapper json,
                                   Clock clock, HttpStatus status, ErrorCode code) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(), new ApiError(clock.instant(), status.value(),
                status.getReasonPhrase(), code.name(), status.getReasonPhrase(), request.getRequestURI()));
    }
}