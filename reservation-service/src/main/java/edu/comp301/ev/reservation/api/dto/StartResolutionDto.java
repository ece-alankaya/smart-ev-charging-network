package edu.comp301.ev.reservation.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(requiredProperties = {"outcome"})
public record StartResolutionDto(

        StartOutcome outcome,
        @Schema(nullable = true, schemaResolution = Schema.SchemaResolution.INLINE,
                description = "Null when the outcome is ABORTED.")
        ChargeGrantDto grant

) {
}