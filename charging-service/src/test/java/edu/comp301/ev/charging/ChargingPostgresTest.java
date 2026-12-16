package edu.comp301.ev.charging;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "RUN_POSTGRES_TESTS", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "CHARGING_TO_RESERVATION_KEY=test-only",
        "spring.rabbitmq.dynamic=false",
        "charging.recovery.poll-ms=600000",
        "charging.outbox.poll-ms=600000"
})
class ChargingPostgresTest {
    @LocalServerPort int port;
    @MockitoBean JwtDecoder jwt;
    @MockitoBean ReservationClient reservation;
    @MockitoBean RabbitTemplate rabbit;
    @Autowired RestClient.Builder restClientBuilder;
    @Autowired JdbcTemplate db;
    @Autowired ChargingService service;
    @Autowired OutboxPublisher publisher;

    @Test
    void completesSessionWithOneOutboxRowAndReplaysFirstStartResponse() {
        long reservationId = Math.abs(UUID.randomUUID().getLeastSignificantBits() >>> 1);
        when(jwt.decode("owner")).thenReturn(token("owner", 10));
        when(jwt.decode("other")).thenReturn(token("other", 11));
        when(reservation.validate(reservationId, "owner")).thenReturn(grant(reservationId, null, null));
        when(reservation.start(eq(reservationId), anyLong(), eq("owner")))
                .thenAnswer(call -> grant(reservationId, call.getArgument(1), Instant.now().minusSeconds(1800)));

        var http = RestClient.create("http://127.0.0.1:" + port);
        UUID startKey = UUID.randomUUID();
        var initial = http.post().uri("/api/charging-sessions/start")
                .headers(h -> h.setBearerAuth("owner")).header("Idempotency-Key", startKey.toString())
                .body(new ChargingController.StartChargingRequest(reservationId)).retrieve().toEntity(SessionDto.class);
        assertEquals(201, initial.getStatusCode().value());
        var active = initial.getBody();
        assertNotNull(active);
        String path = "/api/charging-sessions/" + active.id();
        http.get().uri(path).headers(h -> h.setBearerAuth("other")).exchange((req, res) -> {
            assertEquals(403, res.getStatusCode().value());
            return null;
        });
        http.get().uri(path).exchange((req, res) -> {
            assertEquals(401, res.getStatusCode().value());
            return null;
        });

        UUID stopKey = UUID.randomUUID();
        doThrow(new ApiFailure(503, "DEPENDENCY_UNAVAILABLE")).doNothing()
                .when(reservation).complete(reservationId, active.id());
        var pending = service.stop(10, active.id(), stopKey);
        assertEquals(202, pending.status());
        assertEquals(0, db.queryForObject("SELECT count(*) FROM outbox_events WHERE session_id=?", Integer.class, active.id()));

        db.update("UPDATE charging_sessions SET next_attempt_at=now() - interval '1 second' WHERE id=?", active.id());
        service.recoverPending(1);
        var completed = service.stop(10, active.id(), stopKey);
        assertEquals(200, completed.status());
        assertEquals(pending.session().energyKwh(), completed.session().energyKwh());
        assertEquals(pending.session().endedAt(), completed.session().endedAt());
        assertEquals(active, service.start(10, startKey, reservationId, "owner").session());
        assertEquals(1, db.queryForObject("SELECT count(*) FROM outbox_events WHERE session_id=?", Integer.class, active.id()));

        var eventId = db.queryForObject("SELECT event_id FROM outbox_events WHERE session_id=?", UUID.class, active.id());
        doThrow(new org.springframework.amqp.AmqpConnectException(new java.io.IOException("test")))
                .when(rabbit).send(eq(OutboxPublisher.EXCHANGE), eq(OutboxPublisher.ROUTING_KEY),
                        any(org.springframework.amqp.core.Message.class),
                        any(org.springframework.amqp.rabbit.connection.CorrelationData.class));
        publisher.publishPending();
        assertEquals("PENDING", db.queryForObject("SELECT status FROM outbox_events WHERE event_id=?", String.class, eventId));

        db.update("UPDATE outbox_events SET next_attempt_at=now() - interval '1 second' WHERE event_id=?", eventId);
        doAnswer(call -> {
            org.springframework.amqp.core.Message message = call.getArgument(2);
            org.springframework.amqp.rabbit.connection.CorrelationData correlation = call.getArgument(3);
            assertEquals(eventId.toString(), message.getMessageProperties().getMessageId());
            var body = new tools.jackson.databind.json.JsonMapper().readValue(message.getBody(), ChargingSessionCompleted.class);
            assertEquals(active.id(), body.data().sessionId());
            correlation.getFuture().complete(new org.springframework.amqp.rabbit.connection.CorrelationData.Confirm(true, null));
            return null;
        }).when(rabbit).send(eq(OutboxPublisher.EXCHANGE), eq(OutboxPublisher.ROUTING_KEY),
                any(org.springframework.amqp.core.Message.class),
                any(org.springframework.amqp.rabbit.connection.CorrelationData.class));
        publisher.publishPending();
        assertEquals("PUBLISHED", db.queryForObject("SELECT status FROM outbox_events WHERE event_id=?", String.class, eventId));
    }

    @Test
    void concurrentStartsWithDifferentKeysCreateOneSession() throws Exception {
        long reservationId = UUID.randomUUID().getLeastSignificantBits() >>> 1;
        var bothValidated = new CyclicBarrier(2);
        when(reservation.validate(reservationId, "owner")).thenAnswer(call -> {
            bothValidated.await(5, TimeUnit.SECONDS);
            return grant(reservationId, null, null);
        });
        when(reservation.start(eq(reservationId), anyLong(), eq("owner")))
                .thenAnswer(call -> grant(reservationId, call.getArgument(1), Instant.now()));
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> startStatus(reservationId));
            var second = workers.submit(() -> startStatus(reservationId));
            assertEquals(Set.of(201, 409), Set.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)));
        }
        verify(reservation, times(1)).start(eq(reservationId), anyLong(), eq("owner"));
        assertEquals(1, db.queryForObject("SELECT count(*) FROM charging_sessions WHERE reservation_id=?",
                Integer.class, reservationId));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void ambiguousStartResolvesToClaimedOrAborted(boolean claimed) {
        long reservationId = UUID.randomUUID().getLeastSignificantBits() >>> 1;
        UUID key = UUID.randomUUID();
        when(reservation.validate(reservationId, "owner")).thenReturn(grant(reservationId, null, null));
        when(reservation.start(eq(reservationId), anyLong(), eq("owner")))
                .thenThrow(new ApiFailure(503, "DEPENDENCY_UNAVAILABLE"));
        var pending = service.start(10, key, reservationId, "owner");
        long id = pending.session().id();
        assertEquals(202, pending.status());
        assertEquals("STARTING", pending.session().status());
        Instant originalStart = Instant.parse("2026-12-11T10:00:00Z");
        when(reservation.resolveStart(reservationId, id)).thenReturn(claimed
                ? new ReservationClient.Resolution("CLAIMED", grant(reservationId, id, originalStart))
                : new ReservationClient.Resolution("ABORTED", null));

        db.update("UPDATE charging_sessions SET next_attempt_at=now() - interval '1 second' WHERE id=?", id);
        service.recoverPending(1);
        if (claimed) {
            var active = service.start(10, key, reservationId, "owner");
            assertEquals(201, active.status());
            assertEquals(id, active.session().id());
            assertEquals(originalStart, active.session().startedAt());
        } else {
            assertEquals("FAILED", service.getMine(10, id).status());
            var error = assertThrows(ApiFailure.class, () -> service.start(10, key, reservationId, "owner"));
            assertEquals("START_NOT_CONFIRMED", error.code);
        }
        verify(reservation, times(1)).start(reservationId, id, "owner");
    }

    private int startStatus(long reservationId) {
        try {
            return service.start(10, UUID.randomUUID(), reservationId, "owner").status();
        } catch (ApiFailure error) {
            assertEquals("SESSION_ALREADY_EXISTS", error.code);
            return error.status;
        }
    }

    private ReservationClient.Grant grant(long reservationId, Long sessionId, Instant startedAt) {
        return new ReservationClient.Grant(reservationId, 10, 1, 101, new BigDecimal("7.5000"),
                "TRY", new BigDecimal("22"), sessionId, startedAt);
    }

    private Jwt token(String value, int userId) {
        return Jwt.withTokenValue(value).header("alg", "RS256").subject(Integer.toString(userId))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).build();
    }
}
