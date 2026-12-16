package edu.comp301.ev.reservation.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Map;

@Configuration
public class OpenApiConfig {

    public static final String BEARER_AUTH = "bearerAuth";
    public static final String CHARGING_KEY = "chargingServiceKey";
    public static final String RESPONSE_REF = "#/components/responses/";

    @Bean
    OpenAPI reservationOpenApi() {
        return new OpenAPI()
                .info(new Info().title("COMP301 Smart EV Charging Network — Reservation API")
                        .version("v1")
                        .description("Charging-point availability, reservation lifecycle and Charging Service transitions. "
                                + "Charging operations are internal and must not be published by the Gateway. "
                                + "Times are UTC and reservation windows use [startTime, endTime)."))
                .components(new Components()
                        .addSecuritySchemes(BEARER_AUTH, new SecurityScheme().type(SecurityScheme.Type.HTTP)
                                .scheme("bearer").bearerFormat("JWT").description("User JWT issued by the API Gateway."))
                        .addSecuritySchemes(CHARGING_KEY, new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER).name("X-Service-Key")
                                .description("Charging → Reservation service credential."))
                        .addResponses("InvalidRequest", error("Invalid request", 400, "INVALID_REQUEST"))
                        .addResponses("Unauthenticated", error("Missing or invalid credential", 401, "UNAUTHENTICATED"))
                        .addResponses("Forbidden", error("Missing service permission or resource ownership", 403, "FORBIDDEN"))
                        .addResponses("NotFound", error("Reservation or charging point not found", 404, "NOT_FOUND"))
                        .addResponses("UnsupportedMediaType", error("Unsupported request content type", 415, "INVALID_REQUEST"))
                        .addResponses("DependencyUnavailable", error("Dependency temporarily unavailable", 503, "DEPENDENCY_UNAVAILABLE"))
                        .addResponses("InternalError", error("Unexpected internal error", 500, "INTERNAL_ERROR")));
    }

    @Bean
    OpenApiCustomizer reservationContract() {
        return api -> {
            SecurityRequirement chargingOnly = new SecurityRequirement().addList(CHARGING_KEY);
            // Schemes within one requirement are ANDed. Separate requirements would permit either credential.
            SecurityRequirement chargingWithUser = new SecurityRequirement().addList(CHARGING_KEY).addList(BEARER_AUTH);
            api.getPaths().forEach((path, item) -> item.readOperations().forEach(operation -> {
                switch (path) {
                    case "/api/reservations/{id}/validate", "/api/reservations/{id}/start" ->
                            operation.setSecurity(List.of(chargingWithUser));
                    case "/api/reservations/{id}/complete", "/internal/reservations/{id}/start-resolution" ->
                            operation.setSecurity(List.of(chargingOnly));
                    default -> operation.setSecurity(List.of(new SecurityRequirement().addList(BEARER_AUTH)));
                }
                addResponseHeaders(operation);
            }));
        };
    }

    private static void addResponseHeaders(Operation operation) {
        operation.getResponses().values().stream().filter(response -> response.get$ref() == null)
                .forEach(response -> response.addHeaderObject(RequestIdFilter.HEADER, requestId()));
    }

    private static Header requestId() {
        return new Header().description("Correlation ID returned for this request.").schema(new StringSchema());
    }

    private static ApiResponse error(String description, int status, String code) {
        return new ApiResponse().description(description)
                .addHeaderObject(RequestIdFilter.HEADER, requestId())
                .content(new Content().addMediaType("application/json", new MediaType()
                        .schema(new Schema<>().$ref("#/components/schemas/ApiError"))
                        .example(Map.of("timestamp", "2026-12-10T14:00:00Z", "status", status,
                                "error", org.springframework.http.HttpStatus.valueOf(status).getReasonPhrase(),
                                "code", code, "message", description, "path", "/api/reservations/201"))));
    }
}
