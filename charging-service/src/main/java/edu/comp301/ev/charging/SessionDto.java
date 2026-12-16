package edu.comp301.ev.charging;

import java.math.BigDecimal;
import java.time.Instant;

public record SessionDto(long id, long reservationId, long userId, long stationId, long chargingPointId,
                         String status, Instant startedAt, Instant endedAt, Long durationSeconds,
                         BigDecimal energyKwh, BigDecimal pricePerKwh, String currency,
                         String failureCode, Instant createdAt) {}
