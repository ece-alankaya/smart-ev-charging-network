package edu.comp301.ev.billing;

import jakarta.validation.constraints.Positive;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "gatewayJwt")
@RestController
@RequestMapping("/api/bills")
class BillingController {
    private final BillingService billing;

    BillingController(BillingService billing) {
        this.billing = billing;
    }

    @GetMapping("/me")
    List<BillDto> list(@AuthenticationPrincipal Jwt jwt) {
        return billing.listMine(user(jwt));
    }

    @GetMapping("/{id}")
    BillDto find(@AuthenticationPrincipal Jwt jwt, @PathVariable @Positive long id) {
        return billing.getMine(user(jwt), id);
    }

    @GetMapping("/by-session/{sessionId}")
    BillDto findBySession(@AuthenticationPrincipal Jwt jwt, @PathVariable @Positive long sessionId) {
        return billing.getMineBySession(user(jwt), sessionId);
    }

    @PostMapping("/{id}/pay")
    BillDto pay(@AuthenticationPrincipal Jwt jwt, @PathVariable @Positive long id,
                @RequestHeader("Idempotency-Key") String key) {
        return billing.pay(user(jwt), id, ApiFailure.key(key));
    }

    private long user(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
