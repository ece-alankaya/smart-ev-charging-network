package edu.comp301.ev.reservation.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import edu.comp301.ev.reservation.domain.ReservationStatus;

import java.math.BigDecimal;
import java.time.Instant;

@Schema(requiredProperties = {"reservationId", "userId", "stationId", "chargingPointId", "startTime", "endTime", "pricePerKwh", "currency", "powerKw", "status"})
public record ChargeGrantDto(

        Long reservationId,
        Long userId,
        Long stationId,
        Long chargingPointId,
        Instant startTime,
        Instant endTime,
        BigDecimal pricePerKwh,
        String currency,
        BigDecimal powerKw,
        ReservationStatus status,
        @Schema(nullable = true, description = "Null before the reservation is claimed.")
        Long chargingSessionId,
        @Schema(nullable = true, description = "Null before charging starts.")
        Instant chargingStartedAt

) {
}