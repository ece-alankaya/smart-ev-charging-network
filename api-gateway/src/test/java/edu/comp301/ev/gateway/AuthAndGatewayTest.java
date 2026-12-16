package edu.comp301.ev.gateway;

import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class AuthAndGatewayTest {
    @Autowired
    private WebApplicationContext context;

    private MockMvc mockMvc;

    @BeforeEach
    void setup() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
    }

    @Test
    void registerLoginAndMe_flowWorksAndIssuesValidJwt() throws Exception {
        String email = "test-" + UUID.randomUUID() + "@example.com";
        String body = "{\"email\":\"" + email + "\",\"password\":\"Password123\"}";

        // 1. Register
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/auth/me"))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value("USER"));

        // 2. Duplicate register -> 409
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_EXISTS"));

        // 3. Login & inspect RS256 JWT claims
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andReturn();

        String json = loginResult.getResponse().getContentAsString();
        String token = json.split("\"accessToken\":\"")[1].split("\"")[0];

        SignedJWT jwt = SignedJWT.parse(token);
        assertThat(jwt.getJWTClaimsSet().getIssuer()).isEqualTo("comp301-gateway");
        assertThat(jwt.getJWTClaimsSet().getAudience()).contains("comp301-api");
        assertThat(jwt.getJWTClaimsSet().getStringClaim("role")).isEqualTo("USER");

        // 4. Call /api/auth/me with Bearer token
        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void internalRoutes_areBlockedWith403() throws Exception {
        mockMvc.perform(get("/internal/charging-points/101"))
                .andExpect(status().isForbidden());
    }

    @Test
    void internalReservationRoutes_areBlockedWith403() throws Exception {
        mockMvc.perform(get("/api/reservations/1/validate")
                        .header("X-Service-Key", "untrusted"))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/reservations/1/start"))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/reservations/1/complete"))
                .andExpect(status().isForbidden());
    }

    @Test
    void protectedUserRoutes_requireJwtAtGateway() throws Exception {
        mockMvc.perform(get("/api/reservations/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/charging-sessions/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/bills/me")).andExpect(status().isUnauthorized());
    }
}
