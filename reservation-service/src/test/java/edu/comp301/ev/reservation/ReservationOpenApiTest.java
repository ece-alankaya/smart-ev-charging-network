package edu.comp301.ev.reservation;

import edu.comp301.ev.reservation.api.ChargingReservationController;
import edu.comp301.ev.reservation.api.ReservationController;
import edu.comp301.ev.reservation.application.ReservationService;
import edu.comp301.ev.reservation.config.ClockConfig;
import edu.comp301.ev.reservation.config.OpenApiConfig;
import edu.comp301.ev.reservation.config.RequestIdFilter;
import edu.comp301.ev.reservation.config.ReservationSecurityConfig;
import edu.comp301.ev.reservation.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes = ReservationOpenApiTest.DocsApplication.class,
        properties = {"reservation.security.require-credentials=false", "RESERVATION_OPENAPI_ENABLED=true"})
@AutoConfigureMockMvc
class ReservationOpenApiTest {

    @TestConfiguration(proxyBeanMethods = false)
    @EnableAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
    @Import({ReservationController.class, ChargingReservationController.class, ReservationSecurityConfig.class,
            GlobalExceptionHandler.class, ClockConfig.class, RequestIdFilter.class, OpenApiConfig.class})
    static class DocsApplication {
    }

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ReservationService reservations;

    @Test
    void servesSwaggerUiAndItsOpenApiConfiguration() throws Exception {
        mvc.perform(get("/swagger-ui.html")).andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", containsString("/swagger-ui/index.html")));
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Swagger UI")));
        mvc.perform(get("/swagger-ui/swagger-ui-bundle.js")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs/swagger-config")).andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("/v3/api-docs"));
        mvc.perform(get("/v3/api-docs.yaml")).andExpect(status().isOk())
                .andExpect(content().string(containsString("openapi:")));
    }

    @Test
    void describesAllOperationsAndTheirCredentialRequirements() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.info.version").value("v1"))
                .andExpect(jsonPath("$.paths").value(aMapWithSize(9)))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.components.securitySchemes.chargingServiceKey.name").value("X-Service-Key"))
                .andExpect(jsonPath("$.paths['/api/reservations'].post.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/reservations'].post.parameters[?(@.name == 'Idempotency-Key')].required")
                        .value(hasItems(true)))
                .andExpect(jsonPath("$.paths['/api/reservations'].post.responses['201'].headers.Location").exists())
                .andExpect(jsonPath("$.paths['/api/reservations'].post.responses['409'].content['application/json'].schema").exists())
                .andExpect(jsonPath("$.paths['/api/reservations/{id}/validate'].get.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/reservations/{id}/validate'].get.security[0].chargingServiceKey").isArray())
                .andExpect(jsonPath("$.paths['/api/reservations/{id}/start'].patch.security.length()").value(1))
                .andExpect(jsonPath("$.paths['/api/reservations/{id}/start'].patch.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/reservations/{id}/start'].patch.security[0].chargingServiceKey").isArray())
                .andExpect(jsonPath("$.paths['/api/reservations/{id}/complete'].patch.security[0].bearerAuth").doesNotExist())
                .andExpect(jsonPath("$.paths['/internal/reservations/{id}/start-resolution'].patch.security[0].chargingServiceKey")
                        .isArray())
                .andExpect(jsonPath("$.components.schemas.StartResolutionDto.properties.grant.nullable").value(true));
    }

    @Test
    void anonymousDocumentationAccessDoesNotOpenBusinessEndpoints() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
        mvc.perform(get("/api/reservations/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/reservations/201/validate")).andExpect(status().isUnauthorized());
        mvc.perform(patch("/api/reservations/201/complete")).andExpect(status().isUnauthorized());
        mvc.perform(patch("/internal/reservations/201/start-resolution")).andExpect(status().isUnauthorized());
    }
}
