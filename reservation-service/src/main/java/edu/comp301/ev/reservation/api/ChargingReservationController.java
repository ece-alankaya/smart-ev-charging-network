package edu.comp301.ev.reservation.api;

import edu.comp301.ev.reservation.api.dto.ChargeGrantDto;
import edu.comp301.ev.reservation.api.dto.ReservationDto;
import edu.comp301.ev.reservation.api.dto.ReservationSessionRequest;
import edu.comp301.ev.reservation.api.dto.StartResolutionDto;
import edu.comp301.ev.reservation.application.ReservationService;
import edu.comp301.ev.reservation.exception.ApiError;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import static edu.comp301.ev.reservation.config.OpenApiConfig.RESPONSE_REF;

@Tag(name = "Charging integration (internal)")
@RestController
public class ChargingReservationController {

    private final ReservationService service;

    public ChargingReservationController(ReservationService service) {
        this.service = service;
    }

    @Operation(summary = "Validate a charging start",
            description = "Internal Charging Service preflight. Requires the service key and the reservation owner's JWT. Does not claim the reservation.", responses = {
        @ApiResponse(responseCode = "200", description = "Request succeeded",
                content = @Content(mediaType = "application/json", schema = @Schema(implementation = ChargeGrantDto.class))),
        @ApiResponse(responseCode = "400", ref = RESPONSE_REF + "InvalidRequest"),
        @ApiResponse(responseCode = "401", ref = RESPONSE_REF + "Unauthenticated"),
        @ApiResponse(responseCode = "403", ref = RESPONSE_REF + "Forbidden"),
        @ApiResponse(responseCode = "404", ref = RESPONSE_REF + "NotFound"),
        @ApiResponse(responseCode = "409", description = "INVALID_RESERVATION_STATE, OUTSIDE_RESERVATION_WINDOW or POINT_IN_USE",
                content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "503", ref = RESPONSE_REF + "DependencyUnavailable"),
        @ApiResponse(responseCode = "500", ref = RESPONSE_REF + "InternalError")
    })
    @GetMapping("/api/reservations/{id}/validate")
    public ChargeGrantDto validate(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, @PathVariable @Positive Long id) {
        return service.validateForCharging(Long.valueOf(jwt.getSubject()), id);
    }

    @Operation(summary = "Claim a reservation for charging",
            description = "Internal Charging Service operation. Requires the service key and owner's JWT. Starts charging within the reservation window or replays the active grant for the same session.", responses = {
        @ApiResponse(responseCode = "200", description = "Request succeeded",
                content = @Content(mediaType = "application/json", schema = @Schema(implementation = ChargeGrantDto.class))),
        @ApiResponse(responseCode = "400", ref = RESPONSE_REF + "InvalidRequest"),
        @ApiResponse(responseCode = "401", ref = RESPONSE_REF + "Unauthenticated"),
        @ApiResponse(responseCode = "403", ref = RESPONSE_REF + "Forbidden"),
        @ApiResponse(responseCode = "404", ref = RESPONSE_REF + "NotFound"),
        @ApiResponse(responseCode = "409", description = "INVALID_RESERVATION_STATE, OUTSIDE_RESERVATION_WINDOW, POINT_IN_USE, SESSION_MISMATCH or START_ABORTED",
                content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "415", ref = RESPONSE_REF + "UnsupportedMediaType"),
        @ApiResponse(responseCode = "503", ref = RESPONSE_REF + "DependencyUnavailable"),
        @ApiResponse(responseCode = "500", ref = RESPONSE_REF + "InternalError")
    })
    @PatchMapping("/api/reservations/{id}/start")
    public ChargeGrantDto start(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, @PathVariable @Positive Long id,
                                @Valid @RequestBody ReservationSessionRequest request) {
        return service.startCharging(Long.valueOf(jwt.getSubject()), id, request.chargingSessionId());
    }

    @Operation(summary = "Complete a charging reservation",
            description = "Internal Charging Service operation. Completes the matching active session or returns the already completed reservation for that session.", responses = {
        @ApiResponse(responseCode = "200", description = "Request succeeded",
                content = @Content(mediaType = "application/json", schema = @Schema(implementation = ReservationDto.class))),
        @ApiResponse(responseCode = "400", ref = RESPONSE_REF + "InvalidRequest"),
        @ApiResponse(responseCode = "401", ref = RESPONSE_REF + "Unauthenticated"),
        @ApiResponse(responseCode = "404", ref = RESPONSE_REF + "NotFound"),
        @ApiResponse(responseCode = "409", description = "INVALID_RESERVATION_STATE or SESSION_MISMATCH",
                content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "415", ref = RESPONSE_REF + "UnsupportedMediaType"),
        @ApiResponse(responseCode = "503", ref = RESPONSE_REF + "DependencyUnavailable"),
        @ApiResponse(responseCode = "500", ref = RESPONSE_REF + "InternalError")
    })
    @PatchMapping("/api/reservations/{id}/complete")
    public ReservationDto complete(@PathVariable @Positive Long id,
                                    @Valid @RequestBody ReservationSessionRequest request) {
        return service.completeCharging(id, request.chargingSessionId());
    }

    @Operation(summary = "Resolve an uncertain charging start",
            description = "Internal Charging Service recovery. Returns CLAIMED and the grant for a matching session, or records ABORTED and returns a null grant.", responses = {
        @ApiResponse(responseCode = "200", description = "Request succeeded",
                content = @Content(mediaType = "application/json", schema = @Schema(implementation = StartResolutionDto.class))),
        @ApiResponse(responseCode = "400", ref = RESPONSE_REF + "InvalidRequest"),
        @ApiResponse(responseCode = "401", ref = RESPONSE_REF + "Unauthenticated"),
        @ApiResponse(responseCode = "404", ref = RESPONSE_REF + "NotFound"),
        @ApiResponse(responseCode = "415", ref = RESPONSE_REF + "UnsupportedMediaType"),
        @ApiResponse(responseCode = "503", ref = RESPONSE_REF + "DependencyUnavailable"),
        @ApiResponse(responseCode = "500", ref = RESPONSE_REF + "InternalError")
    })
    @PatchMapping("/internal/reservations/{id}/start-resolution")
    public StartResolutionDto resolve(@PathVariable @Positive Long id,
                                       @Valid @RequestBody ReservationSessionRequest request) {
        return service.resolveStart(id, request.chargingSessionId());
    }
}