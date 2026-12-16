package edu.comp301.ev.billing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "RUN_POSTGRES_TESTS", matches = "true")
@SpringBootTest(properties = {"spring.rabbitmq.listener.simple.auto-startup=false", "spring.rabbitmq.dynamic=false"})
class BillingPostgresTest {
    @Autowired BillingService service;
    @Autowired JdbcTemplate db;
    @MockitoBean JwtDecoder jwt;

    @Test
    void deduplicatesMessagesAndConcurrentPaymentsOnPostgres() throws Exception {
        long session = UUID.randomUUID().getLeastSignificantBits() >>> 1;
        var first = event(UUID.randomUUID(), session, new BigDecimal("11.000"));
        var equivalent = event(UUID.randomUUID(), session, new BigDecimal("11"));
        var bill = service.createBillFromEvent(first);
        assertEquals(new BigDecimal("82.50"), bill.amount());
        assertEquals(bill, service.createBillFromEvent(first));
        assertEquals(bill, service.createBillFromEvent(equivalent));
        assertThrows(IllegalArgumentException.class,
                () -> service.createBillFromEvent(event(first.eventId(), session, new BigDecimal("12"))));
        assertThrows(IllegalArgumentException.class,
                () -> service.createBillFromEvent(event(UUID.randomUUID(), session, new BigDecimal("12"))));
        assertEquals(403, assertThrows(ApiFailure.class, () -> service.getMine(11, bill.id())).status);
        try (var executor = Executors.newFixedThreadPool(2)) {
            UUID key = UUID.randomUUID();
            var payment = executor.submit(() -> service.pay(10, bill.id(), key));
            var concurrent = executor.submit(() -> service.pay(10, bill.id(), UUID.randomUUID()));
            assertEquals(payment.get(), concurrent.get());
            assertEquals(payment.get(), service.pay(10, bill.id(), key));
            assertEquals("PAID", payment.get().status());
        }
        assertEquals(1, db.queryForObject("SELECT count(*) FROM payments WHERE bill_id=?", Integer.class, bill.id()));
        assertEquals(2, db.queryForObject("SELECT count(*) FROM processed_events WHERE session_id=?", Integer.class, session));
    }

    private ChargingSessionCompleted event(UUID id, long session, BigDecimal energy) {
        var started = Instant.parse("2026-12-10T14:00:00Z");
        var ended = started.plusSeconds(1800);
        return new ChargingSessionCompleted(id, "ChargingSessionCompleted", 1, ended,
                new ChargingSessionCompleted.Data(session, 201L, 10L, 1L, 101L, started, ended, 1800L, energy,
                        new BigDecimal("7.5000"), "TRY"));
    }
}
