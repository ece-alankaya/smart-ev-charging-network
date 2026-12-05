package edu.comp301.ev.reservation;

import edu.comp301.ev.reservation.api.ChargingReservationController;
import edu.comp301.ev.reservation.api.ReservationController;
import edu.comp301.ev.reservation.application.ReservationService;
import edu.comp301.ev.reservation.config.ClockConfig;
import edu.comp301.ev.reservation.config.ReservationSecurityConfig;
import edu.comp301.ev.reservation.exception.ErrorCode;
import edu.comp301.ev.reservation.exception.ReservationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {ReservationController.class, ChargingReservationController.class},
        properties = "CHARGING_TO_RESERVATION_KEY=test-only-charging-key")
@Import({ReservationSecurityConfig.class, ClockConfig.class})
class ReservationHttpContractTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private JwtDecoder decoder;

    @MockitoBean
    private ReservationService reservations;

    @Test
    void echoesRequestIdAndGeneratesOneOnUnauthenticatedResponse() throws Exception {
        userToken();
        when(reservations.listMine(10L)).thenReturn(List.of());
        mvc.perform(get("/api/reservations/me").header("Authorization", "Bearer user").header("X-Request-Id", "client-123"))
                .andExpect(status().isOk()).andExpect(header().string("X-Request-Id", "client-123"))
                .andExpect(content().json("[]"));
        mvc.perform(get("/api/reservations/me").header("X-Request-Id", "invalid id"))
                .andExpect(status().isUnauthorized()).andExpect(header().exists("X-Request-Id"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void returnsMethodAndMediaErrorsUsingCommonContract() throws Exception {
        userToken();
        mvc.perform(put("/api/reservations").header("Authorization", "Bearer user"))
                .andExpect(status().isMethodNotAllowed()).andExpect(header().exists("Allow"))
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(post("/api/reservations").header("Authorization", "Bearer user")
                        .header("Idempotency-Key", "1f3f86fc-e2ca-4fbf-9d75-ff615efba4fa")
                        .contentType(MediaType.TEXT_PLAIN).content("text"))
                .andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void rejectsUnknownJsonPropertiesAndMalformedKeys() throws Exception {
        userToken();
        String body = """
                {"chargingPointId": 101, "startTime": "2030-01-01T00:00:00Z",
                 "endTime": "2030-01-01T00:30:00Z", "unknown": true}
                """;
        mvc.perform(post("/api/reservations").header("Authorization", "Bearer user")
                        .header("Idempotency-Key", "1f3f86fc-e2ca-4fbf-9d75-ff615efba4fa")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(post("/api/reservations").header("Authorization", "Bearer user")
                        .header("Idempotency-Key", "not-a-uuid").contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void requiresBothCredentialsForValidate() throws Exception {
        userToken();
        mvc.perform(get("/api/reservations/201/validate").header("Authorization", "Bearer user"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/reservations/201/validate").header("X-Service-Key", "test-only-charging-key"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/reservations/201/validate").header("Authorization", "Bearer user")
                        .header("X-Service-Key", "test-only-charging-key"))
                .andExpect(status().isOk());
    }

    @Test
    void serviceOnlyEndpointsAcceptNoBearerAndRejectDuplicateKeys() throws Exception {
        when(decoder.decode("expired")).thenThrow(new BadJwtException("expired"));
        String body = "{\"chargingSessionId\":301}";
        mvc.perform(patch("/api/reservations/201/complete").header("Authorization", "Bearer expired")
                        .header("X-Service-Key", "test-only-charging-key")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        mvc.perform(patch("/internal/reservations/201/start-resolution")
                        .header("X-Service-Key", "test-only-charging-key", "test-only-charging-key")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void mapsTemporaryDatabaseLockFailureTo503() throws Exception {
        when(reservations.resolveStart(201L, 301L)).thenThrow(new CannotAcquireLockException("test failure"));
        mvc.perform(patch("/internal/reservations/201/start-resolution")
                        .header("X-Service-Key", "test-only-charging-key")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"chargingSessionId\":301}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("DEPENDENCY_UNAVAILABLE"))
                .andExpect(header().exists("X-Request-Id"));
    }

    @Test
    void rejectsMalformedAvailabilityTimeBeforeCallingApplication() throws Exception {
        userToken();
        mvc.perform(get("/api/reservations/availability").header("Authorization", "Bearer user")
                        .param("chargingPointId", "101")
                        .param("startTime", "not-a-time")
                        .param("endTime", "2030-01-01T00:30:00Z"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.path").value("/api/reservations/availability"));
        verifyNoInteractions(reservations);
    }

    @Test
    void preservesReservationNotFoundStatusAndCommonBody() throws Exception {
        userToken();
        when(reservations.getMine(10L, 999L))
                .thenThrow(new ReservationException(ErrorCode.NOT_FOUND, "Reservation not found."));

        mvc.perform(get("/api/reservations/999").header("Authorization", "Bearer user")
                        .header("X-Request-Id", "stage18-not-found"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("X-Request-Id", "stage18-not-found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.path").value("/api/reservations/999"));
    }

    private void userToken() {
        Jwt jwt = Jwt.withTokenValue("user").header("alg", "RS256").subject("10").build();
        when(decoder.decode("user")).thenReturn(jwt);
    }
}
