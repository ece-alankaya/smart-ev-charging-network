package edu.comp301.ev.reservation.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import edu.comp301.ev.reservation.domain.ReservationStatus;

import java.math.BigDecimal;
import java.time.Instant;

@Schema(requiredProperties = {"id", "userId", "stationId", "chargingPointId", "startTime", "endTime", "status", "pricePerKwh", "currency", "createdAt", "updatedAt"})
public record ReservationDto(

        Long id,
        Long userId,
        Long stationId,
        Long chargingPointId,
        Instant startTime,
        Instant endTime,
        ReservationStatus status,
        BigDecimal pricePerKwh,
        String currency,
        Instant createdAt,
        Instant updatedAt

) {
}