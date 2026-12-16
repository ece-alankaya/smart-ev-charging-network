package edu.comp301.ev.reservation.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(requiredProperties = {"chargingPointId", "startTime", "endTime", "available"})
public record AvailabilityDto(

        Long chargingPointId,
        Instant startTime,
        Instant endTime,
        Boolean available,
        @Schema(nullable = true, description = "Null when the slot is available.")
        AvailabilityReason reason

) {
}