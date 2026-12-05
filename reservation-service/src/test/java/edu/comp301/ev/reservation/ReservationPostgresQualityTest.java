package edu.comp301.ev.reservation;

import edu.comp301.ev.reservation.api.dto.CreateReservationRequest;
import edu.comp301.ev.reservation.application.ReservationExpirationJob;
import edu.comp301.ev.reservation.application.ReservationService;
import edu.comp301.ev.reservation.client.StationClient;
import edu.comp301.ev.reservation.client.dto.ConnectorType;
import edu.comp301.ev.reservation.client.dto.PointDto;
import edu.comp301.ev.reservation.client.dto.PointStatus;
import edu.comp301.ev.reservation.exception.ErrorCode;
import edu.comp301.ev.reservation.exception.ReservationException;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "reservation.security.require-credentials=false",
        "CHARGING_TO_RESERVATION_KEY=stage18-test-fixture",
        "reservation.expiration.delay-ms=3600000"
})
@AutoConfigureMockMvc
@Import(ReservationPostgresQualityTest.FixedClockConfig.class)
@Transactional
class ReservationPostgresQualityTest {

    private static final Instant NOW = Instant.parse("2000-01-01T10:00:00Z");
    private static final long POINT = 9_180_001L;
    private static final long OWNER = 9_180_010L;
    private static final String KEY = "stage18-test-fixture";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate database;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private ReservationExpirationJob expirationJob;
    @Autowired
    private ReservationService reservations;
    @MockitoBean
    private StationClient station;
    @MockitoBean
    private JwtDecoder decoder;

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock qualityTestClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Test
    void createsListsAndCancelsOnlyForTheOwner() throws Exception {
        tokens();
        when(station.getPoint(POINT)).thenReturn(point(POINT, "22.00"));

        String first = create(POINT, NOW.plusSeconds(60), NOW.plusSeconds(120),
                "d5472004-a486-43ff-9d7f-e8dfcdd62e11");
        String second = create(POINT, NOW.plusSeconds(120), NOW.plusSeconds(180),
                "5fac9523-8679-4526-8fef-34c895e66719");

        database.update("UPDATE reservations SET created_at = ? WHERE user_id = ?", at(NOW), OWNER);
        entityManager.clear();

        mvc.perform(get("/api/reservations/me").header("Authorization", "Bearer owner"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id(second)))
                .andExpect(jsonPath("$[1].id").value(id(first)));
        mvc.perform(get("/api/reservations/me").header("Authorization", "Bearer foreign-admin"))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get(first).header("Authorization", "Bearer foreign-admin"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(patch(first + "/cancel").header("Authorization", "Bearer foreign-admin"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(patch(first + "/cancel").header("Authorization", "Bearer owner"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(patch(first + "/cancel").header("Authorization", "Bearer owner"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void validatesStartsCompletesAndResolvesTheSameChargingSession() throws Exception {
        tokens();
        long id = insert(POINT, NOW, NOW.plusSeconds(300), "CONFIRMED");
        String reservation = "/api/reservations/" + id;
        String request = "{\"chargingSessionId\":301}";

        mvc.perform(get(reservation + "/validate").header("Authorization", "Bearer owner")
                        .header("X-Service-Key", KEY))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
        mvc.perform(patch(reservation + "/start").header("Authorization", "Bearer owner")
                        .header("X-Service-Key", "wrong-test-key")
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(patch(reservation + "/start").header("Authorization", "Bearer owner")
                        .header("X-Service-Key", KEY).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_USE"))
                .andExpect(jsonPath("$.chargingStartedAt").value(NOW.toString()));
        mvc.perform(patch(reservation + "/complete").header("X-Service-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"chargingSessionId\":302}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SESSION_MISMATCH"));
        mvc.perform(patch(reservation + "/complete").header("X-Service-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
        mvc.perform(patch("/internal/reservations/" + id + "/start-resolution").header("X-Service-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("CLAIMED"))
                .andExpect(jsonPath("$.grant.chargingSessionId").value(301));
    }

    @Test
    void postgresRejectsOverlappingActiveWindowsByName() {
        insert(POINT, NOW, NOW.plusSeconds(120), "CONFIRMED");
        assertConstraint(() -> insert(POINT, NOW.plusSeconds(60), NOW.plusSeconds(180), "CONFIRMED"),
                "23P01", "ex_reservation_overlap");
    }

    @Test
    void postgresRejectsTwoInUseRowsEvenForAdjacentWindows() {
        insert(POINT, NOW, NOW.plusSeconds(120), "IN_USE");
        assertConstraint(() -> insert(POINT, NOW.plusSeconds(120), NOW.plusSeconds(180), "IN_USE"),
                "23505", "uq_reservations_point_in_use");
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void constraintFailureRollsBackTheIdempotencyClaimAndReservation() {
        long pointId = POINT + 500;
        UUID key = UUID.fromString("44fc3a39-d22b-4ea3-8150-da196ddb2971");
        when(station.getPoint(pointId)).thenReturn(point(pointId, "0"));
        var request = new CreateReservationRequest(pointId, NOW.plusSeconds(60), NOW.plusSeconds(120));

        assertConstraint(() -> reservations.createReservation(OWNER, key, request), "23514", "chk_reservation_power");
        assertThat(database.queryForObject("SELECT count(*) FROM reservations WHERE charging_point_id = ?",
                Long.class, pointId)).isZero();
        assertThat(database.queryForObject("SELECT count(*) FROM idempotency_records WHERE idempotency_key = ?",
                Long.class, key)).isZero();
        assertThat(database.queryForObject("SELECT count(*) FROM point_reservation_locks WHERE charging_point_id = ?",
                Long.class, pointId)).isZero();
    }

    @Test
    void jobProcessesOneHundredDueRowsPerRunAndKeepsInUseRows() {
        database.update("""
                INSERT INTO reservations (user_id, station_id, charging_point_id, start_time, end_time,
                                          status, price_per_kwh, currency, power_kw)
                SELECT ?, 1, CAST(? AS bigint) + n, ?, ?, 'CONFIRMED', 7.5, 'TRY', 22
                FROM generate_series(0, 100) AS n
                """, OWNER, POINT, at(NOW.minusSeconds(60)), at(NOW));
        long active = insert(POINT + 101, NOW.minusSeconds(120), NOW, "IN_USE");
        long future = insert(POINT + 102, NOW, NOW.plusSeconds(60), "CONFIRMED");

        expirationJob.expire();
        assertThat(expiredFixtureCount()).isEqualTo(100L);
        expirationJob.expire();
        assertThat(expiredFixtureCount()).isEqualTo(101L);
        assertThat(statusOf(active)).isEqualTo("IN_USE");
        assertThat(statusOf(future)).isEqualTo("CONFIRMED");
    }

    @Test
    void endedInUseSlotStillBlocksNewReservationAndAnotherChargingStart() {
        insert(POINT, NOW.minusSeconds(60), NOW, "IN_USE");
        long waiting = insert(POINT, NOW, NOW.plusSeconds(60), "CONFIRMED");
        when(station.getPoint(POINT)).thenReturn(point(POINT, "22"));

        assertCode(() -> reservations.createReservation(OWNER,
                UUID.fromString("7b6e622f-836d-43f2-86f9-43bf88b63db8"),
                new CreateReservationRequest(POINT, NOW.plusSeconds(60), NOW.plusSeconds(120))),
                ErrorCode.POINT_IN_USE);
        assertCode(() -> reservations.startCharging(OWNER, waiting, 302L), ErrorCode.POINT_IN_USE);
    }

    private static void assertCode(Runnable operation, ErrorCode code) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(ReservationException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }

    private long expiredFixtureCount() {
        return database.queryForObject("""
                SELECT count(*) FROM reservations
                WHERE user_id = ? AND charging_point_id BETWEEN ? AND ?
                  AND status = 'EXPIRED' AND version = 1 AND updated_at = ?
                """, Long.class, OWNER, POINT, POINT + 100, at(NOW));
    }

    private String statusOf(long id) {
        return database.queryForObject("SELECT status FROM reservations WHERE id = ?", String.class, id);
    }

    private long insert(long pointId, Instant start, Instant end, String status) {
        return database.queryForObject("""
                INSERT INTO reservations (user_id, station_id, charging_point_id, start_time, end_time,
                                          status, price_per_kwh, currency, power_kw)
                VALUES (?, 1, ?, ?, ?, ?, 7.5, 'TRY', 22) RETURNING id
                """, Long.class, OWNER, pointId, at(start), at(end), status);
    }

    private String create(long pointId, Instant start, Instant end, String key) throws Exception {
        String response = mvc.perform(post("/api/reservations").header("Authorization", "Bearer owner")
                        .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"chargingPointId":%d,"startTime":"%s","endTime":"%s"}
                                """.formatted(pointId, start, end)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.stationId").value(1))
                .andExpect(jsonPath("$.pricePerKwh").value(7.5))
                .andReturn().getResponse().getHeader("Location");
        assertThat(response).startsWith("/api/reservations/");
        return response;
    }

    private void tokens() {
        when(decoder.decode("owner")).thenReturn(token("owner", OWNER, "USER"));
        when(decoder.decode("foreign-admin")).thenReturn(token("foreign-admin", OWNER + 1, "ADMIN"));
    }

    private static Jwt token(String value, long owner, String role) {
        return Jwt.withTokenValue(value).header("alg", "RS256").subject(Long.toString(owner)).claim("role", role).build();
    }

    private static long id(String location) {
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }

    private static OffsetDateTime at(Instant time) {
        return time.atOffset(ZoneOffset.UTC);
    }

    private static PointDto point(long id, String power) {
        return new PointDto(id, 1L, ConnectorType.TYPE_2, new BigDecimal(power), PointStatus.AVAILABLE,
                true, new BigDecimal("7.50"), "TRY");
    }

    private static void assertConstraint(Runnable action, String sqlState, String constraint) {
        assertThatThrownBy(action::run).isInstanceOf(DataIntegrityViolationException.class)
                .hasRootCauseInstanceOf(PSQLException.class)
                .rootCause().isInstanceOfSatisfying(PSQLException.class, cause -> {
                    assertThat(cause.getSQLState()).isEqualTo(sqlState);
                    assertThat(cause.getServerErrorMessage().getConstraint()).isEqualTo(constraint);
                });
    }
}
