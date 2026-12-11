package edu.comp301.ev.charging;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "gatewayJwt")
@RestController
@RequestMapping("/api/charging-sessions")
class ChargingController {
    private final ChargingService charging;

    ChargingController(ChargingService charging) {
        this.charging = charging;
    }

    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Session is active")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "202", description = "Start accepted, poll Location")
    @PostMapping("/start")
    ResponseEntity<SessionDto> start(@AuthenticationPrincipal Jwt jwt,
                                    @RequestHeader("Idempotency-Key") String key,
                                    @Valid @RequestBody StartChargingRequest request) {
        return response(charging.start(user(jwt), ApiFailure.key(key), request.reservationId(), jwt.getTokenValue()));
    }

    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Session is complete")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "202", description = "Stop accepted, poll Location")
    @PatchMapping("/{id}/stop")
    ResponseEntity<SessionDto> stop(@AuthenticationPrincipal Jwt jwt, @PathVariable @Positive long id,
                                   @RequestHeader("Idempotency-Key") String key) {
        return response(charging.stop(user(jwt), id, ApiFailure.key(key)));
    }

    @GetMapping("/me")
    List<SessionDto> list(@AuthenticationPrincipal Jwt jwt) {
        return charging.listMine(user(jwt));
    }

    @GetMapping("/{id}")
    SessionDto find(@AuthenticationPrincipal Jwt jwt, @PathVariable @Positive long id) {
        return charging.getMine(user(jwt), id);
    }

    private ResponseEntity<SessionDto> response(ChargingService.Result result) {
        var response = ResponseEntity.status(result.status());
        if (result.status() == 201 || result.status() == 202) {
            response.location(URI.create("/api/charging-sessions/" + result.session().id()));
        }
        if (result.status() == 202) {
            response.header("Retry-After", "2");
        }
        return response.body(result.session());
    }

    private long user(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }

    record StartChargingRequest(@NotNull @Positive Long reservationId) {}
}
