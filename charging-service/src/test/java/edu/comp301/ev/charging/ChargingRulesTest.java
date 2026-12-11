package edu.comp301.ev.charging;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class ChargingRulesTest {
    @Test
    void measuresWholeSecondsAtThePointPowerAndRoundsToThreePlaces() {
        assertEquals(new BigDecimal("11.000"), ChargingService.energy(new BigDecimal("22"), 1800));
        assertEquals(new BigDecimal("0.006"), ChargingService.energy(new BigDecimal("22"), 1));
        assertEquals(new BigDecimal("0.000"), ChargingService.energy(new BigDecimal("22"), 0));
    }

    @Test
    void eventPreservesTheMeasurementAndTheReservationPrice() {
        Instant start = Instant.parse("2026-12-10T14:00:00Z");
        Instant end = start.plusSeconds(1800);
        var session = new SessionDto(301, 201, 10, 1, 101, "COMPLETED", start, end, 1800L,
                new BigDecimal("11.000"), new BigDecimal("7.5000"), "TRY", null, start);
        var event = ChargingSessionCompleted.from(session, end.plusSeconds(5));
        assertNotNull(event.eventId());
        assertEquals(1, event.schemaVersion());
        assertEquals(end.plusSeconds(5), event.occurredAt());
        assertEquals(end, event.data().endedAt());
        assertEquals(session.pricePerKwh(), event.data().pricePerKwh());
    }

    @Test
    void rejectsNonCanonicalIdempotencyKeys() {
        ApiFailure failure = assertThrows(ApiFailure.class, () -> ApiFailure.key("1-1-1-1-1"));
        assertEquals(400, failure.status);
    }
}
