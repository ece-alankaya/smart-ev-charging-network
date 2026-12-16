package edu.comp301.ev.reservation.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

@Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record ReservationSessionRequest(

        @NotNull
        @Positive
        Long chargingSessionId

) {
}