package edu.comp301.ev.reservation.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.Instant;

@Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record CreateReservationRequest(

        @NotNull
        @Positive
        Long chargingPointId,

        @NotNull
        Instant startTime,

        @NotNull
        Instant endTime

) {
}