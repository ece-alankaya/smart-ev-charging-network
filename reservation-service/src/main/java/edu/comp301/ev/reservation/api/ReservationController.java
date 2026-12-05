package edu.comp301.ev.reservation.api;

import edu.comp301.ev.reservation.api.dto.AvailabilityDto;
import edu.comp301.ev.reservation.api.dto.CreateReservationRequest;
import edu.comp301.ev.reservation.api.dto.ReservationDto;
import edu.comp301.ev.reservation.application.ReservationService;
import edu.comp301.ev.reservation.exception.ApiError;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static edu.comp301.ev.reservation.config.OpenApiConfig.RESPONSE_REF;

@Tag(name = "Reservations")
@RestController
@RequestMapping("/api/reservations")
public class ReservationController {

    private final ReservationService service;

    public ReservationController(ReservationService service) {
        this.service = service;
    }

    @Operation(summary = "Check charging-point availability",
            description = "Checks technical status, active charging and overlapping reservations, in that order. A rejected slot has a reason.", responses = {
        @ApiResponse(responseCode = "200", description = "Request succeeded",
                content = @Content(mediaType = "application/json", schema = @Schema(implementation = AvailabilityDto.class))),
        @ApiResponse(responseCode = "400", ref = RESPONSE_REF + "InvalidRequest"),
        @ApiResponse(responseCode = "401", ref = RESPONSE_REF + "Unauthenticated"),
        @ApiResponse(responseCode = "404", ref = RESPONSE_REF + "NotFound"),
        @ApiResponse(responseCode = "503", ref = RESPONSE_REF + "DependencyUnavailable"),
        @ApiResponse(responseCode = "500", ref = RESPONSE_REF + "InternalError")
    })
    @GetMapping("/availability")
    public AvailabilityDto availability(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                        @RequestParam @Positive Long chargingPointId,
                                        @RequestParam Instant startTime, @RequestParam Instant endTime) {
        return service.checkAvailability(Long.valueOf(jwt.getSubject()), chargingPointId, startTime, endTime);
    }

    @Operation(summary = "Create a reservation",
            description = "Reserves an available point for the requested UTC slot. A repeated successful request with the same key and input returns the original reservation and Location.", responses = {
        @ApiResponse(responseCode = "201", description = "Reservation confirmed or successful response replayed",
                headers = @Header(name = "Location", description = "URI of the reservation",
                        schema = @Schema(type = "string")),
                content = @Content(mediaType = "application/json", schema = @Schema(implementation = ReservationDto.class))),
        @ApiResponse(responseCode = "400", ref = RESPONSE_REF + "InvalidRequest"),
        @ApiResponse(responseCode = "401", ref = RESPONSE_REF + "Unauthenticated"),
        @ApiResponse(responseCode = "404", ref = RESPONSE_REF + "NotFound"),
        @ApiResponse(responseCode = "409", description = "POINT_UNAVAILABLE, POINT_IN_USE, RESERVATION_OVERLAP or IDEMPOTENCY_KEY_REUSED",
                content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "415", ref = RESPONSE_REF + "UnsupportedMediaType"),
        @ApiResponse(responseCode = "503", ref = RESPONSE_REF + "DependencyUnavailable"),
        @ApiResponse(responseCode = "500", ref = RESPONSE_REF + "InternalError")
    })
    @PostMapping
    public ResponseEntity<ReservationDto> create(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                                  @Parameter(description = "UUID unique to the user and the create operation", required = true,
                                                          schema = @Schema(type = "string", format = "uuid"))
                                                  @RequestHeader("Idempotency-Key") UUID key,
                                                  @Valid @RequestBody CreateReservationRequest request) {
        ReservationDto result = service.createReservation(Long.valueOf(jwt.getSubject()), key, request);
        return ResponseEntity.created(URI.create("/api/reservations/" + result.id())).body(result);
    }

    @Operation(summary = "List my reservations",
            description = "Returns the authenticated user's history, newest first.", responses = {
        @ApiResponse(responseCode = "200", description = "Request succeeded",
                content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = ReservationDto.class)))),
        @ApiResponse(responseCode = "401", ref = RESPONSE_REF + "Unauthenticated"),
        @ApiResponse(responseCode = "503", ref = RESPONSE_REF + "DependencyUnavailable"),
        @ApiResponse(responseCode = "500", ref = RESPONSE_REF + "InternalError")
    })
    @GetMapping("/me")
    public List<ReservationDto> list(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {
        return service.listMine(Long.valueOf(jwt.getSubject()));
    }

    @Operation(summary = "Get my reservation",
            description = "Returns a reservation owned by the authenticated user.", responses = {
        @ApiResponse(responseCode = "200", description = "Request succeeded",
                content = @Content(mediaType = "application/json", schema = @Schema(implementation = ReservationDto.class))),
        @ApiResponse(responseCode = "400", ref = RESPONSE_REF + "InvalidRequest"),
        @ApiResponse(responseCode = "401", ref = RESPONSE_REF + "Unauthenticated"),
        @ApiResponse(responseCode = "403", ref = RESPONSE_REF + "Forbidden"),
        @ApiResponse(responseCode = "404", ref = RESPONSE_REF + "NotFound"),
        @ApiResponse(responseCode = "503", ref = RESPONSE_REF + "DependencyUnavailable"),
        @ApiResponse(responseCode = "500", ref = RESPONSE_REF + "InternalError")
    })
    @GetMapping("/{id}")
    public ReservationDto get(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, @PathVariable @Positive Long id) {
        return service.getMine(Long.valueOf(jwt.getSubject()), id);
    }

    @Operation(summary = "Cancel my reservation",
            description = "Cancels a confirmed reservation before its slot ends. Repeating a successful cancellation returns the cancelled reservation.", responses = {
        @ApiResponse(responseCode = "200", description = "Request succeeded",
                content = @Content(mediaType = "application/json", schema = @Schema(implementation = ReservationDto.class))),
        @ApiResponse(responseCode = "400", ref = RESPONSE_REF + "InvalidRequest"),
        @ApiResponse(responseCode = "401", ref = RESPONSE_REF + "Unauthenticated"),
        @ApiResponse(responseCode = "403", ref = RESPONSE_REF + "Forbidden"),
        @ApiResponse(responseCode = "404", ref = RESPONSE_REF + "NotFound"),
        @ApiResponse(responseCode = "409", description = "INVALID_RESERVATION_STATE",
                content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "503", ref = RESPONSE_REF + "DependencyUnavailable"),
        @ApiResponse(responseCode = "500", ref = RESPONSE_REF + "InternalError")
    })
    @PatchMapping("/{id}/cancel")
    public ReservationDto cancel(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, @PathVariable @Positive Long id) {
        return service.cancel(Long.valueOf(jwt.getSubject()), id);
    }
}