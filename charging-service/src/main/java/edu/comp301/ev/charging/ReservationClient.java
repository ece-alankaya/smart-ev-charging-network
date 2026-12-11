package edu.comp301.ev.charging;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.json.JsonMapper;

@Component
class ReservationClient {
    private final RestClient client;
    private final JsonMapper json;

    ReservationClient(RestClient.Builder builder, JsonMapper json,
                      @Value("${reservation.url}") String url,
                      @Value("${reservation.service-key}") String key) {
        if (key.isBlank()) {
            throw new IllegalArgumentException("CHARGING_TO_RESERVATION_KEY is required");
        }
        this.json = json;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(500)).build());
        factory.setReadTimeout(Duration.ofSeconds(2));
        client = builder.baseUrl(url).requestFactory(factory).defaultHeader("X-Service-Key", key)
                .requestInterceptor((req, body, chain) -> {
                    String requestId = MDC.get("requestId");
                    if (requestId != null) {
                        req.getHeaders().set("X-Request-Id", requestId);
                    }
                    return chain.execute(req, body);
                }).build();
    }

    Grant validate(long reservationId, String token) {
        return invoke(() -> client.get().uri("/api/reservations/{id}/validate", reservationId)
                .headers(headers -> headers.setBearerAuth(token)).retrieve().body(Grant.class));
    }

    Grant start(long reservationId, long sessionId, String token) {
        return invoke(() -> client.patch().uri("/api/reservations/{id}/start", reservationId)
                .headers(headers -> headers.setBearerAuth(token)).body(Map.of("chargingSessionId", sessionId))
                .retrieve().body(Grant.class));
    }

    void complete(long reservationId, long sessionId) {
        invoke(() -> client.patch().uri("/api/reservations/{id}/complete", reservationId)
                .body(Map.of("chargingSessionId", sessionId)).retrieve().toBodilessEntity());
    }

    Resolution resolveStart(long reservationId, long sessionId) {
        return invoke(() -> client.patch().uri("/internal/reservations/{id}/start-resolution", reservationId)
                .body(Map.of("chargingSessionId", sessionId)).retrieve().body(Resolution.class));
    }

    private <T> T invoke(java.util.function.Supplier<T> call) {
        try {
            T result = call.get();
            if (result != null) {
                return result;
            }
        } catch (RestClientResponseException error) {
            int status = error.getStatusCode().value();
            if (status == 403 || status == 404 || status == 409) {
                throw new ApiFailure(status, errorCode(error, status));
            }
        } catch (RestClientException ignored) {
            // An unavailable dependency or an unreadable reply leaves the result uncertain.
        }
        throw new ApiFailure(503, "DEPENDENCY_UNAVAILABLE");
    }

    private String errorCode(RestClientResponseException error, int status) {
        try {
            String code = json.readTree(error.getResponseBodyAsByteArray()).path("code").asString("");
            if (code.matches("[A-Z_]{1,80}")) {
                return code;
            }
        } catch (tools.jackson.core.JacksonException ignored) {
            // Use the status fallback when the response has no API error body.
        }
        return switch (status) {
            case 403 -> "FORBIDDEN";
            case 404 -> "NOT_FOUND";
            default -> "INVALID_RESERVATION_STATE";
        };
    }

    record Grant(long reservationId, long userId, long stationId, long chargingPointId,
                 BigDecimal pricePerKwh, String currency, BigDecimal powerKw,
                 Long chargingSessionId, Instant chargingStartedAt) {}
    record Resolution(String outcome, Grant grant) {}
}
