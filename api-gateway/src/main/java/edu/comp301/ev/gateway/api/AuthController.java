package edu.comp301.ev.gateway.api;

import edu.comp301.ev.gateway.domain.User;
import edu.comp301.ev.gateway.exception.GatewayException;
import edu.comp301.ev.gateway.persistence.UserRepository;
import edu.comp301.ev.gateway.security.JwtService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    public record AuthRequest(String email, String password) {}
    public record UserDto(Long id, String email, String role) {}
    public record TokenResponse(String accessToken, String tokenType, long expiresIn) {}

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthController(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @PostMapping("/register")
    public ResponseEntity<UserDto> register(@RequestBody AuthRequest req) {
        String email = normalizeAndValidate(req);
        if (userRepository.existsByEmail(email)) {
            throw new GatewayException(HttpStatus.CONFLICT, "EMAIL_EXISTS", "This email is already registered.");
        }
        User saved = userRepository.save(new User(email, passwordEncoder.encode(req.password()), "USER"));
        return ResponseEntity.created(URI.create("/api/auth/me"))
                .body(new UserDto(saved.getId(), saved.getEmail(), saved.getRole()));
    }

    @PostMapping("/login")
    public TokenResponse login(@RequestBody AuthRequest req) {
        String email = normalizeAndValidate(req);
        User user = userRepository.findByEmail(email)
                .filter(u -> passwordEncoder.matches(req.password(), u.getPasswordHash()))
                .orElseThrow(() -> new GatewayException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Invalid email or password."));

        String token = jwtService.generateToken(user.getId(), user.getRole());
        return new TokenResponse(token, "Bearer", 3600);
    }

    @GetMapping("/me")
    public UserDto me(@AuthenticationPrincipal Jwt jwt) {
        Long userId = Long.parseLong(jwt.getSubject());
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new GatewayException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Sign in to continue."));
        return new UserDto(user.getId(), user.getEmail(), user.getRole());
    }

    private String normalizeAndValidate(AuthRequest req) {
        if (req == null || req.email() == null || req.password() == null) {
            throw new GatewayException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Enter a valid email and password.");
        }
        String email = req.email().trim().toLowerCase();
        int pwdBytes = req.password().getBytes(StandardCharsets.UTF_8).length;
        if (email.length() > 254 || !email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$") || pwdBytes < 8 || pwdBytes > 72) {
            throw new GatewayException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Enter a valid email and password.");
        }
        return email;
    }
}
