package edu.comp301.ev.charging;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

record ChargingSessionCompleted(UUID eventId, String eventType, int schemaVersion, Instant occurredAt, Data data) {
    static ChargingSessionCompleted from(SessionDto session, Instant now) {
        Instant occurred = now.isBefore(session.endedAt()) ? session.endedAt() : now;
        return new ChargingSessionCompleted(UUID.randomUUID(), "ChargingSessionCompleted", 1, occurred,
                new Data(session.id(), session.reservationId(), session.userId(), session.stationId(),
                        session.chargingPointId(), session.startedAt(), session.endedAt(), session.durationSeconds(),
                        session.energyKwh(), session.pricePerKwh(), session.currency()));
    }

    record Data(long sessionId, long reservationId, long userId, long stationId, long chargingPointId,
                Instant startedAt, Instant endedAt, long durationSeconds, BigDecimal energyKwh,
                BigDecimal pricePerKwh, String currency) {}
}
