package edu.comp301.ev.reservation.config;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReservationJwtTest {

    private static final Instant NOW = Instant.parse("2030-01-01T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @TempDir
    Path temp;

    private KeyPair keys;
    private JwtDecoder decoder;

    @BeforeEach
    void createLocalIssuer() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keys = generator.generateKeyPair();
        Path publicKey = temp.resolve("jwt.pub");
        String pem = Base64.getMimeEncoder(64, new byte[]{10}).encodeToString(keys.getPublic().getEncoded());
        Files.writeString(publicKey, "-----BEGIN PUBLIC KEY-----\n" + pem + "\n-----END PUBLIC KEY-----\n");
        decoder = new ReservationSecurityConfig()
                .reservationJwtDecoder(publicKey.toString(), "comp301-gateway", "comp301-api", true, CLOCK);
    }

    @Test
    void acceptsValidLocallySignedToken() throws Exception {
        assertThat(decoder.decode(sign(claims().build())).getSubject()).isEqualTo("10");
    }

    @Test
    void rejectsWrongIssuerAudienceIdentityAndRole() throws Exception {
        reject(claims().issuer("foreign").build());
        reject(claims().audience("foreign").build());
        reject(claims().subject("0").build());
        reject(claims().claim("role", "SERVICE").build());
    }

    @Test
    void rejectsExpiredFutureIssuedAndOverlongTokens() throws Exception {
        reject(claims().issueTime(Date.from(NOW.minusSeconds(1000))).expirationTime(Date.from(NOW.minusSeconds(90))).build());
        reject(claims().issueTime(Date.from(NOW.plusSeconds(120))).build());
        reject(claims().expirationTime(Date.from(NOW.plusSeconds(7200))).build());
    }

    @Test
    void productionRequiresPublicKey() {
        assertThatThrownBy(() -> new ReservationSecurityConfig()
                .reservationJwtDecoder("", "comp301-gateway", "comp301-api", true, CLOCK))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_PUBLIC_KEY_FILE");
    }

    @Test
    void rejectsATokenSignedByADifferentRsaKey() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var foreign = generator.generateKeyPair();
        var signed = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims().build());
        signed.sign(new RSASSASigner(foreign.getPrivate()));

        assertThatThrownBy(() -> decoder.decode(signed.serialize())).isInstanceOf(JwtException.class);
    }

    private static JWTClaimsSet.Builder claims() {
        return new JWTClaimsSet.Builder().issuer("comp301-gateway").audience("comp301-api").subject("10")
                .claim("role", "USER").issueTime(Date.from(NOW)).expirationTime(Date.from(NOW.plusSeconds(3600)));
    }

    private String sign(JWTClaimsSet claims) throws Exception {
        SignedJWT token = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        token.sign(new RSASSASigner(keys.getPrivate()));
        return token.serialize();
    }

    private void reject(JWTClaimsSet claims) throws Exception {
        String token = sign(claims);
        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
    }
}
